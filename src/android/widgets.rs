use super::*;

impl Android {
    pub(super) fn refresh_wall_ink(&self,ui:&Launcher) {
        if let Ok(mask)=self.call(|env,a|env.call_method(a,"wallpaperForegroundMask","()I",&[])?.i()) {
            ui.set_center_dark_ink(mask&1!=0);
            ui.set_footer_dark_ink(mask&2!=0);
            ui.set_clock_dark_ink(mask&4!=0);
            ui.set_preview_tray_dark_ink(mask&8!=0);
        }
        let count=ui.get_dashboard_cards().row_count().min(4) as i32;
        let centered=ui.get_enable_clock()&&ui.get_center_clock();
        if let Ok(dark)=self.call(|env,a|env.call_method(a,"wallpaperWidgetRowDark","(IZ)Z",
            &[JValue::Int(count),JValue::Bool(u8::from(centered))])?.z()) {ui.set_widget_row_dark(dark);}
        if let Ok(mask)=self.call(|env,a|env.call_method(a,"wallpaperWidgetInk","(IZ)I",
            &[JValue::Int(count),JValue::Bool(u8::from(centered))])?.i()) {
            let ink=(0..4).map(|i|mask&(1<<i)!=0).collect::<Vec<_>>();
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
        if let Ok(mode)=self.call(|env,a|env.call_method(a,"dashboardWidgetInkMode","()I",&[])?.i()) {ui.set_widget_ink_mode(mode.clamp(0,2));}
        if let Ok(vpn)=self.call(|env,a|env.call_method(a,"dashboardVpnPlacement","()I",&[])?.i()) {
            ui.set_vpn_placement(vpn.clamp(0,2));
        }
        if let Ok(size)=self.call(|env,a|env.call_method(a,"dashboardClockSize","()I",&[])?.i()) {
            ui.set_dashboard_clock_size(size.clamp(0,4));
        }
        if let Ok(style)=self.call(|env,a|env.call_method(a,"dashboardClockStyle","()I",&[])?.i()) {
            ui.set_dashboard_clock_style(style.clamp(0,2));
        }
        if let Ok(center) = self.call(|env, a| env.call_method(a,"dashboardCenterClock","()Z",&[])?.z()) {
            if center != ui.get_center_clock() { ui.set_center_clock(center); }
        }
        if let Ok(rows) = self.call(|env, a| -> JniResult<Vec<DashboardCard>> {
            let array = JObjectArray::from(env.call_method(a,"dashboardCards","()[Lcom/altvos/DashboardWidgets$Card;",&[])?.l()?);
            (0..env.get_array_length(&array)?).map(|i|env.with_local_frame(12,|env|{
                let c=env.get_object_array_element(&array,i)?;
                Ok(DashboardCard {
                    id:string_field(env,&c,"id")?.into(),title:string_field(env,&c,"title")?.into(),
                    value:string_field(env,&c,"value")?.into(),detail:string_field(env,&c,"detail")?.into(),status:string_field(env,&c,"status")?.into(),
                })
            })).collect()
        }) {
            let count=rows.len();
            let old=ui.get_dashboard_cards();
            if old.row_count()!=count || !old.iter().eq(rows.iter().cloned()) {
                // Retain selected semantic id across changes to ordering when possible.
                let prior=old.row_data(ui.get_widget_index().max(0) as usize);
                let next=if ui.get_widget_index()<0 {-1} else {prior.and_then(|r|rows.iter().position(|v|v.id==r.id)).map_or(-1,|i|i as i32)};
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
        if let Ok(date)=self.caption("dashboardDate") { ui.set_dashboard_date(date.into()); }
        if let Ok(clock)=self.caption("dashboardClockText") { ui.set_dashboard_clock(clock.into()); }
        self.refresh_wall_ink(ui);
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
        if !matches!(id,"notes"|"weather"|"rates"|"news"|"spotify"|"media") {return;}
        self.open_settings(ui);
        let root_rows=ui.get_settings_rows();
        let Some(widget)=root_rows.iter().position(|r|r.action.as_str()=="page:widgets") else {return;};
        self.setting(ui,widget as i32,0);
        let action=format!("page:widgets-{id}");
        let widget_rows=ui.get_settings_rows();
        if let Some(row)=widget_rows.iter().position(|r|r.action.as_str()==action) {
            self.setting(ui,row as i32,0);
        }
    }
}
