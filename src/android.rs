use std::{cell::RefCell, ops::Range, rc::Rc, sync::Arc};

use jni::{
    JNIEnv, JavaVM,
    errors::Result as JniResult,
    objects::{GlobalRef, JIntArray, JObject, JObjectArray, JString, JValue},
};
use slint::android::android_activity::{AndroidApp, MainEvent, PollEvent};
use slint::{
    Color, ComponentHandle, Image, Model, ModelRc, Rgba8Pixel, SharedPixelBuffer, VecModel,
};

use crate::grid::Focus;
use crate::visibility::Hidden;
use i_slint_renderer_skia::into_raster_image;

slint::include_modules!();

mod glass;
mod settings;
mod setup;
mod widgets;

mod loader;
use crate::window::COLUMNS;
use loader::{Job, Loader, Output, Pixels, Poster};
const ICON_SIZE: u32 = 160;
const VPN_TILE: &str = "com.unvrsl.tv.universal.vpn_tile";
fn real_application(pkg:&str)->bool { pkg != settings::PACKAGE && pkg != VPN_TILE }

static WALLPAPER: &[u8; 1920 * 1080 * 4] =
    include_bytes!(concat!(env!("OUT_DIR"), "/youtube.rgba"));

// A model can change in place without replacing its Slint handle.
fn invalidate_grid(ui: &Launcher) {
    if ui.get_optics_ready() {
        ui.set_grid_revision(ui.get_grid_revision().wrapping_add(1));
    }
}

fn release_wallpaper() {
    // SAFETY: include_bytes! is immutable file-backed .rodata. Only discard
    // complete pages inside this single asset. The mapping remains readable
    // and Android can fault the original bytes back in on the next upload.
    unsafe {
        let page = libc::sysconf(libc::_SC_PAGESIZE);
        if page <= 0 {
            return;
        }
        let page = page as usize;
        let base = WALLPAPER.as_ptr() as usize;
        let start = base.next_multiple_of(page);
        let end = (base + WALLPAPER.len()) / page * page;
        if end > start {
            libc::madvise(start as *mut libc::c_void, end - start, libc::MADV_DONTNEED);
        }
    }
}

struct App {
    package: String,
    activity: String,
    category: String,
    library_category: i32,
    title: String,
    icon: Image,
    loaded: bool,
    id: usize,
    entry: GlobalRef,
    revision: i64,
    color: Color,
}

struct Android {
    vm: JavaVM,
    activity: GlobalRef,
}

impl Android {
    fn new(app: &AndroidApp) -> JniResult<Self> {
        // AndroidApp exposes the VM and a global JNI reference for the live NativeActivity.
        let vm = unsafe { JavaVM::from_raw(app.vm_as_ptr().cast()) }?;
        let activity = {
            let env = vm.attach_current_thread()?;
            let activity = unsafe { JObject::from_raw(app.activity_as_ptr().cast()) };
            env.new_global_ref(&activity)?
        };
        Ok(Self { vm, activity })
    }

    fn call<T>(
        &self,
        f: impl FnOnce(&mut JNIEnv<'_>, &JObject<'_>) -> JniResult<T>,
    ) -> JniResult<T> {
        let mut env = self.vm.attach_current_thread()?;
        let result = env.with_local_frame(16, |env| f(env, self.activity.as_obj()));
        if result.is_err() && env.exception_check()? {
            env.exception_describe()?;
            env.exception_clear()?;
        }
        result
    }

    fn apps(&self) -> JniResult<(Vec<App>, Hidden<App>, usize)> {
        self.call(|env, activity| {
            let entries = env
                .call_method(
                    activity,
                    "installedApps",
                    "()[Lcom/altvos/LauncherActivity$AppEntry;",
                    &[],
                )?
                .l()?;
            let entries = JObjectArray::from(entries);
            let mut apps = Vec::new();
            for index in 0..env.get_array_length(&entries)? {
                let app = env.with_local_frame(12, |env| -> JniResult<App> {
                    let entry = env.get_object_array_element(&entries, index)?;
                    Ok(App {
                        package: string_field(env, &entry, "packageName")?,
                        activity: string_field(env, &entry, "activityName")?,
                        category: string_field(env, &entry, "category")?,
                        library_category: env.get_field(&entry,"libraryCategory","I")?.i()?,
                        title: string_field(env, &entry, "title")?,
                        icon: Image::default(),
                        loaded: false,
                        revision: env.get_field(&entry, "revision", "J")?.j()?,
                        id: 0,
                        entry: env.new_global_ref(entry)?,
                        color: Color::from_rgb_u8(40, 54, 76),
                    })
                })?;
                apps.push(app);
            }
            apps.sort_by_cached_key(|app| (app.title.to_lowercase(), app.package.clone()));
            let order = JString::from(
                env.call_method(activity, "order", "()Ljava/lang/String;", &[])?
                    .l()?,
            );
            let order: String = env.get_string(&order)?.into();
            let (mut visible, hidden) = Hidden::split(apps, &order, |a| &a.package);
            if !order
                .lines()
                .any(|line| line.trim_start_matches('!') == settings::PACKAGE)
                && let Some(i) = visible.iter().position(|a| a.package == settings::PACKAGE)
            {
                let tile = visible.remove(i);
                visible.insert(visible.len().min(COLUMNS - 1), tile);
            }
            let favorites = JString::from(
                env.call_method(activity, "favoritePackages", "()Ljava/lang/String;", &[])?.l()?
            );
            let favorites: String = env.get_string(&favorites)?.into();
            // The one-time legacy fallback must not rank the opt-in action
            // ahead of genuine apps and thereby displace six default favorites.
            if favorites == "-" && let Some(i)=visible.iter().position(|a|a.package==VPN_TILE) {
                let tile=visible.remove(i);visible.push(tile);
            }
            let count = crate::grid::arrange_favorites(
                &mut visible, (favorites != "-").then_some(favorites.as_str()), COLUMNS,
                |app| &app.package
            );
            Ok((visible, hidden, count))
        })
    }

    fn navigation_sound(&self, dx: i32, dy: i32) {
        let _ = self.call(|env, activity| {
            env.call_method(activity, "navigationSound", "(II)V",
                &[JValue::Int(dx), JValue::Int(dy)])?.v()
        });
    }

    fn caption(&self, method: &str) -> JniResult<String> {
        self.call(|env, activity| {
            let time = JString::from(
                env.call_method(activity, method, "()Ljava/lang/String;", &[])?
                    .l()?,
            );
            Ok(env.get_string(&time)?.into())
        })
    }

    fn entrance(&self, ui: &Launcher) {
        if self
            .call(|env, a| env.call_method(a, "takeEntrance", "()Z", &[])?.z())
            .unwrap_or(false)
            && ui.get_settings_title().is_empty()
        {
            ui.invoke_enter_home();
        }
    }

    fn cards(&self, epoch: u64) -> JniResult<Option<Vec<Poster>>> {
        self.call(|env, activity| {
            let cards = env
                .call_method(
                    activity,
                    "shelfCards",
                    "(J)[Lcom/altvos/Shelf$Card;",
                    &[JValue::Long(epoch as i64)],
                )?
                .l()?;
            if cards.is_null() {
                return Ok(None);
            }
            let cards = JObjectArray::from(cards);
            let mut list = Vec::new();
            for index in 0..env.get_array_length(&cards)? {
                list.push(env.with_local_frame(16, |env| -> JniResult<Poster> {
                    let item = env.get_object_array_element(&cards, index)?;
                    let title = string_field(env, &item, "title")?;
                    let image = if env
                        .get_field(&item, "pixels", "Landroid/graphics/Bitmap;")?
                        .l()?
                        .is_null()
                    {
                        None
                    } else {
                        let mut buffer = Pixels::new(640, 360);
                        let bytes = buffer.make_mut_bytes();
                        // SAFETY: Card.copyPoster writes synchronously, stores no reference,
                        // and the local JNI handle is deleted before moving the pixels.
                        let direct =
                            unsafe { env.new_direct_byte_buffer(bytes.as_mut_ptr(), bytes.len())? };
                        let copied = env
                            .call_method(
                                &item,
                                "copyPoster",
                                "(Ljava/nio/ByteBuffer;)Z",
                                &[JValue::Object(&direct)],
                            )?
                            .z()?;
                        env.delete_local_ref(direct)?;
                        copied.then_some(buffer)
                    };
                    let continuation = env.get_field(&item, "continuation", "Z")?.z()?;
                    Ok(Poster {
                        section: string_field(env, &item, "section")?,
                        link: string_field(env, &item, "link")?,
                        video: string_field(env, &item, "video")?,
                        refreshing: env.get_field(&item, "refreshing", "Z")?.z()?,
                        detail: string_field(env, &item, "detail")?,
                        progress: env.get_field(&item, "progress", "F")?.f()?,
                        title,
                        pixels: image,
                        continuation,
                    })
                })?);
            }
            Ok(Some(list))
        })
    }

    fn launch(&self, package: &str, activity_name: &str, category: &str) -> JniResult<bool> {
        if !real_application(package) {return Ok(false);}
        self.call(|env, activity| {
            let package = env.new_string(package)?;
            let target = env.new_string(activity_name)?;
            let category = env.new_string(category)?;
            env.call_method(
                activity,
                "openApp",
                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Z",
                &[
                    JValue::Object(&package),
                    JValue::Object(&target),
                    JValue::Object(&category),
                ],
            )?
            .z()
        })
    }
}

fn string_field(env: &mut JNIEnv<'_>, obj: &JObject<'_>, field: &str) -> JniResult<String> {
    let value = env.get_field(obj, field, "Ljava/lang/String;")?.l()?;
    let value = JString::from(value);
    Ok(env.get_string(&value)?.into())
}

fn load_icon(android: &Android, entry: &GlobalRef) -> JniResult<Option<(Pixels, [u8; 3])>> {
    android.call(|env, activity| {
        let pixels = JIntArray::from(
            env.call_method(
                activity,
                "loadIcon",
                "(Lcom/altvos/LauncherActivity$AppEntry;I)[I",
                &[
                    JValue::Object(entry.as_obj()),
                    JValue::Int(ICON_SIZE as i32),
                ],
            )?
            .l()?,
        );
        let count = env.get_array_length(&pixels)? as usize;
        let height = ICON_SIZE * 9 / 8;
        let width = height * 5 / 3;
        let (width, height) = if count == (width * height) as usize {
            (width, height)
        } else if count == (ICON_SIZE * ICON_SIZE) as usize {
            (ICON_SIZE, ICON_SIZE)
        } else {
            return Ok(None);
        };
        let mut argb = vec![0; count];
        env.get_int_array_region(&pixels, 0, &mut argb)?;

        let mut image = SharedPixelBuffer::<Rgba8Pixel>::new(width, height);
        let mask = include_bytes!(concat!(env!("OUT_DIR"), "/banner.mask"));
        for (index, (out, pixel)) in image.make_mut_slice().iter_mut().zip(argb).enumerate() {
            let [alpha, red, green, blue] = pixel.to_be_bytes();
            let alpha = if width > height {
                (alpha as u16 * mask[index] as u16 / 255) as u8
            } else {
                alpha
            };
            *out = Rgba8Pixel::new(red, green, blue, alpha);
        }
        let mut total = [0u32; 3];
        let mut weights = 0;
        for px in image.as_slice().iter().step_by(19).filter(|px| px.a > 128) {
            let w = 1 + (px.r.max(px.g).max(px.b) - px.r.min(px.g).min(px.b)) as u32;
            weights += w;
            for (sum, c) in total.iter_mut().zip([px.r, px.g, px.b]) {
                *sum += c as u32 * w;
            }
        }
        let [r, g, b] = total.map(|sum| (sum / weights.max(1)) as u8);
        Ok(Some((image, [r, g, b])))
    })
}

impl App {
    fn tile(&self, slot: usize) -> AppTile {
        AppTile {
            slot: slot as i32,
            title: self.title.as_str().into(),
            icon: self.icon.clone(),
            color: self.color,
            settings: self.package == settings::PACKAGE,
            vpn: self.package == VPN_TILE,
            banner: self.icon.size().width > self.icon.size().height,
        }
    }
}

// Two broad pools of colour from the poster, dark enough for the shelf captions.
fn poster_tint(image: &Pixels, right: bool) -> Color {
    let mut rgb = [0u32; 3];
    let mut count = 0;
    for row in image.as_slice().chunks_exact(640).step_by(12) {
        let half = if right { &row[320..] } else { &row[..320] };
        for px in half.iter().step_by(12) {
            rgb[0] += px.r as u32;
            rgb[1] += px.g as u32;
            rgb[2] += px.b as u32;
            count += 1;
        }
    }
    let [r, g, b] = rgb.map(|v| (13 + v / (count * 4)) as u8);
    Color::from_rgb_u8(r, g, b)
}

fn select_trailer(ui: &Launcher) {
    ui.set_expanded(false);
    ui.set_playing(false);
    ui.set_paused(false);
    let first = ui
        .get_stories()
        .iter()
        .position(|row| !row.video.is_empty());
    ui.set_trailer(first.map_or(-1, |i| i as i32));
}

struct State {
    android: Arc<Android>,
    loader: Loader,
    catalogue: u64,
    settings: settings::Settings,
    shelf_epoch: u64,
    window: Vec<usize>,
    library_slots: Vec<usize>,
    focus: Focus,
    apps: Vec<App>,
    favorite_count: usize,
    catalogue_retries: u8,
    library: bool,
    home_package: String,
    hidden: Hidden<App>,
    shelf: String,
    models: std::collections::VecDeque<(String, ModelRc<Story>, i32, std::time::Instant)>,
    selected: usize,
    visible: bool,
    origin: Option<usize>,
    // Captured at OK, not looked up again by the current focus. PackageManager
    // refreshes during a delayed cold launch cannot select the wrong app.
    pending_launch: Option<(String,String,String)>,
    desktop_return: Option<String>,
}

impl State {
    fn refresh(&mut self, ui: &Launcher) {
        self.reconcile_appearance_preview(ui);
        self.cancel(ui);
        ui.invoke_close_menus();
        self.visible = true;
        ui.set_active(true);
        self.android.preferences(ui);
        if self.apps.is_empty() && ui.get_settings_title().is_empty() {
            // Let the first app model and focus reach the event loop before
            // requesting provider rows.
            let android = self.android.clone();
            let weak = ui.as_weak();
            slint::Timer::single_shot(std::time::Duration::from_millis(180), move || {
                if let Some(ui) = weak.upgrade() {
                    if ui.get_active() && ui.get_setup_page() < 0 {
                        android.refresh_dashboard(&ui);
                        // A cold startup's first icon window was still the
                        // compact Dock when deferred prefs reveal Apps mode.
                        // Retarget the loader to the visible ten-tile desktop.
                        if ui.get_desktop_layout()==3 {ui.invoke_desktop_app_focus();}
                    }
                }
            });
        } else {
            self.android.refresh_dashboard(ui);
        }
        self.show_page(ui, ui.get_setting_index());
        self.refresh_quick(ui);

        match self.android.apps() {
            Ok((mut apps, hidden, favorite_count)) => {
                self.favorite_count = favorite_count;
                let focus_count = if self.library { apps.len() } else { favorite_count };
                let retained = match self.focus {
                    Focus::App(index) => self.apps.get(index).and_then(|selected| {
                        apps.iter().position(|app| app.package == selected.package)
                    }),
                    _ => None,
                };
                self.focus = self.focus.after_refresh(
                    retained.filter(|i| *i < focus_count), focus_count, !self.library
                );
                let row = match self.focus {
                    Focus::App(i) => i / COLUMNS,
                    _ => 0,
                };
                let previous: std::collections::HashMap<_, _> =
                    self.apps.iter().map(|a| (a.package.as_str(), a)).collect();
                let range = crate::grid::catalogue_window(self.library,row,apps.len(),favorite_count,COLUMNS);
                for slot in (0..range.start.min(COLUMNS)).chain(range) {
                    let app = &mut apps[slot];
                    if let Some(old) = previous
                        .get(app.package.as_str())
                        .filter(|old| old.revision == app.revision && old.title == app.title)
                    {
                        app.icon = old.icon.clone();
                        app.loaded = old.loaded;
                        app.color = old.color;
                    }
                }
                self.apps = apps;
                self.hidden = hidden;
                self.rebuild(ui);
                // PackageManager can transiently omit valid apps during startup,
                // enable/disable, replacement or profile visibility changes.
                // A refresh is not a user edit: never persist the projection.
                // Only establish the legacy default if still uninitialized.
                let _ = self.initialize_catalogue();
            }
            Err(error) => {
                eprintln!("Could not query installed apps: {error}");
                let retained = match self.focus {
                    Focus::App(index) => Some(index),
                    _ => None,
                };
                let count = if self.library { self.apps.len() } else { self.favorite_count };
                self.focus = self.focus.after_refresh(retained.filter(|i| *i < count), count, !self.library);
                ui.set_message("Не удалось обновить список приложений".into());
            }
        }
        ui.set_clock(self.android.caption("clockText").unwrap_or_default().into());

        // A permission dialog can pause and resume the activity without a Stop.
        self.sync_focus_inner(ui, true);
        self.loader.refresh_panel(ui);
    }

    fn rebuild(&mut self, ui: &Launcher) {
        // Old image jobs refer to the previous model's row IDs.
        self.catalogue += 1;
        self.window.clear();
        self.refresh_library_projection(ui);
        self.selected = self.selected.min(self.apps.len().saturating_sub(1));
        let row = match self.focus {
            Focus::App(i) => i / COLUMNS,
            _ => 0,
        };
        let keep = self.desired_window(ui,row);
        let tiles: Vec<_> = self
            .apps
            .iter_mut()
            .enumerate()
            .map(|(i, a)| {
                a.id = i;
                if i >= COLUMNS && !keep.contains(&i) {
                    a.icon = Image::default();
                    a.loaded = false;
                }
                a.tile(i)
            })
            .collect();
        invalidate_grid(ui);
        ui.set_applications(ModelRc::new(VecModel::from(tiles)));
        ui.set_favorite_count(self.favorite_count as i32);
        self.prepare_shelf(ui);
        for app in self.hidden.items_mut() {
            app.icon = Image::default();
            app.loaded = false;
        }
        let names: Vec<slint::SharedString> = self
            .hidden
            .items()
            .map(|a| a.title.as_str().into())
            .collect();
        ui.set_hidden_names(ModelRc::new(VecModel::from(names)));
        if self.apps.is_empty() {
            ui.set_youtube(false);
            ui.set_brand(Color::from_rgb_u8(68, 102, 120));
        }
    }

    fn prepare_shelf(&mut self, ui: &Launcher) {
        let dock: Vec<_> = self
            .apps
            .iter()
            .take(self.favorite_count)
            .filter(|a| ui.get_enable_shelf() && real_application(&a.package))
            .map(|a| a.package.as_str())
            .collect();
        self.models.retain(|m| dock.contains(&m.0.as_str()));
        let _ = self.android.call(|env, a| {
            let list = env.new_string(dock.join(","))?;
            env.call_method(
                a,
                "prepareShelf",
                "(Ljava/lang/String;)V",
                &[JValue::Object(&list)],
            )?
            .v()
        });
    }

    fn hide(&mut self, ui: &Launcher) {
        let Focus::App(index) = self.focus else {
            return;
        };
        if self.origin.is_some() {
            return;
        }
        let Some(hidden_index) = self.hidden.hide(&mut self.apps, index) else {
            return;
        };
        let previous_count = self.favorite_count;
        if index < self.favorite_count { self.favorite_count -= 1; }
        if self.save().is_err() {
            self.hidden.restore(&mut self.apps, hidden_index);
            self.favorite_count = previous_count;
            ui.set_message("Не удалось скрыть приложение".into());
            return;
        }
        let count = if self.library { self.apps.len() } else { self.favorite_count };
        self.focus = if count == 0 {
            if self.library { Focus::None } else { Focus::Profile }
        } else { Focus::App(index.min(count - 1)) };
        self.rebuild(ui);
        self.sync_focus(ui);
    }

    fn restore(&mut self, ui: &Launcher, index: usize) {
        let Some(slot) = self.hidden.restore(&mut self.apps, index) else {
            return;
        };
        let restored = slot.max(self.favorite_count);
        if restored != slot { crate::grid::relocate(&mut self.apps, slot, restored); }
        if self.save().is_err() {
            if restored != slot { crate::grid::relocate(&mut self.apps, restored, slot); }
            self.hidden.hide(&mut self.apps, slot);
            ui.set_message("Не удалось вернуть приложение".into());
            return;
        }
        // Keep the same Dock selection while the list is open.
        if restored <= self.selected && self.library {
            self.selected = (self.selected + 1).min(self.apps.len().saturating_sub(1));
            self.focus = Focus::App(self.selected);
        }
        self.rebuild(ui);
        ui.set_hidden_index(index.min(self.hidden.items().len().saturating_sub(1)) as i32);
        self.sync_focus(ui);
    }

    fn load_next(&mut self, ui: &Launcher) {
        if self.loader.busy || !self.visible {
            return;
        }
        let entries: Vec<_> = std::iter::once(self.selected).filter(|i|self.window.contains(i))
            .chain(self.window.iter().copied().filter(|i|*i!=self.selected))
            .chain((0..self.apps.len().min(COLUMNS)).filter(|i|!self.window.contains(i)))
            .map(|slot| &self.apps[slot])
            .filter(|app| !app.loaded && real_application(&app.package))
            .take(3)
            .map(|a| (a.id, a.entry.clone()))
            .collect();
        if !entries.is_empty() {
            self.loader.submit(ui, self.catalogue, Job::Icons(entries));
        }
    }

    fn images_ready(&mut self, ui: &Launcher) {
        let Some((epoch, result)) = self.loader.completed() else {
            return;
        };
        if !self.visible {
            return;
        }
        match result {
            Output::Icons(batch) if self.catalogue == epoch => {
                let model = ui.get_applications();
                invalidate_grid(ui);
                for (id, icon) in batch {
                    // Dragging can move an app between submission and completion.
                    let Some(slot) = self
                        .window
                        .iter().copied()
                        .chain(0..self.apps.len().min(COLUMNS))
                        .find(|&i| self.apps[i].id == id)
                    else {
                        continue;
                    };
                    let app = &mut self.apps[slot];
                    app.loaded = true;
                    if let Some((pixels, [r, g, b])) = icon {
                        app.icon = into_raster_image(Image::from_rgba8(pixels));
                        app.color = Color::from_rgb_u8(r, g, b);
                        model.set_row_data(id, app.tile(slot));
                        if app.package == self.shelf {
                            ui.set_brand(app.color);
                        }
                    }
                }
            }
            Output::Cards(Some(cards)) if self.shelf_epoch == epoch => {
                let refreshing = cards.first().is_some_and(|c| c.refreshing);
                let count = cards.iter().take_while(|c| c.continuation).count() as i32;
                let stories: Vec<_> = cards
                    .into_iter()
                    .map(|c| Story {
                        title: c.title.into(),
                        section: c.section.into(),
                        link: c.link.into(),
                        video: c.video.into(),
                        detail: c.detail.into(),
                        progress: c.progress,
                        left: c
                            .pixels
                            .as_ref()
                            .map(|p| poster_tint(p, false))
                            .unwrap_or(ui.get_brand()),
                        right: c
                            .pixels
                            .as_ref()
                            .map(|p| poster_tint(p, true))
                            .unwrap_or(ui.get_brand()),
                        continuation: c.continuation,
                        image: c
                            .pixels
                            .map(Image::from_rgba8_premultiplied)
                            .map(into_raster_image)
                            .unwrap_or_default(),
                    })
                    .collect();
                let model = ModelRc::new(VecModel::from(stories));
                // Never reorder the row under a moving focus.
                if ui.get_card() < 0 && !ui.get_playing() {
                    ui.set_continues(count);
                    ui.set_stories(model.clone());
                    select_trailer(ui);
                }
                self.models.retain(|m| m.0 != self.shelf);
                if !refreshing {
                    self.models.push_front((
                        self.shelf.clone(),
                        model,
                        count,
                        std::time::Instant::now(),
                    ));
                    self.models.truncate(3);
                }
                ui.set_pending(refreshing);
            }
            _ => (),
        }
        self.load_next(ui);
    }

    fn relocate(&mut self, ui: &Launcher, from: usize, to: usize) {
        invalidate_grid(ui);
        crate::grid::relocate(&mut self.apps, from, to);
        let model = ui.get_applications();
        for i in from.min(to)..=from.max(to) {
            let app = &mut self.apps[i];
            if i >= COLUMNS && !self.window.contains(&i) {
                app.loaded = false;
                app.icon = Image::default();
            }
            model.set_row_data(app.id, app.tile(i));
        }
    }

    fn sync_focus(&mut self, ui: &Launcher) {
        self.sync_focus_inner(ui, false);
    }

    fn desktop_window(&self,ui:&Launcher)->Option<Range<usize>> {
        if self.library || ui.get_desktop_layout()!=3 {return None;}
        let start=ui.get_desktop_apps_index().max(0) as usize / 10 * 10;
        Some(start.min(self.apps.len())..(start+10).min(self.apps.len()))
    }

    fn refresh_library_projection(&mut self,ui:&Launcher) {
        if !self.library {return;}
        let slots=crate::app_library::slots(ui.get_library_filter(),ui.get_library_query().as_str(),self.favorite_count,
            self.apps.iter().map(|a|(a.title.as_str(),a.package.as_str(),crate::app_library::classify(&a.package,a.library_category))));
        if slots!=self.library_slots || ui.get_library_positions().row_count()!=self.apps.len() {
            let mut pos=vec![-1;self.apps.len()];
            for (i,&slot) in slots.iter().enumerate(){pos[slot]=i as i32;}
            ui.set_library_positions(ModelRc::new(VecModel::from(pos)));
            ui.set_library_result_count(slots.len() as i32);
            self.library_slots=slots;
        }
        if !matches!(self.focus,Focus::App(i) if self.library_slots.contains(&i)) {
            self.focus=self.library_slots.first().copied().map(Focus::App).unwrap_or(Focus::None);
        }
    }

    fn desired_window(&self,ui:&Launcher,row:usize)->Vec<usize>{
        if !self.visible {return Vec::new();}
        if self.library {
            // Same bounded resident window as the original grid; project it
            // onto stable catalogue indices without sorting or rewriting storage.
            let visual_row=match self.focus {Focus::App(i)=>self.library_slots.iter().position(|&v|v==i).unwrap_or(0)/COLUMNS,_=>0};
            crate::grid::catalogue_window(true,visual_row,self.library_slots.len(),self.favorite_count,COLUMNS)
                .map(|p|self.library_slots[p]).collect()
        } else {
            self.desktop_window(ui).unwrap_or_else(||crate::grid::catalogue_window(false,row,self.apps.len(),self.favorite_count,COLUMNS)).collect()
        }
    }

    fn sync_focus_inner(&mut self, ui: &Launcher, resumed: bool) {
        self.refresh_library_projection(ui);
        let row = match self.focus {
            Focus::App(i) => i / COLUMNS,
            _ => 0,
        };
        let next = self.desired_window(ui,row);
        let window_changed = next != self.window;
        if window_changed {
            invalidate_grid(ui);
            let model = ui.get_applications();
            // Keep the six Dock textures through the full scroll animation.
            // Stop still releases every texture, including the pinned row.
            if !self.visible {
                for app in self.apps.iter_mut().take(COLUMNS) {
                    app.icon = Image::default();
                    app.loaded = false;
                    model.set_row_data(app.id, app.tile(app.id));
                }
            }
            let app_count=self.apps.len();
            for slot in self
                .window
                .iter().copied()
                .filter(|i| *i >= COLUMNS && *i<app_count && !next.contains(i))
            {
                let app = &mut self.apps[slot];
                app.icon = Image::default();
                app.loaded = false;
                model.set_row_data(app.id, app.tile(slot));
            }
            self.window = next;
        }
        if let Focus::App(i) = self.focus {
            self.selected = i;
            if !self.library && i < self.favorite_count {
                self.home_package = self.apps[i].package.clone();
            }
        }
        ui.set_library_open(self.library);
        ui.set_favorite_count(self.favorite_count as i32);
        let app = self.apps.get(self.selected);
        let pkg = app
            .filter(|_| self.visible && !self.library && self.selected < self.favorite_count)
            .map(|a| a.package.as_str())
            .unwrap_or("");
        let changed = self.shelf != pkg;
        if changed || (resumed && !pkg.is_empty()) {
            if !pkg.is_empty() {
                ui.set_youtube(
                    !ui.get_custom_wall()
                        && ui.get_enable_youtube()
                        && pkg == "com.google.android.youtube.tv",
                );
                ui.set_gear(pkg == settings::PACKAGE);
            }
            if pkg.is_empty() && self.visible {
                ui.set_retained_left(ui.get_tint());
                ui.set_retained_right(ui.get_lower_tint());
            }
            self.shelf_epoch += 1;
            self.shelf = pkg.to_owned();
            let allowed = !pkg.is_empty() && real_application(pkg) && ui.get_enable_shelf();
            let cached = self.models.iter().find(|m| allowed && m.0 == pkg);
            if changed || ui.get_card() < 0 || !allowed || cached.is_none() {
                ui.set_continues(cached.map_or(0, |m| m.2));
                ui.set_stories(cached.map(|m| m.1.clone()).unwrap_or_default());
                ui.set_card(-1);
                select_trailer(ui);
            }
            let query =
                allowed && (resumed || cached.is_none_or(|m| m.3.elapsed().as_secs() >= 60));
            let permission_needed = self
                .android
                .call(|env, activity| {
                    let name = env.new_string(if query { pkg } else { "" })?;
                    env.call_method(
                        activity,
                        "requestShelf",
                        "(Ljava/lang/String;JZZ)Z",
                        &[
                            JValue::Object(&name),
                            JValue::Long(self.shelf_epoch as i64),
                            JValue::Bool(cached.is_some() as u8),
                            JValue::Bool(resumed as u8),
                        ],
                    )?
                    .z()
                })
                .ok();
            ui.set_offer_listings(permission_needed == Some(true));
            ui.set_pending(query && permission_needed == Some(false));
            if !pkg.is_empty() {
                ui.set_brand(if pkg == settings::PACKAGE {
                    Color::from_rgb_u8(185, 194, 187)
                } else {
                    app.unwrap().color
                });
                if changed {
                    ui.invoke_reveal();
                }
            }
        }
        ui.set_hero(app.map_or(0, |a| a.id as i32));
        if !self.library { ui.set_column(self.selected as i32); }
        ui.set_profile_focused(self.focus == Focus::Profile);
        ui.set_focused_index(match self.focus {
            Focus::App(index) => index as i32,
            _ => -1,
        });
        if window_changed {
            self.load_next(ui);
        }
    }

    fn catalogue_order(&self) -> (String,String) {
        let order = self.hidden.order(&self.apps, |a| &a.package);
        let favorites = self.apps.iter().take(self.favorite_count)
            .map(|app| app.package.as_str()).collect::<Vec<_>>().join("\n");
        (order,favorites)
    }

    fn initialize_catalogue(&self) -> JniResult<()> {
        self.android.call(|env, a| {
            let value = env.call_method(a, "favoritePackages", "()Ljava/lang/String;", &[])?.l()?;
            let value = JString::from(value);
            let favorites: String = env.get_string(&value)?.into();
            if favorites != "-" { return Ok(()); }
            let (order, pinned)=self.catalogue_order();
            let order = env.new_string(order)?;
            let pinned = env.new_string(pinned)?;
            env.call_method(a, "initializeCatalogue",
                "(Ljava/lang/String;Ljava/lang/String;)V",
                &[JValue::Object(&order), JValue::Object(&pinned)])?.v()
        })
    }

    fn save(&self) -> JniResult<()> {
        let (order,favorites)=self.catalogue_order();
        self.android.call(|env, a| {
            let value = env.new_string(order)?;
            let pinned = env.new_string(favorites)?;
            env.call_method(
                a,
                "saveCatalogue",
                "(Ljava/lang/String;Ljava/lang/String;)V",
                &[JValue::Object(&value), JValue::Object(&pinned)],
            )?
            .v()
        })
    }

    fn phone_catalogue_revision(&self)->String {
        crate::phone_catalogue::revision(
            self.catalogue,&self.hidden.order(&self.apps,|a|&a.package),self.favorite_count,
            self.apps.iter().map(|app|(&app.package,&app.title,app.revision))
        )
    }

    fn phone_catalogue_snapshot(&self)->Option<String> {
        crate::phone_catalogue::snapshot(
            &self.phone_catalogue_revision(),self.favorite_count,COLUMNS,
            self.apps.iter().map(|app|(app.package.as_str(),
                if app.package==VPN_TILE {"VPN · переключатель"} else {app.title.as_str()}))
        )
    }

    // PackageManager can change while the TV remains on Home. Compare the
    // authoritative native catalogue with a fresh query before phone read/save.
    // If needed, use the existing refresh path; never restore hidden apps here.
    fn phone_catalogue_refresh(&mut self,ui:&Launcher)->Result<bool,()> {
        let (actual,hidden,favorites)=self.android.apps().map_err(|_|())?;
        let changed=favorites!=self.favorite_count
            || self.hidden.order(&self.apps,|a|&a.package)!=hidden.order(&actual,|a|&a.package)
            || actual.len()!=self.apps.len()
            || actual.iter().zip(self.apps.iter()).any(|(a,b)|
                a.package!=b.package||a.revision!=b.revision||a.title!=b.title);
        if changed{self.refresh(ui);}
        Ok(changed)
    }

    fn commit_phone_catalogue(&self,request:i64)->i32 {
        let (order,favorites)=self.catalogue_order();
        self.android.call(|env,a|{
            let order=env.new_string(order)?;
            let favorites=env.new_string(favorites)?;
            env.call_method(a,"commitPhoneCatalogue","(JLjava/lang/String;Ljava/lang/String;)I",
                &[JValue::Long(request),JValue::Object(&order),JValue::Object(&favorites)])?.i()
        }).unwrap_or(500)
    }

    fn apply_phone_catalogue(&mut self,ui:&Launcher,request:i64,raw:&str)->(i32,String) {
        let Some(edit)=crate::phone_catalogue::parse_edit(raw,COLUMNS) else {
            return (400,"invalid catalogue".into());
        };
        match self.phone_catalogue_refresh(ui) {
            Ok(false)=>(),
            Ok(true)=>return (412,"catalogue changed".into()),
            Err(())=>return (503,"catalogue unavailable".into()),
        }
        if edit.revision!=self.phone_catalogue_revision(){
            return (412,"catalogue changed".into());
        }
        let Some(order)=crate::phone_catalogue::plan(
            self.apps.iter().map(|a|a.package.as_str()),&edit.packages
        ) else {return (400,"invalid membership".into());};
        let previous_count=self.favorite_count;
        let old_focus=self.focus;
        let focus_package=match old_focus {
            Focus::App(i)=>self.apps.get(i).map(|app|app.package.clone()),
            _=>None,
        };
        let inverse=crate::phone_catalogue::permute(&mut self.apps,&order);
        self.favorite_count=edit.favorites;
        // The JVM checks the same pending authenticated session, foreground,
        // timeout and preview state immediately under the commit lock.
        let code=self.commit_phone_catalogue(request);
        if code!=200{
            crate::phone_catalogue::permute(&mut self.apps,&inverse);
            self.favorite_count=previous_count;
            return (code,"not committed".into());
        }
        let count=if self.library{self.apps.len()}else{self.favorite_count};
        let retained=focus_package.as_ref().and_then(|pkg|
            self.apps.iter().position(|a|&a.package==pkg)).filter(|&i|i<count);
        self.focus=old_focus.after_refresh(retained,count,!self.library);
        self.selected=self.apps.iter().take(self.favorite_count)
            .position(|a|a.package==self.home_package).unwrap_or(0);
        self.rebuild(ui);
        self.sync_focus(ui);
        // ACK only after durable save and UI/model refresh; new revision makes
        // repeated old drafts stale. Hidden positions never left Hidden.order.
        match self.phone_catalogue_snapshot(){
            Some(data)=>(200,data),
            None=>(500,"saved; reload catalogue".into()),
        }
    }

    fn handle_phone_catalogue(&mut self,ui:&Launcher) {
        let Ok(raw)=self.android.caption("takePhoneCatalogue") else{return;};
        let mut lines=raw.splitn(3,'\n');
        let Some(request)=lines.next().and_then(|id|id.parse::<i64>().ok()) else{return;};
        let operation=lines.next().unwrap_or("");
        let body=lines.next().unwrap_or("");
        let (code,response)=match operation{
            "R" if body.is_empty()=>match self.phone_catalogue_refresh(ui){
                Ok(_)=>match self.phone_catalogue_snapshot(){
                    Some(data)=>(200,data),None=>(413,"catalogue too large".into()),
                },
                Err(())=>(503,"catalogue unavailable".into()),
            },
            "W"=>self.apply_phone_catalogue(ui,request,body),
            _=>(400,"invalid catalogue request".into()),
        };
        let _=self.android.call(|env,a|{
            let response=env.new_string(response)?;
            env.call_method(a,"completePhoneCatalogue","(JILjava/lang/String;)V",
                &[JValue::Long(request),JValue::Int(code),JValue::Object(&response)])?.v()
        });
    }

    fn open_library(&mut self, ui: &Launcher) {
        if self.library || self.origin.is_some() || !self.visible || ui.get_launching()
            || !ui.get_settings_title().is_empty() || ui.get_panel() >= 0 || ui.get_setup_page() >= 0
            || ui.get_action_index() >= 0 || ui.get_hidden_index() >= 0
        { return; }
        self.library = true;
        ui.set_library_filter(0);
        ui.set_library_query("".into());
        ui.set_library_header(-1);
        ui.set_library_search_open(false);
        ui.set_card(-1);
        ui.invoke_close_menus();
        self.focus = if self.apps.is_empty() { Focus::None } else {
            Focus::App(if self.favorite_count < self.apps.len() { self.favorite_count }
                else { self.selected.min(self.apps.len() - 1) })
        };
        self.sync_focus(ui);
    }

    fn close_library(&mut self, ui: &Launcher) {
        if self.origin.is_some() { self.cancel(ui); }
        self.library = false;
        ui.set_library_header(-1);
        ui.set_library_search_open(false);
        ui.invoke_close_menus();
        self.selected = self.apps.iter().take(self.favorite_count)
            .position(|a| a.package == self.home_package).unwrap_or(0);
        self.focus = if self.favorite_count == 0 { Focus::Profile } else { Focus::App(self.selected) };
        self.sync_focus(ui);
    }

    fn toggle_favorite(&mut self, ui: &Launcher) {
        let Focus::App(index) = self.focus else { return };
        if self.origin.is_some() { return; }
        let previous = self.favorite_count;
        let Some((to,count)) = crate::grid::favorite_toggle(&mut self.apps,index,previous,COLUMNS) else {return};
        self.favorite_count = count;
        if self.save().is_err() {
            crate::grid::relocate(&mut self.apps,to,index);
            self.favorite_count = previous;
            ui.set_message("Не удалось сохранить избранное".into());
            return;
        }
        if self.library { self.focus = Focus::App(to); }
        else if count == 0 { self.focus = Focus::Profile; }
        else { self.focus = Focus::App(index.min(count - 1)); }
        self.rebuild(ui);
        self.sync_focus(ui);
    }

    fn cancel(&mut self, ui: &Launcher) {
        if let (Some(from), Focus::App(i)) = (self.origin.take(), self.focus) {
            self.relocate(ui, i, from);
            self.focus = Focus::App(from);
        }
        ui.set_moving(false);
    }

    fn activate(&mut self, ui: &Launcher) {
        if ui.get_launching() {return;}
        self.pending_launch=None;
        if self.origin.is_some() {
            if self.save().is_ok() {
                self.prepare_shelf(ui);
                self.origin = None;
                ui.set_moving(false);
                self.android.navigation_sound(0, 0);
            } else {
                ui.set_message("Не удалось сохранить порядок".into());
            }
            return;
        }
        ui.set_message("".into());
        if matches!(self.focus,Focus::App(index) if self.apps.get(index).is_some_and(|app|app.package==VPN_TILE)) {
            if !ui.get_active() || ui.get_preview_session() || !ui.get_settings_title().is_empty()
                || ui.get_panel()>=0 || ui.get_launching() || ui.get_setup_page()>=0 {return;}
            // One ordinary native OK/tap invokes exactly the existing route.
            // No launch animation, service, extra intent or guessed VPN state.
            let ok=self.android.call(|env,a|{
                let action=env.new_string("vpn:open")?;
                env.call_method(a,"settingsApply","(Ljava/lang/String;I)Z",
                    &[JValue::Object(&action),JValue::Int(0)])?.z()
            }).unwrap_or(false);
            if ok {
                self.android.navigation_sound(0,0);
                self.loader.refresh_panel(ui);
            } else {
                ui.set_message("VPN недоступен на этом устройстве".into());
            }
            return;
        }
        let chosen = if ui.get_expanded() {
            ui.get_trailer()
        } else {
            ui.get_card()
        };
        if let Some(row) = ui.get_stories().row_data(chosen as usize) {
            if !self
                .android
                .call(|env, a| {
                    let pkg = env.new_string(&self.shelf)?;
                    let link = env.new_string(row.link.as_str())?;
                    env.call_method(
                        a,
                        "openCard",
                        "(Ljava/lang/String;Ljava/lang/String;)Z",
                        &[JValue::Object(&pkg), JValue::Object(&link)],
                    )?
                    .z()
                })
                .unwrap_or(false)
            {
                ui.set_message("Не удалось открыть карточку".into());
            } else {
                self.android.navigation_sound(0, 0);
            }
            return;
        }
        match self.focus {
            Focus::App(index) => {
                if let Some(app) = self.apps.get(index) {
                    if app.package == settings::PACKAGE {
                        // Resolve the menu before the transition starts. It shares
                        // the launcher window and needs no Android intent.
                        self.open_settings(ui);
                        self.android.navigation_sound(0,0);
                        return;
                    } else {
                        self.pending_launch=Some((app.package.clone(),app.activity.clone(),app.category.clone()));
                    }
                    ui.set_launching(true);
                    self.android.navigation_sound(0, 0);
                    return;
                }
                self.refresh(ui);
                ui.set_message("Не удалось запустить приложение".into());
            }
            Focus::Profile => {
                self.loader.refresh_panel(ui);
                ui.set_panel(1);
                self.android.navigation_sound(0, 0);
            }
            Focus::None => (),
        }
    }
}

#[unsafe(no_mangle)]
fn android_main(app: AndroidApp) {
    if let Err(error) = run(app) {
        eprintln!("altvOS could not start: {error}");
    }
}

fn run(app: AndroidApp) -> Result<(), Box<dyn std::error::Error>> {
    let android = Arc::new(Android::new(&app)?);
    let state = Rc::new(RefCell::new(State {
        loader: Loader::new(android.clone())?,
        android,
        catalogue: 0,
        settings: settings::Settings::default(),
        shelf_epoch: 0,
        window: Vec::new(),
        library_slots: Vec::new(),
        focus: Focus::None,
        apps: Vec::new(),
        favorite_count: 0,
        catalogue_retries: 2,
        library: false,
        home_package: String::new(),
        hidden: Hidden::new(),
        shelf: String::new(),
        models: Default::default(),
        selected: 0,
        visible: false,
        origin: None,
        pending_launch: None,
        desktop_return: None,
    }));

    let resume = Rc::new(glass::Resume::default());
    let ui_for_resume = Rc::new(RefCell::new(slint::Weak::<Launcher>::default()));
    slint::android::init_with_event_listener(app, {
        let state = state.clone();
        let ui_for_resume = ui_for_resume.clone();
        let resume = resume.clone();
        move |event| {
            if matches!(event, PollEvent::Main(MainEvent::Pause))
                && let Some(ui) = ui_for_resume.borrow().upgrade()
                && !ui.get_submitted()
            {
                ui.set_launching(false);
            }
            if matches!(event, PollEvent::Main(MainEvent::TerminateWindow { .. }))
                && let Some(ui) = ui_for_resume.borrow().upgrade()
            {
                resume.detached(&ui, &state.borrow().android);
            }
            if matches!(event, PollEvent::Main(MainEvent::Stop)) {
                if let Some(ui) = ui_for_resume.borrow().upgrade() {
                    let mut state = state.borrow_mut();
                    ui.set_launching(false);
                    state.cancel(&ui);
                    state.visible = false;
                    resume.pending.set(false);
                    if resume.es3.get() {
                        // Only the currently visible shelf is needed for the first frame.
                        let shelf = state.shelf.clone();
                        state.models.retain(|m| m.0 == shelf);
                        state.shelf_epoch += 1;
                        ui.set_pending(false);
                        ui.set_expanded(false);
                        ui.set_playing(false);
                        ui.set_trailer(-1);
                    } else {
                        state.models.clear();
                    }
                    ui.set_active(false);
                    // MediaSession artwork and app-published metadata are ephemeral.
                    // Drop renderer copies while another app is foreground.
                    ui.set_media_entries(ModelRc::default());ui.set_media_revision(-1);ui.set_media_index(-1);
                    ui.set_media_widget_art(Image::default());ui.set_media_widget_art_key("".into());
                    ui.set_spotify_artwork(Image::default());
                    ui.set_spotify_artwork_key("".into());
                    let rows=ui.get_dashboard_cards();
                    if rows.iter().any(|r|matches!(r.id.as_str(),"spotify"|"media"|"youtube"|"lampa"|"vkvideo"|"rutube")) {
                        let retained=rows.iter().filter(|r|!matches!(r.id.as_str(),"spotify"|"media"|"youtube"|"lampa"|"vkvideo"|"rutube")).collect::<Vec<_>>();
                        ui.set_dashboard_cards(ModelRc::new(VecModel::from(retained)));
                    }
                    ui.invoke_close_menus();
                    state.catalogue += 1;
                    if !resume.es3.get() {
                        ui.set_youtube(false);
                    }
                    if ui.get_quick() < 0 {
                        ui.set_panel(-1);
                    }
                    if !resume.es3.get() {
                        state.sync_focus(&ui);
                    }
                }
            }
            if matches!(event, PollEvent::Main(MainEvent::GainedFocus)) {
                if let Some(ui) = ui_for_resume.borrow().upgrade() {
                    state.borrow().android.entrance(&ui);
                    state.borrow().refresh_quick(&ui);
                }
            }
            if matches!(event, PollEvent::Main(MainEvent::Resume { .. })) {
                if let Some(ui) = ui_for_resume.borrow().upgrade() {
                    state.borrow_mut().reconcile_appearance_preview(&ui);
                    state.borrow_mut().catalogue_retries = 2;
                    ui.set_message("".into());
                    ui.set_launching(false);
                    if resume.es3.get()
                        && !state.borrow().visible
                        && !state.borrow().apps.is_empty()
                    {
                        // Reuse CPU-side images while Android recreates the window.
                        // Query PackageManager only after the first frame.
                        state.borrow_mut().visible = true;
                        ui.set_active(true);
                        resume.pending.set(true);
                        ui.window().request_redraw();
                    } else {
                        state.borrow_mut().refresh(&ui);
                    }
                    state.borrow().android.entrance(&ui);
                }
            }
        }
    })?;

    let ui = Launcher::new()?;
    state.borrow_mut().setup(&ui, -1);
    ui.on_setup_action({
        let state = state.clone();
        let ui = ui.as_weak();
        move |command| {
            if let Some(ui) = ui.upgrade() {
                state.borrow_mut().setup(&ui, command);
            }
        }
    });
    ui.on_release_wallpaper(release_wallpaper);
    ui.set_wallpaper(i_slint_renderer_skia::static_rgba(WALLPAPER, 1920, 1080));
    use i_slint_renderer_skia::static_mask;
    ui.set_masks(ModelRc::new(VecModel::from(vec![
        static_mask(
            include_bytes!(concat!(env!("OUT_DIR"), "/power.a8")),
            332,
            332,
        ),
        static_mask(
            include_bytes!(concat!(env!("OUT_DIR"), "/power-edge.a8")),
            332,
            332,
        ),
        static_mask(
            include_bytes!(concat!(env!("OUT_DIR"), "/action.a8")),
            332,
            154,
        ),
        static_mask(
            include_bytes!(concat!(env!("OUT_DIR"), "/action-edge.a8")),
            332,
            154,
        ),
        static_mask(
            include_bytes!(concat!(env!("OUT_DIR"), "/tile.a8")),
            600,
            360,
        ),
        static_mask(
            include_bytes!(concat!(env!("OUT_DIR"), "/shine.a8")),
            600,
            360,
        ),
        static_mask(
            include_bytes!(concat!(env!("OUT_DIR"), "/shadow.a8")),
            210,
            150,
        ),
        static_mask(
            include_bytes!(concat!(env!("OUT_DIR"), "/dock-shadow.a8")),
            430,
            80,
        ),
    ])));
    glass::install(
        &ui,
        state.borrow().android.clone(),
        resume,
        Rc::downgrade(&state),
    );
    ui.on_frame({
        let weak = ui.as_weak();
        move || {
            if let Some(ui) = weak.upgrade() {
                ui.window().request_redraw();
            }
        }
    });
    ui.set_columns(COLUMNS as i32);
    *ui_for_resume.borrow_mut() = ui.as_weak();

    ui.on_setting({
        let weak = ui.as_weak();
        let state = state.clone();
        move |i, dir| {
            if let Some(ui) = weak.upgrade() {
                state.borrow_mut().setting(&ui, i, dir);
            }
        }
    });
    ui.on_grid_neighbor({
        let weak=ui.as_weak();
        move |index,dx,dy| {
            let Some(ui)=weak.upgrade() else{return -1;};
            let count=ui.get_dashboard_cards().row_count().min(4);
            let slots=ui.get_dashboard_grid_cells().iter().take(count).collect::<Vec<_>>();
            if index<0{return -1;}
            crate::widget_geometry::grid_neighbor(&slots,index as usize,dx,dy).map_or(-1,|i|i as i32)
        }
    });
    ui.on_widget_action({
        let weak = ui.as_weak();
        let state = state.clone();
        move |id| {
            if let Some(ui) = weak.upgrade() {
                state.borrow_mut().open_dashboard_card(&ui, id.as_str());
            }
        }
    });
    ui.on_switch_page({
        let weak = ui.as_weak();
        let state = state.clone();
        move || {
            let Some(ui) = weak.upgrade() else { return };
            let mut s = state.borrow_mut();
            if ui.get_active() && !ui.get_preview_session() && !ui.get_desktop_editing()
                && s.preview_command("desktop:nextPage", 0) {
                s.android.preferences(&ui);
                s.android.refresh_dashboard(&ui);
                s.sync_focus_inner(&ui, true);
            }
        }
    });
    ui.on_poll_media({
        let weak = ui.as_weak();
        let state = state.clone();
        move || {
            if let Some(ui)=weak.upgrade() {
                state.borrow().android.refresh_media(&ui);
            }
        }
    });
    ui.on_scroll_media({
        let weak = ui.as_weak();
        let state = state.clone();
        move |provider, step| {
            let Some(ui) = weak.upgrade() else { return false };
            if !ui.get_active() || ui.get_desktop_layout()!=4 || ui.get_preview_session() {return false;}
            let s=state.borrow();
            let moved=s.android.call(|env,a| {
                env.call_method(a,"scrollMedia","(II)Z",&[JValue::Int(provider),JValue::Int(step)])?.z()
            }).unwrap_or(false);
            if moved {s.android.refresh_media(&ui);}
            moved
        }
    });
    ui.on_media_action({
        let weak=ui.as_weak();let state=state.clone();
        move |action| {
            let Some(ui)=weak.upgrade() else{return;};
            if ui.get_desktop_layout()!=4||!ui.get_active()||ui.get_preview_session(){return;}
            if action=="media:settings"{
                state.borrow_mut().open_dashboard_card(&ui,"media");return;
            }
            if let Some(source) = action.as_str().strip_prefix("media:collection:").and_then(|i| i.parse().ok()) {
                state.borrow_mut().open_media_collection(&ui, source);
                return;
            }
            if !action.starts_with("widget:mediaOpen:")&&!action.starts_with("widget:mediaCard:"){return;}
            let state=state.borrow();
            let ok=state.android.call(|env,a|{
                let a_action=env.new_string(action.as_str())?;
                env.call_method(a,"settingsApply","(Ljava/lang/String;I)Z",&[JValue::Object(&a_action),JValue::Int(0)])?.z()
            }).unwrap_or(false);
            if !ok{ui.set_message("Карточка недоступна · обновите рекомендации".into());state.android.refresh_dashboard(&ui);}
        }
    });
    ui.on_move_focus({
        let state = state.clone();
        let ui = ui.as_weak();
        move |dx, dy| {
            if let Some(ui) = ui.upgrade() {
                let mut state = state.borrow_mut();
                ui.set_message("".into());
                if ui.get_panel() >= 0 {
                    let before = ui.get_panel();
                    let after = crate::grid::panel_move(before, dx, dy);
                    if before != after {
                        ui.set_panel(after);
                        state.android.navigation_sound(dx, dy);
                    }
                    return;
                }
                if state.library && state.origin.is_none() {
                    let slots=&state.library_slots;
                    let visual=match state.focus {Focus::App(i)=>slots.iter().position(|&v|v==i),_=>None};
                    if dy<0 && visual.is_none_or(|p|p<COLUMNS) {
                        ui.set_library_header(if ui.get_library_query().is_empty(){ui.get_library_filter().clamp(0,5)}else{6});
                        state.android.navigation_sound(dx,dy); return;
                    }
                    if let Some(p)=visual {
                        if let Focus::App(next)=Focus::App(p).move_by(dx,dy,COLUMNS,slots.len(),false) {
                            let actual=slots[next];
                            if state.focus!=Focus::App(actual) {
                                state.focus=Focus::App(actual);
                                state.sync_focus(&ui);
                                state.android.navigation_sound(dx,dy);
                            }
                        }
                    }
                    return;
                }
                if !state.library && dy > 0 && state.origin.is_none()
                    && (matches!(state.focus, Focus::App(_)) || state.favorite_count == 0)
                {
                    state.open_library(&ui);
                    if state.library { state.android.navigation_sound(dx, dy); }
                    return;
                }
                if !state.library && dy < 0
                    && (!ui.get_enable_clock() || !ui.get_center_clock()) && ui.get_dashboard_cards().row_count()==0
                    && ui.get_offer_listings()
                    && matches!(state.focus, Focus::App(_))
                    && state.origin.is_none()
                {
                    ui.set_offer_listings(false);
                    let _ = state.android.call(|env, activity| {
                        env.call_method(activity, "enableShelf", "()V", &[])?.v()
                    });
                    return;
                }
                let start = state.focus;
                let count = if state.library { state.apps.len() } else { state.favorite_count };
                let next = start.move_by(dx, dy, COLUMNS, count, !state.library && state.origin.is_none());
                if start == next {
                    return;
                }
                state.focus = match (start, next) {
                    (Focus::Profile, Focus::App(_)) => {
                        Focus::App(state.selected.min(count - 1))
                    }
                    (Focus::App(from), Focus::App(to)) if state.origin.is_some() => {
                        if (from < state.favorite_count) != (to < state.favorite_count) { return; }
                        state.relocate(&ui, from, to);
                        next
                    }
                    _ => next,
                };
                state.sync_focus(&ui);
                state.android.navigation_sound(dx, dy);
            }
        }
    });
    ui.on_navigation_feedback({
        let state = state.clone();
        move |dx, dy| {
            // Slint-owned selections (widgets and quick/settings lists) invoke
            // this only when their visible focus changes, or on an accepted OK.
            if let Ok(s) = state.try_borrow() { s.android.navigation_sound(dx, dy); }
        }
    });
    ui.on_open_library({
        let weak = ui.as_weak();
        let state = state.clone();
        move || { if let Some(ui) = weak.upgrade() { state.borrow_mut().open_library(&ui); } }
    });
    ui.on_close_library({
        let weak = ui.as_weak();
        let state = state.clone();
        move || { if let Some(ui) = weak.upgrade() { state.borrow_mut().close_library(&ui); } }
    });
    ui.on_library_type({
        let weak=ui.as_weak();
        move |key| {
            if let Some(ui)=weak.upgrade() {
                let mut draft=ui.get_library_draft().to_string();
                match key {
                    0..=35 => {
                        let keys=if ui.get_library_cyrillic() {
                            "АБВГДЕЁЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯ.-_"
                        } else {"ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"};
                        if draft.chars().count()<48 {
                            if let Some(c)=keys.chars().nth(key as usize){draft.push(c);}
                        }
                    }
                    37 => {if draft.chars().count()<48{draft.push(' ');}}
                    38 => {draft.pop();}
                    39 => draft.clear(),
                    _=>()
                }
                ui.set_library_draft(draft.into());
            }
        }
    });
    ui.on_library_apply({
        let weak=ui.as_weak();
        let state=state.clone();
        move || {
            if let Some(ui)=weak.upgrade() {
                let mut s=state.borrow_mut();
                if !s.library || s.origin.is_some(){return;}
                s.focus=Focus::None;
                s.sync_focus(&ui);
            }
        }
    });
    ui.on_toggle_favorite({
        let weak = ui.as_weak();
        let state = state.clone();
        move || { if let Some(ui) = weak.upgrade() { state.borrow_mut().toggle_favorite(&ui); } }
    });
    ui.on_hide_app({
        let weak = ui.as_weak();
        let state = state.clone();
        move || {
            if let Some(ui) = weak.upgrade() {
                ui.set_message("".into());
                state.borrow_mut().hide(&ui);
            }
        }
    });
    ui.on_restore_app({
        let weak = ui.as_weak();
        let state = state.clone();
        move |i| {
            if let Some(ui) = weak.upgrade() {
                ui.set_message("".into());
                state.borrow_mut().restore(&ui, i as usize);
            }
        }
    });
    ui.on_edit({
        let weak = ui.as_weak();
        let state = state.clone();
        move |begin| {
            if let Some(ui) = weak.upgrade() {
                let mut s = state.borrow_mut();
                if begin {
                    if let Focus::App(i) = s.focus {
                        // Manual ordering belongs to All: the filtered view
                        // never reorders apps invisible to the user.
                        if s.library {
                            ui.set_library_filter(0); ui.set_library_query("".into());
                            s.sync_focus(&ui);
                        }
                        s.origin = Some(i);
                        ui.set_moving(true);
                    }
                } else {
                    s.cancel(&ui);
                    s.sync_focus(&ui);
                }
            }
        }
    });
    ui.on_images_ready({
        let weak = ui.as_weak();
        let state = state.clone();
        move || {
            if let Some(ui) = weak.upgrade() {
                state.borrow_mut().images_ready(&ui);
            }
        }
    });
    ui.on_fetch({
        let state = state.clone();
        let weak = ui.as_weak();
        move || {
            if let Some(ui) = weak.upgrade() {
                let mut s = state.borrow_mut();
                if s.visible && !s.loader.busy && ui.get_pending() {
                    let epoch = s.shelf_epoch;
                    s.loader.submit(&ui, epoch, Job::Cards);
                }
            }
        }
    });
    ui.on_dismiss({
        let weak = ui.as_weak();
        move || {
            if let Some(ui) = weak.upgrade() {
                ui.set_message("".into());
            }
        }
    });
    ui.on_quick_apply({
        let weak = ui.as_weak();
        let state = state.clone();
        move |dir| {
            if let Some(ui) = weak.upgrade() {
                let s = state.borrow();
                if let Some(row) = ui.get_quick_rows().row_data(ui.get_quick_index() as usize) {
                    ui.set_message("".into());
                    if !row.action.is_empty() {
                        let ok = s
                            .android
                            .call(|env, a| {
                                let action = env.new_string(row.action.as_str())?;
                                env.call_method(
                                    a,
                                    "settingsApply",
                                    "(Ljava/lang/String;I)Z",
                                    &[JValue::Object(&action), JValue::Int(dir)],
                                )?
                                .z()
                            })
                            .unwrap_or(false);
                        if !ok {
                            ui.set_message("Действие недоступно на этом устройстве".into());
                        }
                        s.refresh_quick(&ui);
                    }
                }
            }
        }
    });
    ui.on_control({
        let weak = ui.as_weak();
        let state = state.clone();
        move |i| {
            if let Some(ui) = weak.upgrade() {
                let mut s = state.borrow_mut();
                ui.set_message("".into());
                if i == 12 {
                    ui.set_panel(12);
                    ui.set_hidden_index(0);
                } else if i == 0 {
                    ui.set_panel(-1);
                    s.close_library(&ui);
                } else if i == 1 {
                    s.open_settings(&ui);
                } else if i == 11 {
                    let ok = s.android.call(|env, a| {
                        let action = env.new_string("tvSettings")?;
                        env.call_method(a, "settingsApply", "(Ljava/lang/String;I)Z", &[JValue::Object(&action), JValue::Int(0)])?.z()
                    }).unwrap_or(false);
                    if ok { ui.set_quick(-1); ui.set_panel(-1); }
                    else { ui.set_message("Настройки телевизора недоступны на этом устройстве".into()); }
                } else if i == 5 {
                    let ok = s.android.call(|env, a| {
                        let action = env.new_string("vpn:open")?;
                        env.call_method(a, "settingsApply", "(Ljava/lang/String;I)Z", &[JValue::Object(&action), JValue::Int(0)])?.z()
                    }).unwrap_or(false);
                    if ok { ui.set_quick(-1); ui.set_panel(-1); }
                    else { ui.set_message("VPN недоступен на этом устройстве".into()); }
                } else if [4,8,10].contains(&i) {
                    ui.set_panel(i);
                    if ui.get_optics_ready() && i == 4 {
                        let _ = s
                            .android
                            .call(|env, a| env.call_method(a, "enterWifi", "()V", &[])?.v());
                    }
                    ui.set_quick(i);
                    ui.set_quick_index(0);
                    s.refresh_quick(&ui);
                }
            }
        }
    });
    ui.on_launch_started({
        let state = state.clone();
        let weak = ui.as_weak();
        move || {
            let Some(ui) = weak.upgrade() else { return };
            let mut state = state.borrow_mut();
            if !ui.get_launching() || !ui.get_submitted() {return;}
            if let Some((package,target,category))=state.pending_launch.take() {
                match state.android.launch(&package,&target,&category) {
                    Ok(true) => return,
                    Ok(false) => (),
                    Err(error) => eprintln!("Could not launch {package}: {error}"),
                }
            }
            ui.set_launching(false);
            state.refresh(&ui);
            ui.set_message("Не удалось запустить приложение".into());
        }
    });
    ui.on_activate({
        let state = state.clone();
        let ui = ui.as_weak();
        move || {
            if let Some(ui) = ui.upgrade() {
                if ui.get_panel() >= 0 {
                    state.borrow().android.navigation_sound(0, 0);
                    ui.invoke_control(ui.get_panel());
                } else {
                    state.borrow_mut().activate(&ui);
                }
            }
        }
    });
    ui.on_open_app({
        let state = state.clone();
        let ui = ui.as_weak();
        move |index| {
            if let Some(ui) = ui.upgrade() {
                let mut state = state.borrow_mut();
                let count = if state.library { state.apps.len() } else { state.favorite_count };
                if ui.get_launching() || state.origin.is_some() || index < 0 || index as usize >= count {
                    return;
                }
                if state.library && !state.library_slots.contains(&(index as usize)){return;}
                if state.library {ui.set_library_header(-1);}
                state.focus = Focus::App(index as usize);
                state.sync_focus(&ui);
                state.activate(&ui);
            }
        }
    });
    ui.on_tick({
        let weak = ui.as_weak();
        let state = state.clone();
        move || {
            if let Some(ui) = weak.upgrade() {
                let mut s = state.borrow_mut();
                // Recover a transient startup omission without requiring a second
                // user visit. At most two existing 5s ticks per foreground visit,
                // ordinary Home only; no interrupt to menus, editing or playback.
                if s.catalogue_retries > 0 && s.visible && !s.library
                    && ui.get_active() && ui.get_setup_page() < 0
                    && ui.get_settings_title().is_empty() && ui.get_panel() < 0
                    && ui.get_quick() < 0 && ui.get_card() < 0
                    && ui.get_widget_index() < 0 && ui.get_action_index() < 0
                    && ui.get_hidden_index() < 0 && !ui.get_playing()
                    && !ui.get_expanded() && !ui.get_preview_session()
                    && !ui.get_launching() && s.origin.is_none()
                {
                    if let Ok(saved)=s.android.caption("favoritePackages") {
                        if saved != "-" && saved.lines().take(COLUMNS).count()>s.favorite_count {
                            s.catalogue_retries-=1;
                            let _=s.phone_catalogue_refresh(&ui);
                        } else { s.catalogue_retries=0; }
                    }
                }
                let wall = s
                    .android
                    .call(|env, a| env.call_method(a, "wallpaperChanged", "()I", &[])?.i())
                    .unwrap_or(0);
                if wall == 2 {
                    s.android.preferences(&ui);
                    s.show_page(&ui, ui.get_setting_index());
                    if !ui.get_preview_session() {s.sync_focus_inner(&ui, true);}
                } else if wall == 1 {
                    ui.set_check_wall(true);
                    ui.window().request_redraw();
                }
                if ui.get_quick() >= 0 {
                    s.refresh_quick(&ui);
                } else if ui.get_panel() >= 0 || (!ui.get_preview_session()
                    && (ui.get_vpn_placement()!=0 || s.apps.iter()
                        .take(if s.library||ui.get_desktop_layout()==3{s.apps.len()}else{s.favorite_count})
                        .any(|app|app.package==VPN_TILE))) {
                    s.loader.refresh_panel(&ui);
                }
                if !ui.get_playing()
                    && !ui.get_pending()
                    && ui.get_card() < 0
                    && ui.get_panel() < 0
                    && ui.get_settings_title().is_empty()
                    && s.models
                        .iter()
                        .any(|m| m.0 == s.shelf && m.3.elapsed().as_secs() >= 60)
                {
                    s.sync_focus_inner(&ui, true);
                }
                s.android.refresh_dashboard(&ui);
                s.refresh_dashboard_page(&ui);
                drop(s);
                if let Ok(time) = state.borrow().android.caption("clockText") {
                    if ui.get_clock() != time.as_str() {
                        ui.set_clock(time.into());
                        ui.set_today(
                            state
                                .borrow()
                                .android
                                .caption("dateText")
                                .unwrap_or_default()
                                .into(),
                        );
                    }
                }
            }
        }
    });
    ui.on_open_profile({
        let state = state.clone();
        let ui = ui.as_weak();
        move || {
            if let Some(ui) = ui.upgrade() {
                let mut state = state.borrow_mut();
                if state.origin.is_some() {
                    return;
                }
                state.focus = Focus::Profile;
                state.sync_focus(&ui);
                state.activate(&ui);
            }
        }
    });

    // The local phone never injects Android input. Existing launcher callbacks are
    // reused only on the ordinary, foreground Home/library surface.
    fn poll_phone(weak:slint::Weak<Launcher>, state:std::rc::Rc<std::cell::RefCell<State>>) {
            let Some(ui) = weak.upgrade() else { return };
            let (command, real_app, pinnable, idle) = {
                let s = state.borrow();
                let home = s.visible && ui.get_active() && ui.get_setup_page() < 0
                    && ui.get_settings_title().is_empty() && ui.get_panel() < 0
                    && ui.get_card() < 0 && !ui.get_playing() && !ui.get_launching()
                    && ui.get_widget_index() < 0 && !ui.get_expanded()
                    && !ui.get_preview_active()
                    && ui.get_action_index() < 0 && ui.get_hidden_index() < 0
                    && s.origin.is_none();
                let real_app = matches!(s.focus, Focus::App(i)
                    if s.apps.get(i).is_some_and(|app| real_application(&app.package)));
                let pinnable = matches!(s.focus, Focus::App(i)
                    if s.apps.get(i).is_some_and(|app| app.package != settings::PACKAGE));
                let command = s.android.call(|env, a| {
                    env.call_method(a, "pollPhoneCommand", "(Z)I", &[JValue::Bool(u8::from(home))])?.i()
                }).unwrap_or(0);
                (if home && command>0 { command } else { 0 }, real_app, pinnable, command<0)
            };
            // The first remote gesture reveals clock-only Home, never an
            // unseen app or VPN action. Explicit catalogue save remains valid.
            let wake = ui.get_saver_visible() && (1..=7).contains(&command);
            if command>0 && command!=10 { ui.set_idle_steps(0); }
            if wake || (ui.get_full_clock_visible() && (1..=7).contains(&command)) {
                ui.set_clock_screen_dismissed(true);
            } else { match command {
                1..=7 if ui.invoke_phone_page_command(command) => (),
                1 => ui.invoke_move_focus(-1, 0),
                2 => ui.invoke_move_focus(1, 0),
                // Do not open a privileged permission prompt from a phone command.
                3 if ui.get_library_open() || !ui.get_offer_listings() => ui.invoke_move_focus(0, -1),
                4 => ui.invoke_move_focus(0, 1),
                5 if real_app => ui.invoke_activate(),
                6 => ui.invoke_close_library(),
                7 if pinnable => ui.invoke_toggle_favorite(),
                8 => state.borrow_mut().handle_phone_catalogue(&ui),
                10 => state.borrow_mut().refresh(&ui),
                9 => {
                    let s = state.borrow();
                    s.android.preferences(&ui);
                    s.android.refresh_dashboard(&ui);
                }
                _ => (),
            } }
        // A dormant phone companion wakes once per second instead of ten
        // times. A live or pairing session keeps the original 100ms cadence.
        slint::Timer::single_shot(std::time::Duration::from_millis(if idle {1000}else{100}), move || poll_phone(weak,state));
    }
    poll_phone(ui.as_weak(),state.clone());


    ui.on_edit_desktop({
        let state=state.clone();
        let weak=ui.as_weak();
        move |id| if let Some(ui)=weak.upgrade() {
            state.borrow_mut().open_desktop_editor(&ui,id.as_str());
        }
    });
    ui.on_desktop_app_focus({
        let state=state.clone();
        let weak=ui.as_weak();
        move || if let Some(ui)=weak.upgrade() {
            state.borrow_mut().sync_focus_inner(&ui,false);
        }
    });
    ui.on_desktop_app_action({
        let state = state.clone();
        let weak = ui.as_weak();
        move |index, action| {
            let Some(ui) = weak.upgrade() else { return };
            if action == 3 {
                ui.invoke_desktop_launch(index);
                return;
            }
            let mut s = state.borrow_mut();
            if !s.visible || ui.get_launching() || !ui.get_settings_title().is_empty()
                || index < 0 || index as usize >= s.apps.len() || s.origin.is_some()
            {
                return;
            }
            let index = index as usize;
            ui.set_desktop_apps_index(-1);
            if action == 1 {
                s.open_library(&ui);
                if s.library {
                    s.focus = Focus::App(index);
                    s.origin = Some(index);
                    ui.set_moving(true);
                    s.sync_focus(&ui);
                }
            } else {
                s.focus = Focus::App(index);
                if action == 0 { s.toggle_favorite(&ui); }
                if action == 2 { s.hide(&ui); }
                if matches!(s.focus, Focus::App(slot) if slot >= s.favorite_count) {
                    s.focus = if s.favorite_count == 0 { Focus::Profile }
                        else { Focus::App(s.favorite_count - 1) };
                    s.sync_focus(&ui);
                }
            }
        }
    });
    ui.on_desktop_launch({
        let state=state.clone();
        let weak=ui.as_weak();
        move |index| if let Some(ui)=weak.upgrade() {
            let mut s=state.borrow_mut();
            if !ui.get_settings_title().is_empty() || ui.get_launching() {return;}
            if let Some(app)=s.apps.get(index as usize) {
                if app.package==settings::PACKAGE {s.open_settings(&ui);}
                else if app.package==VPN_TILE {
                    let _=s.android.call(|env,a|{
                        let action=env.new_string("vpn:open")?;
                        env.call_method(a,"settingsApply","(Ljava/lang/String;I)Z",
                            &[JValue::Object(&action),JValue::Int(0)])?.z()
                    });
                } else {
                    s.pending_launch=Some((app.package.clone(),app.activity.clone(),app.category.clone()));
                    ui.set_launching(true);
                }
            }
        }
    });

    ui.on_spotify_playback({
        let state=state.clone();
        let weak=ui.as_weak();
        move |command| if let Some(ui)=weak.upgrade() {
            let state=state.borrow();
            let ok=state.android.call(|env,a|{
                let action=env.new_string(format!("widget:spotify:{command}"))?;
                env.call_method(a,"settingsApply","(Ljava/lang/String;I)Z",
                    &[JValue::Object(&action),JValue::Int(0)])?.z()
            }).unwrap_or(false);
            if ok {state.android.refresh_dashboard(&ui);}
        }
    });
    ui.run()?;
    Ok(())
}
