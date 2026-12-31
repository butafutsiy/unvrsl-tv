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
        ui.set_dock_scale_step(((motion >> 2) & 7).min(4));
        ui.set_motion_fast(motion & 32 != 0);
        ui.set_glass_economy(motion & (1 << 19) != 0);
        ui.set_dock_size_step(((motion >> 10) & 3).min(2));
        ui.set_dock_gap_step(((motion >> 12) & 3).min(2));
        ui.set_icon_style(((motion >> 16) & 7).min(4));
        ui.set_dock_offset_step(((motion >> 14) & 3).min(2));
    }
}

impl State {
    pub(super) fn preview_command(&self, action: &str, direction: i32) -> bool {
        self.android.call(|env,a| {
            let action=env.new_string(action)?;
            env.call_method(a,"settingsApply","(Ljava/lang/String;I)Z",
                &[JValue::Object(&action),JValue::Int(direction)])?.z()
        }).unwrap_or(false)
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

    pub(super) fn open_media_collection(&mut self, ui: &Launcher, source: usize) {
        let Some(title) = ["YouTube", "LAMPA", "VK Видео", "RUTUBE"].get(source) else { return; };
        self.settings.stack = vec![Page {
            id: format!("widgets-media-{source}"),
            title: (*title).into(),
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
            let closed = self.settings.stack.pop();
            if let Some(page) = self.settings.stack.last() {
                self.show_page(ui, page.selected);
            } else {
                ui.set_settings_title("".into());
                ui.set_settings_rows(ModelRc::default());
                self.prepare_shelf(ui);
                self.sync_focus_inner(ui, true);
                if ui.get_desktop_layout() == 4 {
                    if let Some(provider) = closed.as_ref().and_then(|page| page.id.strip_prefix("widgets-media-"))
                        .and_then(|id| id.parse::<i32>().ok()).filter(|id| (0..4).contains(id)) {
                        ui.set_media_index(provider * 3);
                    }
                }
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
        if row.action=="editor:begin" || row.action=="editor:add" {
            if direction==0 {
                if let Some(page)=self.settings.stack.last_mut(){page.selected=index;}
                self.open_desktop_editor(ui,if row.action=="editor:add" {"add"}else{""});
            }
            return;
        }
        // A horizontal gesture can adjust a control or navigate, never confirm an action.
        let adjustable = matches!(
            row.action.as_str(),
            "desktop:clockSize" | "volume" | "wall:category" | "wall:interval" | "wall:dim" | "wall:source" | "widget:clock" | "widget:clockStyle" | "widget:clockSize" | "widget:align" | "widget:material" | "widget:glassStyle" | "widget:inkMode" | "widget:vpnPlacement"
        ) || row.action.starts_with("widget:move:") || row.action.starts_with("widget:size:")
            || row.action.starts_with("widget:rate:")
            || row.action.starts_with("widget:gridSize:") || row.action.starts_with("widget:gridX:") || row.action.starts_with("widget:gridY:")
            || matches!(row.action.as_str(), "widget:source"|"widget:gridPreset"|"widget:weatherFormat"|"widget:ratesFormat"|"widget:newsFormat"|"widget:noteSize"|"widget:noteAlign"|"widget:mediaSources"|"widget:mediaMode"
                |"desk:idle"|"desk:delay"|"motion:icons"|"motion:dockSize"|"motion:dockGap"|"motion:dockOffset"|"motion:scale"|"motion:mode"|"motion:quality");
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
                // Style-only controls do not move a card or change its identity.
                // Keep D-pad focus and the retained wallpaper intact; only redraw
                // the actual appearance fields and the current settings row.
                let visual_only=matches!(row.action.as_str(),
                    "widget:material"|"widget:glassStyle"|"widget:clockStyle"|"widget:inkMode");
                if !visual_only { self.android.preferences(ui); }
                if row.action.starts_with("widget:") || row.action.starts_with("desktop:") {
                    self.android.refresh_dashboard(ui);
                    if !visual_only { self.sync_focus_inner(ui,true); }
                }
                ui.window().request_redraw();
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
        let moving=rows.row_data(0).is_some_and(|row|row.action=="editor:moveDone");
        if moving {
            let action=match index {
                -4=>"editor:moveX", -5=>"editor:moveY", -1=>"editor:moveCancel", 0=>"editor:moveDone", _=>return,
            };
            if !self.preview_command(action,direction) {
                ui.set_message("Нет свободного места".into());
                return;
            }
            self.android.refresh_dashboard(ui);
            self.show_page(ui,0);
            if index==-1 || index==0 {
                if let Some(i)=ui.get_settings_rows().iter().position(|row|row.action=="editor:moveStart"){
                    ui.set_setting_index(i as i32);
                }
            }
            self.desktop_editor_target(ui);
            return;
        }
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
        if ui.get_settings_rows().row_data(0).is_some_and(|row|row.action=="editor:accept"||row.action=="editor:moveDone") {
            ui.set_setting_index(0);
        }
        self.desktop_editor_target(ui);
    }
}
