use super::*;

fn media_image(env: &mut JNIEnv<'_>, item: &JObject<'_>, field: &str) -> JniResult<Image> {
    let pixels=JIntArray::from(env.get_field(item,field,"[I")?.l()?);
    Ok(if pixels.is_null() || env.get_array_length(&pixels)?!=320*180 {Image::default()}
    else {
        let mut data=vec![0;320*180];env.get_int_array_region(&pixels,0,&mut data)?;
        let mut buffer=SharedPixelBuffer::<Rgba8Pixel>::new(320,180);
        for (out,pixel) in buffer.make_mut_slice().iter_mut().zip(data){
            let [alpha,r,g,b]=pixel.to_be_bytes();*out=Rgba8Pixel::new(r,g,b,alpha);
        }
        Image::from_rgba8(buffer)
    })
}

fn reused_model<T: Clone+PartialEq+'static>(cells: Vec<T>, previous: Option<ModelRc<T>>) -> ModelRc<T> {
    if let Some(old)=previous {
        if old.iter().eq(cells.iter().cloned()) {return old;}
    }
    ModelRc::new(VecModel::from(cells))
}

fn forecast_model(raw:String, previous:Option<ModelRc<ForecastVisual>>, cap:usize)->ModelRc<ForecastVisual> {
    let parsed=raw.split('|').filter_map(|row|{
        let parts=row.split('~').collect::<Vec<_>>();
        if parts.len()!=6 {return None;}
        let lo=parts[4].parse::<f32>().ok()?;
        let hi=parts[5].parse::<f32>().ok()?;
        if !lo.is_finite()||!hi.is_finite()||lo>hi||lo.abs()>150.||hi.abs()>150. {return None;}
        Some((parts[0],parts[1],parts[2],parts[3].parse::<i32>().unwrap_or(0).clamp(0,5),lo,hi))
    }).take(cap).collect::<Vec<_>>();
    let low=parsed.iter().map(|r|r.4).fold(f32::INFINITY,f32::min);
    let high=parsed.iter().map(|r|r.5).fold(f32::NEG_INFINITY,f32::max);
    let span=high-low;
    let cells=parsed.into_iter().map(|(label,min,max,mark,lo,hi)| {
        // Every day shares the same actual 7-day range; a flat interval is
        // rendered as a small point, never as an invented trend.
        let (range_low,range_high)=if span>0. {((lo-low)/span,(hi-low)/span)}else{(0.5,0.5)};
        ForecastVisual{label:label.into(),minimum:min.into(),maximum:max.into(),mark,range_low,range_high}
    }).collect();
    reused_model(cells,previous)
}
fn quote_model(raw:String,previous:Option<ModelRc<QuoteVisual>>)->ModelRc<QuoteVisual>{
    let cells=raw.split('|').filter_map(|row|{
        let (code,amount)=row.split_once("  ")?;
        Some(QuoteVisual{symbol:code.into(),amount:amount.trim().into()})
    }).take(9).collect();
    reused_model(cells,previous)
}

impl Android {
    pub(super) fn refresh_wall_ink(&self,ui:&Launcher) {
        if let Ok(mask)=self.call(|env,a|env.call_method(a,"wallpaperForegroundMask","()I",&[])?.i()) {
            ui.set_center_dark_ink(mask&1!=0);
            ui.set_footer_dark_ink(mask&2!=0);
            ui.set_clock_dark_ink(mask&4!=0);
            ui.set_preview_tray_dark_ink(mask&8!=0);
        }
        let count=ui.get_dashboard_cards().row_count().min(5) as i32;
        let centered=ui.get_enable_clock()&&ui.get_center_clock();
        let position=ui.get_dashboard_clock_position();
        if let Ok(dark)=self.call(|env,a|env.call_method(a,"wallpaperClockInkLayout","(I)Z",&[JValue::Int(position)])?.z()) {ui.set_center_dark_ink(dark);}
        let size_code=ui.get_dashboard_card_sizes().iter().take(5).enumerate().fold(0_i32,|mask,(i,v)|mask|((if (0..=2).contains(&v){v}else{0})<<(2*i)));
        let alignment=ui.get_dashboard_alignment();
        if ui.get_dashboard_grid_preset()!=0 {
            let code=ui.get_dashboard_grid_cells().iter().take(5).enumerate().fold(0_i32,|mask,(i,v)|mask|((v.clamp(0,39))<<(6*i)));
            if let Ok(mask)=self.call(|env,a|env.call_method(a,"wallpaperWidgetGridInk","(IIZIZ)I",
                &[JValue::Int(count),JValue::Int(position),JValue::Bool(u8::from(ui.get_enable_clock())),JValue::Int(code),
                  JValue::Bool(u8::from(ui.get_desktop_editing()))])?.i()) {
                let ink=(0..5).map(|i|mask&(1<<i)!=0).collect::<Vec<_>>();
                let old=ui.get_widget_dark_inks();
                if old.row_count()!=ink.len() || !old.iter().eq(ink.iter().copied()) {ui.set_widget_dark_inks(ModelRc::new(VecModel::from(ink)));}
                ui.set_widget_row_dark(count>0&&mask.count_ones()*4>=count as u32*3);
                return;
            }
        }
        if let Ok(dark)=self.call(|env,a|env.call_method(a,"wallpaperWidgetRowDarkLayout","(IZII)Z",
            &[JValue::Int(count),JValue::Bool(u8::from(centered)),JValue::Int(size_code),JValue::Int(alignment)])?.z()) {ui.set_widget_row_dark(dark);}
        if let Ok(mask)=self.call(|env,a|env.call_method(a,"wallpaperWidgetInkLayout","(IZII)I",
            &[JValue::Int(count),JValue::Bool(u8::from(centered)),JValue::Int(size_code),JValue::Int(alignment)])?.i()) {
            let ink=(0..5).map(|i|mask&(1<<i)!=0).collect::<Vec<_>>();
            let old=ui.get_widget_dark_inks();
            if old.row_count()!=ink.len() || !old.iter().eq(ink.iter().copied()) {
                ui.set_widget_dark_inks(ModelRc::new(VecModel::from(ink)));
            }
        }
    }
    /// Java owns I/O/cache. The rendering thread only snapshots bounded model rows.
    pub(super) fn refresh_dashboard(&self, ui: &Launcher) {
        if ui.get_setup_page() >= 0 || !ui.get_active() {
            return;
        }
        // A single typed JNI snapshot replaces five repeated bridge calls.
        // Sizes are aligned to the same authoritative visible-card order.
        if let Ok(values)=self.call(|env,a| {
            let array=JIntArray::from(env.call_method(a,"dashboardAppearance","()[I",&[])?.l()?);
            let mut values=[0;21];
            env.get_int_array_region(&array,0,&mut values)?;Ok(values)
        }) {
            ui.set_widget_ink_mode(values[0].clamp(0,2));
            ui.set_vpn_placement(values[1].clamp(0,2));
            ui.set_dashboard_clock_size(values[2].clamp(0,4));
            ui.set_dashboard_clock_style(values[3].clamp(0,9));
            ui.set_clock_minutes(values[13].clamp(0,719));
            ui.set_saver_mode(values[14].clamp(0,4));
            ui.set_idle_limit(values[15].clamp(1,15)*12);
            ui.set_page_direction(0);
            ui.set_desktop_layout(if (0..=3).contains(&values[16]) {values[16]} else {0});
            ui.set_desktop_dock_title(values[17]!=0);
            let position=values[4].clamp(0,10);
            ui.set_dashboard_clock_position(position);
            ui.set_center_clock(matches!(position,0|3|4|6|7|9|10));
            ui.set_dashboard_alignment(values[5].clamp(0,2));
            ui.set_glass_material(values[20].clamp(0,3));
            ui.set_dashboard_glass_style(values[6].clamp(0,2));
            ui.set_dashboard_grid_preset(values[8].clamp(0,5));
            let cells=values[9..13].iter().chain(std::iter::once(&values[18])).map(|&v|v.clamp(0,39)).collect::<Vec<_>>();
            let old=ui.get_dashboard_grid_cells();
            if old.row_count()!=cells.len()||!old.iter().eq(cells.iter().copied()){
                ui.set_dashboard_grid_cells(ModelRc::new(VecModel::from(cells)));
            }
            let sizes=(0..5).map(|i|{let v=(values[7]>>(2*i))&3;if v==3 {0}else{v}}).collect::<Vec<_>>();
            let old=ui.get_dashboard_card_sizes();
            if old.row_count()!=sizes.len() || !old.iter().eq(sizes.iter().copied()) {
                ui.set_dashboard_card_sizes(ModelRc::new(VecModel::from(sizes)));
            }
        }
        let previous=ui.get_dashboard_cards();
        if let Ok(rows) = self.call(|env, a| -> JniResult<Vec<DashboardCard>> {
            let array = JObjectArray::from(env.call_method(a,"dashboardCards","()[Lcom/altvos/DashboardWidgets$Card;",&[])?.l()?);
            (0..env.get_array_length(&array)?).map(|i|env.with_local_frame(20,|env|{
                let c=env.get_object_array_element(&array,i)?;
                let id=string_field(env,&c,"id")?;
                let prior=previous.iter().find(|r|r.id==id.as_str());
                let adaptive_hourly=forecast_model(string_field(env,&c,"adaptiveHourly")?,prior.as_ref().map(|r|r.adaptive_hourly.clone()),4);
                let hourly_timeline=forecast_model(string_field(env,&c,"hourlyTimeline")?,prior.as_ref().map(|r|r.hourly_timeline.clone()),8);
                let adaptive_weekly=forecast_model(string_field(env,&c,"adaptiveWeekly")?,prior.as_ref().map(|r|r.adaptive_weekly.clone()),7);
                let adaptive_rates=quote_model(string_field(env,&c,"adaptiveRates")?,prior.as_ref().map(|r|r.adaptive_rates.clone()));
                let week=string_field(env,&c,"calendarWeek")?;
                let calendar_week=reused_model(
                    week.split(',').filter(|day|!day.is_empty()).take(7).map(slint::SharedString::from).collect(),
                    prior.as_ref().map(|r|r.calendar_week.clone()),
                );
                let provider_key=env.get_field(&c,"providerKey","I")?.i()?;
                let provider_art=if provider_key==0 {Image::default()}
                    else if let Some(old)=previous.row_data(i as usize).filter(|r| r.provider_key==provider_key) {old.provider_art}
                    else {media_image(env,&c,"providerArt")?};
                Ok(DashboardCard {
                    provider_key,provider_art,
                    adaptive_hourly,hourly_timeline,adaptive_weekly,adaptive_rates,calendar_week,
                    rate_trend:string_field(env,&c,"rateTrend")?.into(),
                    weather_place:string_field(env,&c,"weatherPlace")?.into(),
                    weather_feels:string_field(env,&c,"weatherFeels")?.into(),
                    playback_fraction:env.get_field(&c,"playbackFraction","F")?.f()?,
                    next_track:string_field(env,&c,"nextTrack")?.into(),
                    id:id.into(),title:string_field(env,&c,"title")?.into(),
                    value:string_field(env,&c,"value")?.into(),detail:string_field(env,&c,"detail")?.into(),status:string_field(env,&c,"status")?.into(),
                    lines:string_field(env,&c,"lines")?.into(),compact_lines:string_field(env,&c,"compactLines")?.into(),format:env.get_field(&c,"format","I")?.i()?,
                    note_align:env.get_field(&c,"noteAlign","I")?.i()?,note_size:env.get_field(&c,"noteSize","I")?.i()?,
                    line_count:env.get_field(&c,"lineCount","I")?.i()?,
                    controls:env.get_field(&c,"controls","I")?.i()?,
                    weather_mark:env.get_field(&c,"weatherMark","I")?.i()?,
                })
            })).collect()
        }) {
            // The VPN card is sampled by the same Java QuickControls policy.
            // Publish it once to the shared Launcher snapshot. Dock, Apps,
            // Library and Dashboard then render identical text and shield.
            if let Some(vpn)=rows.iter().find(|r|r.id=="vpn") {
                if ui.get_vpn_status().as_str()!=vpn.value.as_str() {ui.set_vpn_status(vpn.value.clone());}
            }
            // The one weather provider already supplies localized, dated lines.
            // Reuse the model on unchanged ticks, including forecast gaps.
            let forecast=rows.iter().find(|r|r.id=="weather" && (1..=3).contains(&r.format))
                .map(|r|r.lines.as_str()).unwrap_or("");
            let old_forecast=ui.get_forecast_strip();
            let samples=forecast.lines().filter_map(|line|{
                let (time,rest)=line.split_once("  ")?;
                Some(format!("{}\n{}",time,rest.split("  · ").next()?.trim()))
            }).take(7);
            if !old_forecast.iter().map(|s|s.to_string()).eq(samples.clone()){
                let labels=samples.map(slint::SharedString::from).collect::<Vec<_>>();
                ui.set_forecast_strip(ModelRc::new(VecModel::from(labels)));
            }
            let calendar=rows.iter().find(|r|r.id=="calendar")
                .map(|r|r.lines.as_str()).unwrap_or("");
            let days=calendar.split(',').take(if calendar.is_empty(){0}else{42});
            let old_days=ui.get_calendar_days();
            if !old_days.iter().map(|s|s.to_string()).eq(days.clone()) {
                ui.set_calendar_days(ModelRc::new(VecModel::from(days.map(slint::SharedString::from).collect::<Vec<_>>())));
            }
            let count=rows.len();
            let old=ui.get_dashboard_cards();
            if old.row_count()!=count || !old.iter().eq(rows.iter().cloned()) {
                // Retain selected semantic id across changes to ordering when possible.
                let prior=old.row_data(ui.get_widget_index().max(0) as usize);
                let next=if ui.get_widget_index()<0 || count==0 {-1}
                    else {prior.and_then(|r|rows.iter().position(|v|v.id==r.id))
                        .map_or_else(||ui.get_widget_index().min(count as i32-1),|i|i as i32)};
                ui.set_dashboard_cards(ModelRc::new(VecModel::from(rows)));
                ui.set_widget_index(next);
            }
        }
        if let Ok(key)=self.caption("dashboardSpotifyArtKey") {
            if key.as_str()!=ui.get_spotify_artwork_key().as_str() {
                let image=if key.is_empty(){Image::default()}else{
                    self.call(|env,a|{
                        let pixels=JIntArray::from(env.call_method(a,"dashboardSpotifyArtPixels","()[I",&[])?.l()?);
                        if pixels.is_null() || env.get_array_length(&pixels)?!=128*128 {return Ok(Image::default());}
                        let mut data=vec![0;128*128];env.get_int_array_region(&pixels,0,&mut data)?;
                        let mut buffer=SharedPixelBuffer::<Rgba8Pixel>::new(128,128);
                        for (out,pixel) in buffer.make_mut_slice().iter_mut().zip(data){
                            let [a,r,g,b]=pixel.to_be_bytes();*out=Rgba8Pixel::new(r,g,b,a);
                        }
                        Ok(Image::from_rgba8(buffer))
                    }).unwrap_or_default()
                };
                ui.set_spotify_artwork(image);ui.set_spotify_artwork_key(key.into());
            }
        }
        // A single, bounded article thumbnail; transfer only when its key changes.
        if let Ok(key)=self.caption("dashboardNewsArtKey") {
            if key.as_str()!=ui.get_news_artwork_key().as_str() {
                if key.is_empty(){
                    ui.set_news_artwork(Image::default());ui.set_news_artwork_key("".into());
                }else if let Ok(Some(image))=self.call(|env,a|{
                    let requested=env.new_string(&key)?;
                    let pixels=JIntArray::from(env.call_method(a,"dashboardNewsArtPixels","(Ljava/lang/String;)[I",&[JValue::Object(&requested)])?.l()?);
                    if pixels.is_null() || env.get_array_length(&pixels)?!=192*108 {return Ok(None);}
                    let mut data=vec![0;192*108];env.get_int_array_region(&pixels,0,&mut data)?;
                    let mut buffer=SharedPixelBuffer::<Rgba8Pixel>::new(192,108);
                    for (out,pixel) in buffer.make_mut_slice().iter_mut().zip(data){
                        let [a,r,g,b]=pixel.to_be_bytes();*out=Rgba8Pixel::new(r,g,b,a);
                    }
                    Ok(Some(Image::from_rgba8(buffer)))
                }){
                    ui.set_news_artwork(image);ui.set_news_artwork_key(key.into());
                }else{
                    // The feed may change while JNI copies pixels. Clear old art
                    // and let the next tick retry the matching thumbnail.
                    ui.set_news_artwork(Image::default());ui.set_news_artwork_key("".into());
                }
            }
        }
        if let Ok(key)=self.caption("dashboardMediaWidgetArtKey") {
            if key.as_str()!=ui.get_media_widget_art_key().as_str() {
                let image=if key.is_empty(){Image::default()}else{
                    self.call(|env,a|{
                        let pixels=JIntArray::from(env.call_method(a,"dashboardMediaWidgetArtPixels","()[I",&[])?.l()?);
                        if pixels.is_null() || env.get_array_length(&pixels)?!=320*180 {return Ok(Image::default());}
                        let mut data=vec![0;320*180];env.get_int_array_region(&pixels,0,&mut data)?;
                        let mut buffer=SharedPixelBuffer::<Rgba8Pixel>::new(320,180);
                        for (out,pixel) in buffer.make_mut_slice().iter_mut().zip(data){
                            let [alpha,r,g,b]=pixel.to_be_bytes();*out=Rgba8Pixel::new(r,g,b,alpha);
                        }
                        Ok(Image::from_rgba8(buffer))
                    }).unwrap_or_default()
                };
                ui.set_media_widget_art(image);ui.set_media_widget_art_key(key.into());
            }
        }
        self.refresh_media(ui);
        if let Ok(date)=self.caption("dashboardDate") { if ui.get_dashboard_date()!=date.as_str(){ui.set_dashboard_date(date.into());} }
        if let Ok(clock)=self.caption("dashboardClockText") { if ui.get_dashboard_clock()!=clock.as_str(){ui.set_dashboard_clock(clock.into());} }
        self.refresh_wall_ink(ui);
    }

    pub(super) fn refresh_media(&self, ui: &Launcher) {
        // A dedicated desktop model; never keep personal card or thumbnail
        // pixels on another layout, in appearance preview, or after background.
        if ui.get_desktop_layout()==4 && !ui.get_preview_session() {
            if let Ok(revision)=self.call(|env,a|env.call_method(a,"dashboardMediaRevision","()I",&[])?.i()) {
                if revision!=ui.get_media_revision() {
                    let old=ui.get_media_entries();
                    if let Ok(rows)=self.call(|env,a| -> JniResult<Vec<MediaEntry>> {
                        let arr=JObjectArray::from(env.call_method(a,"dashboardMediaRows","()[Lcom/altvos/MediaShelfPanel$DesktopEntry;",&[])?.l()?);
                        (0..env.get_array_length(&arr)?.min(12)).map(|i|env.with_local_frame(12,|env|{
                            let item=env.get_object_array_element(&arr,i)?;
                            let key=env.get_field(&item,"imageKey","I")?.i()?;
                            let prior=old.row_data(i as usize);
                            let artwork=if key==0 {Image::default()}
                            else if let Some(previous)=prior.filter(|r|r.image_key==key){previous.artwork}
                            else {
                                media_image(env,&item,"pixels")?
                            };
                            Ok(MediaEntry{title:string_field(env,&item,"title")?.into(),detail:string_field(env,&item,"detail")?.into(),
                                action:string_field(env,&item,"action")?.into(),artwork,image_key:key})
                        })).collect()
                    }) {
                        let selected=ui.get_media_index();
                        if (0..12).contains(&selected) && selected%3!=0 && rows.get(selected as usize).map_or(true,|r|r.action.is_empty()) {
                            ui.set_media_index(selected/3*3);
                        }
                        ui.set_media_entries(ModelRc::new(VecModel::from(rows)));
                        ui.set_media_revision(revision);
                    }
                }
            }
        }else if ui.get_media_revision()!=-1 {
            ui.set_media_entries(ModelRc::default());ui.set_media_revision(-1);ui.set_media_index(-1);
        }
    }
}

impl State {
    /// Enter existing native Slint settings stack, not a second visual system.
    pub(super) fn open_dashboard_card(&mut self, ui:&Launcher, id:&str) {
        if ui.get_preview_session() {return;}
        if matches!(id,"vpn"|"vpn-top") {
            let ok=self.android.call(|env,a|{
                let action=env.new_string("vpn:open")?;
                env.call_method(a,"settingsApply","(Ljava/lang/String;I)Z",&[JValue::Object(&action),JValue::Int(0)])?.z()
            }).unwrap_or(false);
            if !ok {ui.set_message("VPN недоступен на этом устройстве".into());}
            return;
        }
        if id=="media" && ui.get_desktop_layout()!=4 && self.android.call(|env,a|env.call_method(a,"dashboardMediaWidgetOpen","()Z",&[])?.z()).unwrap_or(false) {return;}
        let pinned=matches!(id,"youtube"|"lampa"|"vkvideo"|"rutube");
        if pinned && self.android.call(|env,a|{
            let provider=env.new_string(id)?;
            env.call_method(a,"openProviderWidget","(Ljava/lang/String;)Z",&[JValue::Object(&provider)])?.z()
        }).unwrap_or(false) {return;}
        if !pinned && !matches!(id,"notes"|"weather"|"rates"|"news"|"spotify"|"media"|"calendar"|"worldclock") {return;}
        self.open_settings(ui);
        for section in ["page:desktop","page:widgets"] {
            let rows=ui.get_settings_rows();
            let Some(index)=rows.iter().position(|row|row.action.as_str()==section) else {return;};
            self.setting(ui,index as i32,0);
        }
        let action=format!("page:widgets-{id}");
        let widget_rows=ui.get_settings_rows();
        if let Some(row)=widget_rows.iter().position(|r|r.action.as_str()==action) {
            self.setting(ui,row as i32,0);
        }
    }
}
