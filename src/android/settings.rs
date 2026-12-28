use super::*;

pub(super) const PACKAGE: &str = "com.unvrsl.tv.universal.settings";

struct Page {
    id: String,
    title: String,
    selected: i32,
}

#[derive(Default)]
pub(super) struct Settings {
    stack: Vec<Page>,
}

impl Android {
    fn settings_rows(&self, page: &str) -> JniResult<Vec<SettingRow>> {
        self.call(|env, activity| {
            let page_is_wifi = page == "panel4";
            let page = env.new_string(page)?;
            let array = env
                .call_method(
                    activity,
                    "settingsRows",
                    "(Ljava/lang/String;)[Lcom/altvos/DeviceSettings$Row;",
                    &[JValue::Object(&page)],
                )?
                .l()?;
            let array = JObjectArray::from(array);
            (0..env.get_array_length(&array)?)
                .map(|i| {
                    env.with_local_frame(10, |env| {
                        let row = env.get_object_array_element(&array, i)?;
                        Ok(SettingRow {
                            signal: if page_is_wifi {
                                env.get_field(&row, "signal", "I")?.i()?
                            } else {
                                0
                            },
                            label: string_field(env, &row, "label")?.into(),
                            value: string_field(env, &row, "value")?.into(),
                            action: string_field(env, &row, "action")?.into(),
                        })
                    })
                })
                .collect()
        })
    }

    pub(super) fn preferences(&self, ui: &Launcher) {
        let flags = self
            .call(|env, a| env.call_method(a, "settingsFlags", "()I", &[])?.i())
            .unwrap_or(31);
        ui.set_custom_wall(flags & 32 != 0);
        ui.set_wall_dim(((flags >> 6) & 7) as f32 * 0.1);
        ui.set_check_wall(true);
        ui.window().request_redraw();
        ui.set_enable_shelf(flags & 1 != 0);
        ui.set_enable_glass(flags & 2 != 0);
        ui.set_enable_zoom(flags & 4 != 0);
        ui.set_enable_clock(flags & 8 != 0);
        ui.set_enable_youtube(flags & 16 != 0);
        // The new visual preferences use a distinct bounded snapshot.
        let motion = self.call(|env,a| env.call_method(a,"motionFlags","()I",&[])?.i())
            .unwrap_or(1 | (2 << 2));
        ui.set_dock_label_mode((motion & 3).min(2));
        ui.set_dock_scale_step(((motion >> 2) & 7).min(4));
        ui.set_motion_fast(motion & 32 != 0);
        ui.set_glass_economy(motion & (1 << 19) != 0);
        let style=((motion >> 6) & 7).min(6);
        if ui.get_avatar_style()!=style {
            ui.set_avatar_style(style);
            self.avatar(ui);
        }
        ui.set_avatar_shape((motion >> 9) & 1);
        ui.set_dock_size_step(((motion >> 10) & 3).min(2));
        ui.set_dock_gap_step(((motion >> 12) & 3).min(2));
        ui.set_icon_style(((motion >> 16) & 7).min(4));
        ui.set_dock_offset_step(((motion >> 14) & 3).min(2));
    }
}

impl State {
    fn preview_command(&self, action: &str, direction: i32) -> bool {
        self.android.call(|env,a| {
            let action=env.new_string(action)?;
            env.call_method(a,"settingsApply","(Ljava/lang/String;I)Z",
                &[JValue::Object(&action),JValue::Int(direction)])?.z()
        }).unwrap_or(false)
    }

    fn preview_widget_id(ui:&Launcher)->&'static str {
        const IDS:[&str;8]=["notes","weather","rates","news","vpn","spotify","media","calendar"];
        IDS[ui.get_preview_widget_index().clamp(0,7) as usize]
    }
    fn refresh_preview_widget(&self,ui:&Launcher) {
        let index=ui.get_preview_widget_index().clamp(0,7);
        if let Ok(value)=self.android.call(|env,a| {
            let text=JString::from(env.call_method(a,"dashboardPreviewWidgetInfo","(I)Ljava/lang/String;",&[JValue::Int(index)])?.l()?);
            let result:String=env.get_string(&text)?.into();Ok(result)
        }) {
            let mut fields=value.splitn(6,'\n');
            ui.set_preview_widget_label(fields.next().unwrap_or("Виджет").into());
            ui.set_preview_widget_state(fields.next().unwrap_or("-").into());
            ui.set_preview_widget_place(fields.next().unwrap_or("Место -").into());
            ui.set_preview_widget_visible_index(fields.next().and_then(|v|v.parse::<i32>().ok()).unwrap_or(-1));
            ui.set_preview_widget_size_label(fields.next().unwrap_or("Обычный").into());
            ui.set_preview_widget_coordinate(fields.next().unwrap_or("—").into());
        }
    }

    /// The actual Home model remains in memory behind Settings. Render
    /// override selects its retained Dock app without changing navigable state.
    fn show_appearance_preview(&mut self, ui:&Launcher) {
        if ui.get_settings_title().is_empty() || ui.get_launching() || ui.get_setup_page()>=0 {
            return;
        }
        if !self.preview_command("preview:begin",0) {
            ui.set_message("Предпросмотр недоступен".into());
            return;
        }
        let count=self.favorite_count.min(self.apps.len());
        let index=self.apps.iter().take(count).position(|app|app.package==self.home_package)
            .or_else(|| if count>0 { Some(self.selected.min(count - 1)) } else {None});
        ui.set_preview_focus_index(index.map_or(-1,|i|i as i32));
        ui.set_preview_hero(index.and_then(|i|self.apps.get(i)).map_or(0,|app|app.id as i32));
        ui.set_preview_gear(index.is_some_and(|i|self.apps[i].package==PACKAGE));
        ui.set_preview_youtube(index.is_some_and(|i|self.apps[i].package=="com.google.android.youtube.tv"));
        if !ui.get_preview_session() {ui.set_preview_mode(0);ui.set_preview_widget_index(0);}
        ui.set_preview_session(true);
        ui.set_preview_control_index(1);
        ui.set_preview_active(true);
        self.android.preferences(ui);
        self.android.refresh_dashboard(ui);
        self.refresh_preview_widget(ui);
    }

    /// D-pad preview commands are scoped to this transaction; no app action
    /// or permission dialog can be reached from the preview controls.
    pub(super) fn appearance_preview(&mut self,ui:&Launcher,control:i32,direction:i32) {
        if !ui.get_preview_session() {return;}
        if (0..=3).contains(&control) {
            if !ui.get_preview_active() {return;}
            let delta=if direction<0 {-1} else {1};
            if control==0 {
                ui.set_preview_mode((ui.get_preview_mode()+delta).rem_euclid(5));
                self.refresh_preview_widget(ui);
                self.android.navigation_sound(0,0);
                return;
            }
            if ui.get_preview_mode()>=3 {
                let mode=ui.get_preview_mode();
                if (mode==3&&control==1)||(mode==4&&control==2){
                    ui.set_preview_widget_index((ui.get_preview_widget_index()+delta).rem_euclid(8));
                    self.refresh_preview_widget(ui);ui.set_message("".into());self.android.navigation_sound(0,-delta);return;
                }
                let action=if mode==4&&control==1 {"widget:gridPreset".to_string()}
                    else{
                        if ui.get_dashboard_grid_preset()==0 {ui.set_message("Выберите компоновку с сеткой".into());return;}
                        if ui.get_preview_widget_visible_index()<0 {ui.set_message("Сначала покажите карточку".into());return;}
                        let id=Self::preview_widget_id(ui);
                        match (mode,control) {(3,2)=>format!("widget:gridX:{id}"),(3,3)=>format!("widget:gridY:{id}"),_=>format!("widget:gridSize:{id}")}
                    };
                if !self.preview_command(&action,delta){ui.set_message("Нет свободного места для карточки".into());return;}
                self.android.preferences(ui);self.android.refresh_dashboard(ui);self.refresh_preview_widget(ui);ui.set_message("".into());
                self.android.navigation_sound(0,-delta);return;
            }
            if ui.get_preview_mode()==2 {
                let id=Self::preview_widget_id(ui);
                if control==1 && ui.get_preview_widget_visible_index()<0 {ui.set_message("Сначала покажите карточку".into());return;}
                if control==2&&ui.get_dashboard_grid_preset()!=0 {ui.set_message("Положение карточки меняется в режиме Сетка".into());return;}
                let action=match control {1=>if ui.get_dashboard_grid_preset()!=0 {format!("widget:gridSize:{id}")}else{format!("widget:size:{id}")},2=>"widget:align".into(),_=>"widget:glassStyle".into()};
                if !self.preview_command(&action,delta) {
                    ui.set_message("Не удалось изменить размер карточки".into());return;
                }
                self.android.refresh_dashboard(ui);self.refresh_preview_widget(ui);ui.set_message("".into());
                self.android.navigation_sound(0,-delta);return;
            }
            if ui.get_preview_mode()==1 {
                if control==1 {
                    ui.set_preview_widget_index((ui.get_preview_widget_index()+delta).rem_euclid(8));
                    self.refresh_preview_widget(ui);self.android.navigation_sound(0,-delta);return;
                }
                let id=Self::preview_widget_id(ui);
                let action=if control==2 {format!("preview:widgetMove:{id}:{delta}")}else{format!("preview:widgetToggle:{id}")};
                if !self.preview_command(&action,0) {
                    ui.set_message("Сначала покажите виджет".into());return;
                }
                self.android.refresh_dashboard(ui);self.refresh_preview_widget(ui);ui.set_message("".into());
                self.android.navigation_sound(0,-delta);return;
            }
            if control!=3 && !ui.get_enable_clock() {
                ui.set_message("Сначала выберите положение часов".into());return;
            }
            let before_size=ui.get_dashboard_clock_size();
            if control==1 && (before_size+delta<0 || before_size+delta>4) {return;}
            let action=match (control,delta) {
                (1,-1)=>"preview:clock:-1",(1,_)=>"preview:clock:1",
                (2,-1)=>"preview:style:-1",(2,_)=>"preview:style:1",
                (3,-1)=>"preview:position:-1",_=>"preview:position:1",
            };
            if !self.preview_command(action,0) {ui.set_message("Не удалось изменить часы".into());return;}
            if control==3 {self.android.preferences(ui);}
            self.android.refresh_dashboard(ui);self.refresh_preview_widget(ui);ui.set_message("".into());
            self.android.navigation_sound(0,-delta);return;
        }
        if control==4 {
            if !ui.get_preview_active() {return;}
            ui.set_preview_active(false);self.show_page(ui,ui.get_setting_index());return;
        }
        if control==5 {
            if !ui.get_preview_active() || !self.preview_command("preview:reset",0) {return;}
            self.android.preferences(ui);self.android.refresh_dashboard(ui);self.refresh_preview_widget(ui);ui.set_message("".into());
            self.android.navigation_sound(0,0);return;
        }
        let action=match control {6=>"preview:cancel",7=>"preview:apply",_=>return};
        if control==7 && !ui.get_preview_active() {return;}
        if !self.preview_command(action,0) {
            // A cancellation from lifecycle may already have occurred in Java.
            if control!=6 || self.java_preview_active() {
                ui.set_message("Не удалось завершить предпросмотр".into());
                return;
            }
        }
        ui.set_preview_active(false);
        ui.set_preview_session(false);
        self.android.preferences(ui);
        self.android.refresh_dashboard(ui);
        self.show_page(ui,ui.get_setting_index());
        ui.set_message("".into());
    }

    fn java_preview_active(&self)->bool {
        self.android.call(|env,a|env.call_method(a,"appearancePreviewActive","()Z",&[])?.z())
            .unwrap_or(false)
    }

    /// onStop/onDestroy cancels Java staging. Resume must never display a
    /// stale overlay claiming that an inactive transaction is still editable.
    pub(super) fn reconcile_appearance_preview(&mut self,ui:&Launcher) {
        if ui.get_desktop_editing() && !self.java_preview_active() {
            ui.set_desktop_editing(false);
            ui.set_clock_selected(false);
            ui.set_editor_card(-1);
            self.setting(ui,-1,0);
        }
        if ui.get_preview_session() && !self.java_preview_active() {
            ui.set_preview_active(false);
            ui.set_preview_session(false);
            self.android.preferences(ui);
            self.android.refresh_dashboard(ui);
            self.show_page(ui,ui.get_setting_index());
        }
    }

    pub(super) fn refresh_dashboard_page(&self, ui: &Launcher) {
        let section = ui.get_section();
        if !section.as_str().starts_with("widgets") || ui.get_settings_title().is_empty() { return; }
        if let Ok(rows) = self.android.settings_rows(section.as_str()) {
            if rows.is_empty() { return; }
            let previous = ui.get_settings_rows();
            if previous.row_count() == rows.len() && previous.iter().eq(rows.iter().cloned()) { return; }
            let selected = ui.get_setting_index().clamp(0, rows.len().saturating_sub(1) as i32);
            ui.set_settings_rows(ModelRc::new(VecModel::from(rows)));
            ui.set_setting_index(selected);
        }
    }

    pub(super) fn refresh_quick(&self, ui: &Launcher) {
        if ui.get_quick() < 0 {
            return;
        }
        let prefix = if ui.get_optics_ready() {
            "panel"
        } else {
            "quick"
        };
        let rows = self
            .android
            .settings_rows(&format!("{prefix}{}", ui.get_quick()))
            .unwrap_or_default();
        let previous = ui.get_quick_rows();
        if ui.get_optics_ready()
            && previous.row_count() == rows.len()
            && previous.iter().eq(rows.iter().cloned())
        {
            ui.set_quick_index(
                ui.get_quick_index()
                    .clamp(0, rows.len().saturating_sub(1) as i32),
            );
        } else {
            let old = previous.row_data(ui.get_quick_index() as usize);
            let index = old
                .and_then(|r| {
                    rows.iter()
                        .position(|v| !r.action.is_empty() && v.action == r.action)
                })
                .map_or(ui.get_quick_index(), |v| v as i32);
            ui.set_quick_index(index.clamp(0, rows.len().saturating_sub(1) as i32));
            ui.set_quick_rows(ModelRc::new(VecModel::from(rows)));
        }
        ui.set_vpn_status(self.android.caption("vpnStatus").unwrap_or_else(|_| "Неизвестно".to_string()).into());
        ui.set_network(
            self.android
                .caption("connection")
                .unwrap_or_default()
                .into(),
        );
    }

    pub(super) fn open_settings(&mut self, ui: &Launcher) {
        if self.library {self.close_library(ui);}
        ui.set_panel(-1);
        self.settings.stack = vec![Page {
            id: "launcher-panel".into(),
            title: "Настройки".into(),
            selected: 0,
        }];
        self.show_page(ui, 0);
    }

    pub(super) fn show_page(&self, ui: &Launcher, selected: i32) {
        let Some(page) = self.settings.stack.last() else {
            return;
        };
        match self.android.settings_rows(&page.id) {
            Ok(rows) if !rows.is_empty() => {
                let last = rows.len() as i32 - 1;
                if !ui.get_settings_title().is_empty() && ui.get_section() != page.id.as_str() {
                    // New pages request their initial selection, Back restores a saved index.
                    ui.invoke_begin_page_change(selected >= 0);
                }
                ui.set_settings_title(page.title.as_str().into());
                ui.set_section(page.id.as_str().into());
                let selected = if selected < 0 && page.id == "interval" {
                    rows.iter().position(|row| row.value == "✓").unwrap_or(0) as i32
                } else {
                    selected
                };
                ui.set_settings_rows(ModelRc::new(VecModel::from(rows)));
                ui.set_setting_index(selected.clamp(0, last));
            }
            _ => ui.set_message("Не удалось получить настройки Android".into()),
        }
    }

    pub(super) fn setting(&mut self, ui: &Launcher, index: i32, direction: i32) {
        ui.set_message("".into());
        if index == -2 || index == -3 {
            if self.settings.stack.len()==1 {
                let page=&mut self.settings.stack[0];
                page.id=if index==-2 {"launcher-panel"} else {"tv-panel"}.into();
                self.show_page(ui,0);
            }
            return;
        }
        if ui.get_desktop_editing() {
            self.desktop_editor(ui,index,direction);
            return;
        }
        if index < 0 {
            if ui.get_preview_session() {
                self.appearance_preview(ui,6,0);
                return;
            }
            self.settings.stack.pop();
            if let Some(page) = self.settings.stack.last() {
                self.show_page(ui, page.selected);
            } else {
                ui.set_settings_title("".into());
                ui.set_settings_rows(ModelRc::default());
                self.prepare_shelf(ui);
                self.sync_focus_inner(ui, true);
            }
            return;
        }
        let Some(row) = ui.get_settings_rows().row_data(index as usize) else {
            return;
        };
        if row.action=="desktop:favorites" {
            if direction==0 {
                self.settings.stack.clear();
                ui.set_settings_title("".into());
                ui.set_settings_rows(ModelRc::default());
                self.open_library(ui);
            }
            return;
        }
        if row.action=="editor:begin" {
            if direction==0 {self.open_desktop_editor(ui,"");}
            return;
        }
        if row.action == "preview:begin" || row.action == "preview:layout" {
            if direction == 0 {
                self.show_appearance_preview(ui);
                if row.action=="preview:layout"&&ui.get_preview_session(){
                    ui.set_preview_mode(4);ui.set_preview_control_index(1);
                    self.refresh_preview_widget(ui);
                }
            }
            return;
        }
        if ui.get_preview_session() {
            let action=row.action.as_str();
            // Do not allow direct Rust shortcuts around the staged Java guard.
            if action=="hidden" || action=="hdmi" || action=="setup" ||
               (action.starts_with("page:") && !matches!(action,"page:look"|"page:wall"|"page:home") && !action.starts_with("page:widgets")) {
                ui.set_message("Сначала примените или отмените предпросмотр".into());return;
            }
        }
        // A horizontal gesture can adjust a control or navigate, never confirm an action.
        let adjustable = matches!(
            row.action.as_str(),
            "desktop:clockSize" | "volume" | "wall:category" | "wall:interval" | "wall:dim" | "wall:source" | "widget:clock" | "widget:clockStyle" | "widget:clockSize" | "widget:align" | "widget:glassStyle" | "widget:inkMode" | "widget:vpnPlacement"
        ) || row.action.starts_with("widget:move:") || row.action.starts_with("widget:size:")
            || row.action.starts_with("widget:rate:")
            || row.action.starts_with("widget:gridSize:") || row.action.starts_with("widget:gridX:") || row.action.starts_with("widget:gridY:")
            || matches!(row.action.as_str(), "widget:source"|"widget:gridPreset"|"widget:weatherFormat"|"widget:ratesFormat"|"widget:newsFormat"|"widget:noteSize"|"widget:noteAlign"|"widget:mediaMode"
                |"desk:idle"|"desk:delay"|"motion:icons"|"motion:dockSize"|"motion:dockGap"|"motion:dockOffset"|"motion:labels"|"motion:scale"|"motion:mode"|"motion:quality"|"motion:avatar"|"motion:shape");
        if direction != 0 && !adjustable {
            if direction < 0 {
                return self.setting(ui, -1, 0);
            }
            if !row.action.starts_with("page:") {
                return;
            }
        }
        if row.action == "hidden" || row.action == "hdmi" {
            self.settings.stack.clear();
            ui.set_settings_title("".into());
            ui.set_settings_rows(ModelRc::default());
            // Direct transition: invoking the callback here would reborrow
            // the same RefCell while the Settings state is already borrowed.
            if row.action == "hidden" {
                ui.set_panel(12);
                ui.set_hidden_index(0);
            } else {
                ui.set_panel(10);
                ui.set_quick(10);
                ui.set_quick_index(0);
                self.refresh_quick(ui);
            }
        } else if row.action == "setup" {
            self.settings.stack.clear();
            ui.set_settings_title("".into());
            ui.set_settings_rows(ModelRc::default());
            self.setup(ui, 3);
        } else if let Some(id) = row.action.strip_prefix("page:") {
            if let Some(page) = self.settings.stack.last_mut() {
                page.selected = index;
            }
            self.settings.stack.push(Page {
                id: id.into(),
                title: row.label.to_string(),
                selected: 0,
            });
            self.show_page(ui, -1);
        } else if !row.action.is_empty() {
            let ok = self
                .android
                .call(|env, a| {
                    let action = env.new_string(row.action.as_str())?;
                    env.call_method(
                        a,
                        "settingsApply",
                        "(Ljava/lang/String;I)Z",
                        &[JValue::Object(&action), JValue::Int(direction)],
                    )?
                    .z()
                })
                .unwrap_or(false);
            if !ok {
                ui.set_message("Действие недоступно на этом устройстве".into());
            } else if row.action == "vpn-tile:toggle" {
                // Requery real apps plus the optional action immediately,
                // keeping settings stack, retained focus and phone revision.
                self.refresh(ui);
                self.show_page(ui,index);
            } else if row.action.starts_with("timeout:") && ui.get_section() == "interval" {
                self.setting(ui, -1, 0);
            } else if row.action.starts_with("toggle:")
                || row.action.starts_with("wall:")
                || row.action.starts_with("desk:")
                || row.action.starts_with("desktop:")
                || row.action.starts_with("motion:")
                || row.action.starts_with("vpn:select:")
                || row.action.starts_with("phone:")
                || row.action.starts_with("widget:")
                || row.action.starts_with("timeout:")
                || (row.action == "volume" && direction != 0)
            {
                self.android.preferences(ui);
                if row.action.starts_with("widget:") || row.action.starts_with("desktop:") {
                    self.android.refresh_dashboard(ui);
                    self.sync_focus_inner(ui,true);
                }
                if row.action == "toggle:photo" || row.action == "motion:avatarReset" {
                    self.android.avatar(ui);
                }
                self.show_page(ui, index);
            }
        }
    }

    pub(super) fn open_desktop_editor(&mut self,ui:&Launcher,id:&str) {
        if ui.get_preview_session() || ui.get_desktop_editing() {return;}
        if !self.preview_command(&format!("editor:select-start:{id}"),0) {return;}
        ui.set_widget_index(-1);
        ui.set_desktop_apps_index(-1);
        ui.set_clock_selected(false);
        self.desktop_return=(!id.is_empty()).then(||id.to_owned());
        ui.set_desktop_editing(true);
        self.settings.stack.push(Page{id:"desktop-editor".into(),title:"Редактирование".into(),selected:0});
        self.android.refresh_dashboard(ui);
        self.show_page(ui,0);
        self.desktop_editor_target(ui);
    }

    fn desktop_editor_target(&self,ui:&Launcher) {
        let id=self.android.caption("desktopEditorTarget").unwrap_or_default();
        let card=ui.get_dashboard_cards().iter().position(|row|row.id==id.as_str());
        ui.set_editor_card(card.map_or(-1,|i|i as i32));
        ui.set_clock_selected(id=="clock");
    }

    fn desktop_editor(&mut self,ui:&Launcher,index:i32,direction:i32) {
        let rows=ui.get_settings_rows();
        let proposal=rows.row_data(0).is_some_and(|row|row.action=="editor:accept");
        let action=if index<0 {
            if proposal {"editor:reject".into()} else {"editor:cancel".into()}
        }else {rows.row_data(index as usize).map(|row|row.action).unwrap_or_default()};
        if direction!=0 && !matches!(action.as_str(),"editor:select"|"editor:x"|"editor:y"|"desktop:clockSize") {return;}
        if action=="editor:save" || action=="editor:cancel" {
            if !self.preview_command(if action=="editor:save" {"preview:apply"} else {"preview:cancel"},0) {return;}
            ui.set_desktop_editing(false);
            ui.set_clock_selected(false);
            ui.set_editor_card(-1);
            self.android.preferences(ui);
            self.android.refresh_dashboard(ui);
            self.setting(ui,-1,0);
            if let Some(id)=self.desktop_return.take() {
                ui.set_clock_selected(id=="clock");
                let next=ui.get_dashboard_cards().iter().position(|row|row.id==id.as_str());
                ui.set_widget_index(next.map_or(-1,|i|i as i32));
            }
            return;
        }
        if action.is_empty() {return;}
        if !self.preview_command(action.as_str(),direction) {
            ui.set_message("Нет свободного места для карточки".into());
            return;
        }
        self.android.refresh_dashboard(ui);
        self.show_page(ui,if proposal {0}else{index});
        if ui.get_settings_rows().row_data(0).is_some_and(|row|row.action=="editor:accept") {
            ui.set_setting_index(0);
        }
        self.desktop_editor_target(ui);
    }
}
