mod es2;
mod optics;
use super::{Android, Launcher};
use jni::objects::JValue;
use slint::Model;
use std::sync::Arc;
const EXTERNAL: u32 = 0x8D65;
const EXTERNAL_BINDING: u32 = 0x8D67;

fn stop_movie(android: &Android) {
    let _ = android.call(|env, a| env.call_method(a, "stopPreview", "()V", &[])?.v());
}

fn movie_frame(
    android: &Android,
    ui: &Launcher,
    texture: glow::Texture,
    matrix: &mut [f32; 16],
) -> bool {
    let status = android
        .call(|env, a| {
            let url = env.new_string(ui.get_preview_url().as_str())?;
            let data = env.new_float_array(16)?;
            let result = env
                .call_method(
                    a,
                    "previewFrame",
                    "(ILjava/lang/String;ZZ[F)I",
                    &[
                        JValue::Int(texture.0.get() as i32),
                        JValue::Object(&url),
                        JValue::Bool(ui.get_expanded() as u8),
                        JValue::Bool(ui.get_paused() as u8),
                        JValue::Object(&data),
                    ],
                )?
                .i()?;
            if result == 1 {
                env.get_float_array_region(&data, 0, matrix)?;
            }
            Ok(result)
        })
        .unwrap_or(-1);
    if status == 2 {
        let rows = ui.get_stories();
        let start = ui.get_trailer() as usize;
        if let Some(i) = (1..=rows.row_count())
            .map(|n| (start + n) % rows.row_count())
            .find(|i| rows.row_data(*i).is_some_and(|r| !r.video.is_empty()))
        {
            ui.set_trailer(i as i32);
        }
    } else if status < 0 {
        stop_movie(android);
        ui.set_trailer(-1);
        ui.set_expanded(false);
        ui.set_paused(false);
    }
    status == 1
}

use glow::{Context, HasContext};
use optics::Optics;
use slint::{BorrowedOpenGLTextureBuilder, ComponentHandle, GraphicsAPI, Image, RenderingState};

const WIDTH: i32 = 1536;
const HEIGHT: i32 = 194;
const STRIP_W: i32 = 384;
const STRIP_H: i32 = 64;

fn wallpaper_frame(
    android: &Android,
    ui: &Launcher,
    current: i32,
    w: i32,
    h: i32,
    art: glow::Texture,
    soft: i32,
) -> i32 {
    let status = android
        .call(|env, a| {
            env.call_method(
                a,
                "wallpaperFrame",
                "(IIIII)I",
                &[
                    JValue::Int(current),
                    JValue::Int(w),
                    JValue::Int(h),
                    JValue::Int(art.0.get() as i32),
                    JValue::Int(soft),
                ],
            )?
            .i()
        })
        .unwrap_or(0);
    ui.set_loading_wall(status < 0);
    status
}

// On GLES 2 Skia composites the wallpaper under Slint's controls. Keep the
// texture in the window context and release CPU pixels immediately after upload.
struct BasicWall {
    dock: Option<es2::Dock>,
    dock_failed: bool,
    panel: Option<es2::Panel>,
    panel_failed: bool,
    gl: Context,
    texture: Option<glow::Texture>,
    revision: i32,
    size: [u32; 2],
}

impl BasicWall {
    fn release_panel(&mut self, ui: &Launcher) {
        if let Some(panel) = self.panel.take() {
            ui.set_es2_panel_ready(false);
            ui.set_panel_glass(Image::default());
            panel.release(&self.gl);
        }
    }

    fn render_panel(&mut self, ui: &Launcher) {
        if !ui.get_active() {
            self.release_panel(ui);
            return;
        }
        if self.panel_failed || (ui.get_opened() == 0. && ui.get_quick() < 0) {
            return;
        }
        let result = self
            .panel
            .take()
            .map_or_else(|| es2::Panel::new(&self.gl), Ok)
            .and_then(|mut panel| {
                let result = panel.render(self, ui);
                self.panel = Some(panel);
                result
            });
        if let Err(error) = result {
            eprintln!("ES2 Control Centre: {error}");
            self.release_panel(ui);
            self.panel_failed = true;
        }
    }

    fn release_dock(&mut self, ui: &Launcher) {
        if let Some(dock) = self.dock.take() {
            ui.set_es2_dock(Image::default());
            dock.release(&self.gl);
        }
    }

    fn render_dock(&mut self, ui: &Launcher) {
        if !ui.get_enable_glass() || !ui.get_active() {
            self.release_dock(ui);
            return;
        }
        // A failed driver must not retry compilation every frame.
        if self.dock_failed {
            return;
        }
        let result = self
            .dock
            .take()
            .map_or_else(|| es2::Dock::new(&self.gl), Ok)
            .and_then(|mut dock| {
                let result = dock.render(self, ui);
                self.dock = Some(dock);
                result
            });
        if let Err(error) = result {
            eprintln!("ES2 Dock: {error}");
            self.release_dock(ui);
            self.dock_failed = true;
        }
    }

    fn clear(&mut self, ui: &Launcher) {
        if let Some(texture) = self.texture.take() {
            ui.set_basic_wall(Image::default());
            unsafe { self.gl.delete_texture(texture) };
        }
        self.revision = -1;
        ui.set_loading_wall(false);
    }

    fn render(&mut self, ui: &Launcher, android: &Android) {
        if !ui.get_active() || !ui.get_custom_wall() {
            self.clear(ui);
            return;
        }
        let size = ui.window().size();
        if size.width == 0 || size.height == 0 {
            return;
        }
        let width = size.width.min(size.height * 16 / 9).clamp(16, 1920) / 16 * 16;
        let target = [width, width * 9 / 16];
        if !ui.get_check_wall() && self.texture.is_some() && self.size == target {
            return;
        }
        ui.set_check_wall(false);
        self.size = target;
        if self.texture.is_none() {
            self.texture = unsafe { self.gl.create_texture().ok() };
        }
        let Some(tex) = self.texture else { return };
        let status = wallpaper_frame(
            android,
            ui,
            self.revision,
            target[0] as i32,
            target[1] as i32,
            tex,
            0,
        );
        if status > 0 && status != self.revision {
            self.revision = status;
            ui.set_basic_wall(unsafe {
                i_slint_renderer_skia::borrowed_rgb565(tex.0, target.into())
            });
            ui.window().request_redraw();
        }
    }
}

pub(super) fn install(ui: &Launcher, android: Arc<Android>) {
    let weak = ui.as_weak();
    let mut glass = None;
    let mut basic = None;
    let result = ui.window().set_rendering_notifier(move |state, api| {
        let Some(ui) = weak.upgrade() else { return };
        if matches!(state, RenderingState::AfterRendering) {
            if ui.get_await_frame() {
                ui.set_await_frame(false);
            }
            // Advance only after painting. Slint dispatches the launch outside
            // the renderer and catches up in bounded steps after a stall.
            if ui.get_launching() {
                if ui.get_menu_warmup() < 2 && !ui.get_settings_title().is_empty() {
                    ui.set_menu_warmup(ui.get_menu_warmup() + 1);
                    ui.window().request_redraw();
                }
                let progress = ui.get_launch_progress();
                if progress > ui.get_rendered_progress() {
                    ui.set_rendered_progress(progress);
                    if progress < 1.0 {
                        ui.window().request_redraw();
                    }
                }
            }
        }
        let GraphicsAPI::NativeOpenGL { get_proc_address } = api else {
            return;
        };
        // Slint makes this window's GL context current for these callbacks.
        match state {
            RenderingState::RenderingSetup => {
                let gl = unsafe { Context::from_loader_function_cstr(get_proc_address) };
                if gl.version().major < 3 {
                    basic = Some(BasicWall {
                        dock: None,
                        dock_failed: false,
                        panel: None,
                        panel_failed: false,
                        gl,
                        texture: None,
                        revision: -1,
                        size: [0; 2],
                    });
                    return;
                }
                match Glass::new(gl) {
                    Ok(surface) => {
                        // The texture belongs to this window and stays alive until teardown.
                        let image = unsafe {
                            BorrowedOpenGLTextureBuilder::new_gl_2d_rgba_texture(
                                surface.output.0,
                                [WIDTH as u32, HEIGHT as u32].into(),
                            )
                            .build()
                        };
                        if let Some(lenses) = &surface.optics {
                            lenses.install(&ui);
                        }
                        ui.set_glass(image);
                        ui.set_glass_ready(true);
                        glass = Some(surface);
                    }
                    Err(error) => eprintln!("Dock shader: {error}"),
                }
            }
            RenderingState::BeforeRendering => {
                if let Some(wall) = &mut basic {
                    wall.render(&ui, &android);
                    wall.render_dock(&ui);
                    wall.render_panel(&ui);
                }
                if let Some(surface) = &mut glass {
                    if let Err(error) = surface.render(&ui, &android) {
                        eprintln!("Dock rendering: {error}");
                        Optics::detach(&ui);
                        ui.set_glass_ready(false);
                        ui.set_glass(Image::default());
                        if let Some(surface) = glass.take() {
                            stop_movie(&android);
                            surface.release();
                        }
                    }
                }
            }
            RenderingState::RenderingTeardown => {
                if let Some(mut wall) = basic.take() {
                    wall.release_panel(&ui);
                    wall.release_dock(&ui);
                    wall.clear(&ui);
                }
                Optics::detach(&ui);
                ui.set_glass_ready(false);
                ui.set_glass(Image::default());
                if let Some(surface) = glass.take() {
                    stop_movie(&android);
                    surface.release();
                }
            }
            _ => {}
        }
    });
    ui.set_frame_notifications(result.is_ok());
    if let Err(error) = result {
        eprintln!("Dock renderer: {error:?}");
    }
}

#[derive(Clone, Copy, PartialEq)]
struct Scene {
    frame: u32,
    wall: i32,
    wall_dim: f32,
    size: [i32; 2],
    tint_art: [f32; 4],
    lower: [f32; 3],
    entrance: f32,
    softness: f32,
    dimming: f32,
    top: f32,
    width: f32,
    height: f32,
}

impl Scene {
    fn current(ui: &Launcher) -> Self {
        let size = ui.window().size();
        let tint = ui.get_tint();
        let lower = ui.get_lower_tint();
        Self {
            frame: 0,
            wall: 0,
            wall_dim: 0.,
            size: [size.width as i32, size.height as i32],
            lower: [lower.red(), lower.green(), lower.blue()].map(|v| v as f32 / 255.),
            tint_art: [
                tint.red() as f32 / 255.,
                tint.green() as f32 / 255.,
                tint.blue() as f32 / 255.,
                ui.get_art(),
            ],
            entrance: ui.get_entrance(),
            softness: ui.get_softness(),
            dimming: ui.get_dimming(),
            top: ui.get_dock_top(),
            width: ui.get_dock_width(),
            height: ui.get_dock_height(),
        }
    }
}

// Full-screen colour field without video, art or lens capture. Keep the
// general program as fallback on drivers that reject this specialization.
struct Gradient {
    shader: glow::Program,
    start: glow::UniformLocation,
    end: glow::UniformLocation,
}

impl Gradient {
    fn new(gl: &Context) -> Option<Self> {
        let shader = program(gl, include_str!("../../ui/gradient.frag")).ok()?;
        unsafe {
            match (
                gl.get_uniform_location(shader, "first"),
                gl.get_uniform_location(shader, "last"),
            ) {
                (Some(start), Some(end)) => Some(Self { shader, start, end }),
                _ => {
                    gl.delete_program(shader);
                    None
                }
            }
        }
    }
}

struct Glass {
    movie: Option<glow::Texture>,
    streaming: bool,
    serial: u32,
    optics: Option<Optics>,
    gl: Context,
    background: glow::Program,
    gradient: Option<Gradient>,
    program: glow::Program,
    panel: glow::UniformLocation,
    crop: glow::UniformLocation,
    scene: glow::UniformLocation,
    lower: glow::UniformLocation,
    entrance: glow::UniformLocation,
    layer: glow::UniformLocation,
    wall: i32,
    art: Option<[glow::Texture; 2]>,
    strip: glow::Texture,
    output: glow::Texture,
    framebuffer: glow::Framebuffer,
    last: Option<(Scene, f32)>,
}

fn program(gl: &Context, fragment: &str) -> Result<glow::Program, String> {
    link_program(gl, include_str!("../../ui/glass.vert"), fragment)
}

fn link_program(gl: &Context, vertex: &str, fragment: &str) -> Result<glow::Program, String> {
    unsafe {
        let program = gl.create_program()?;
        for (kind, source) in [
            (glow::VERTEX_SHADER, vertex),
            (glow::FRAGMENT_SHADER, fragment),
        ] {
            let shader = gl
                .create_shader(kind)
                .inspect_err(|_| gl.delete_program(program))?;
            gl.shader_source(shader, source);
            gl.compile_shader(shader);
            if !gl.get_shader_compile_status(shader) {
                let error = gl.get_shader_info_log(shader);
                gl.delete_shader(shader);
                gl.delete_program(program);
                return Err(error);
            }
            gl.attach_shader(program, shader);
            gl.delete_shader(shader);
        }
        if gl.version().major < 3 {
            gl.bind_attrib_location(program, 0, "position");
        }
        gl.link_program(program);
        if !gl.get_program_link_status(program) {
            let error = gl.get_program_info_log(program);
            gl.delete_program(program);
            return Err(error);
        }
        Ok(program)
    }
}

fn texture(
    gl: &Context,
    width: i32,
    height: i32,
    data: Option<&[u8]>,
) -> Result<glow::Texture, String> {
    rgba_texture(gl, width, height, data, glow::RGBA8)
}

fn rgba_texture(
    gl: &Context,
    width: i32,
    height: i32,
    data: Option<&[u8]>,
    format: u32,
) -> Result<glow::Texture, String> {
    unsafe {
        let texture = gl.create_texture()?;
        let previous = gl.get_parameter_texture(glow::TEXTURE_BINDING_2D);
        gl.bind_texture(glow::TEXTURE_2D, Some(texture));
        for (key, value) in [
            (glow::TEXTURE_MIN_FILTER, glow::LINEAR),
            (glow::TEXTURE_MAG_FILTER, glow::LINEAR),
            (glow::TEXTURE_WRAP_S, glow::CLAMP_TO_EDGE),
            (glow::TEXTURE_WRAP_T, glow::CLAMP_TO_EDGE),
        ] {
            gl.tex_parameter_i32(glow::TEXTURE_2D, key, value as i32);
        }
        gl.tex_image_2d(
            glow::TEXTURE_2D,
            0,
            format as i32,
            width,
            height,
            0,
            glow::RGBA,
            glow::UNSIGNED_BYTE,
            glow::PixelUnpackData::Slice(data),
        );
        gl.bind_texture(glow::TEXTURE_2D, previous);
        Ok(texture)
    }
}

fn upload(gl: &Context, image: Image) -> Result<glow::Texture, String> {
    if let Some(result) =
        i_slint_renderer_skia::with_raster_rgba(&image, |w, h, rgba| texture(gl, w, h, Some(rgba)))
    {
        return result;
    }
    let pixels = image
        .to_rgba8_premultiplied()
        .ok_or("Missing backdrop image")?;
    texture(
        gl,
        pixels.width() as i32,
        pixels.height() as i32,
        Some(pixels.as_bytes()),
    )
}

impl Glass {
    fn new(gl: Context) -> Result<Self, String> {
        unsafe {
            let src = include_str!("../../ui/backdrop.frag");
            let bg = if gl
                .supported_extensions()
                .contains("GL_OES_EGL_image_external_essl3")
            {
                program(
                    &gl,
                    &src.replacen("#version 300 es", "#version 300 es\n#define VIDEO", 1),
                )
                .or_else(|_| program(&gl, src))?
            } else {
                program(&gl, src)?
            };
            let material = program(&gl, include_str!("../../ui/glass.frag"))
                .inspect_err(|_| gl.delete_program(bg))?;
            let cleanup = || {
                gl.delete_program(bg);
                gl.delete_program(material);
            };
            let (Some(panel), Some(crop), Some(scene), Some(lower), Some(entrance), Some(layer)) = (
                gl.get_uniform_location(material, "panel"),
                gl.get_uniform_location(material, "crop"),
                gl.get_uniform_location(bg, "scene"),
                gl.get_uniform_location(bg, "lower"),
                gl.get_uniform_location(bg, "entrance"),
                gl.get_uniform_location(bg, "layer"),
            ) else {
                cleanup();
                return Err("Missing background or glass uniforms".into());
            };
            let strip = texture(&gl, STRIP_W, STRIP_H, None).inspect_err(|_| cleanup())?;
            let output = texture(&gl, WIDTH, HEIGHT, None).inspect_err(|_| {
                gl.delete_texture(strip);
                cleanup();
            })?;
            let framebuffer = gl.create_framebuffer().inspect_err(|_| {
                gl.delete_texture(output);
                gl.delete_texture(strip);
                cleanup();
            })?;
            let previous = gl.get_parameter_framebuffer(glow::DRAW_FRAMEBUFFER_BINDING);
            gl.bind_framebuffer(glow::DRAW_FRAMEBUFFER, Some(framebuffer));
            let complete = [strip, output].into_iter().all(|target| {
                gl.framebuffer_texture_2d(
                    glow::DRAW_FRAMEBUFFER,
                    glow::COLOR_ATTACHMENT0,
                    glow::TEXTURE_2D,
                    Some(target),
                    0,
                );
                gl.check_framebuffer_status(glow::DRAW_FRAMEBUFFER) == glow::FRAMEBUFFER_COMPLETE
            });
            gl.bind_framebuffer(glow::DRAW_FRAMEBUFFER, previous);
            let current = gl.get_parameter_program(glow::CURRENT_PROGRAM);
            gl.use_program(Some(bg));
            gl.uniform_1_i32(gl.get_uniform_location(bg, "softArtwork").as_ref(), 1);
            let movie = gl.get_uniform_location(bg, "movie").and_then(|loc| {
                gl.uniform_1_i32(Some(&loc), 3);
                gl.create_texture().ok()
            });
            gl.use_program(current);
            let surface = Self {
                movie,
                streaming: false,
                serial: 0,
                optics: Optics::new(&gl, bg)
                    .map_err(|e| eprintln!("Control glass: {e}"))
                    .ok(),
                program: material,
                background: bg,
                gradient: Gradient::new(&gl),
                gl,
                panel,
                crop,
                scene,
                lower,
                entrance,
                layer,
                wall: 0,
                art: None,
                strip,
                output,
                framebuffer,
                last: None,
            };
            if !complete {
                surface.release();
                return Err("Incomplete dock framebuffer".into());
            }
            Ok(surface)
        }
    }

    fn render(&mut self, ui: &Launcher, android: &Android) -> Result<(), String> {
        let mut scene = Scene::current(ui);
        let [w, h] = scene.size;
        if w <= 0 || h <= 0 {
            return Ok(());
        }
        let gl = &self.gl;
        let custom = ui.get_custom_wall() && ui.get_active();
        if (self.wall != 0) != custom || (!custom && scene.tint_art[3] == 0.) {
            if let Some(images) = self.art.take() {
                for image in images {
                    unsafe { gl.delete_texture(image) }
                }
            }
            self.wall = 0;
        }
        if custom {
            if self.art.is_none() {
                let art = texture(gl, 1, 1, None)?;
                let soft =
                    texture(gl, 1, 1, None).inspect_err(|_| unsafe { gl.delete_texture(art) })?;
                self.art = Some([art, soft]);
                self.wall = -1;
            }
            if ui.get_check_wall() || self.last.is_none_or(|(last, _)| last.size != scene.size) {
                ui.set_check_wall(false);
                let [art, soft] = self.art.unwrap();
                let status =
                    wallpaper_frame(android, ui, self.wall, w, h, art, soft.0.get() as i32);
                if status > 0 {
                    self.wall = status;
                }
            }
            scene.wall = self.wall;
            scene.tint_art[3] = if self.wall > 0 { 1. } else { 0. };
            scene.wall_dim = ui.get_wall_dim();
            scene.softness = (scene.dimming * 1.5).min(1.);
        } else {
            ui.set_loading_wall(false);
        }
        if !custom && scene.tint_art[3] > 0. && self.art.is_none() {
            let art = texture(gl, 1920, 1080, Some(super::WALLPAPER))?;
            let soft = upload(gl, ui.get_soft_artwork())
                .inspect_err(|_| unsafe { gl.delete_texture(art) })?;
            self.art = Some([art, soft]);
        }
        let focus = ui.get_glint();
        // BeforeRendering runs after Skia clears the Android window. Save both
        // framebuffer bindings, the three 2D textures and the external video sampler.
        unsafe {
            let mut viewport = [0; 4];
            gl.get_parameter_i32_slice(glow::VIEWPORT, &mut viewport);
            let draw = gl.get_parameter_framebuffer(glow::DRAW_FRAMEBUFFER_BINDING);
            let read = gl.get_parameter_framebuffer(glow::READ_FRAMEBUFFER_BINDING);
            let program = gl.get_parameter_program(glow::CURRENT_PROGRAM);
            let unit = gl.get_parameter_i32(glow::ACTIVE_TEXTURE);
            let mut matrix = [0f32; 16];
            let mut active = false;
            let mut old_external = None;
            let mut old_sampler = None;
            if let Some(tex) = self.movie {
                gl.active_texture(glow::TEXTURE3);
                old_external = gl.get_parameter_texture(EXTERNAL_BINDING);
                old_sampler = gl.get_parameter_sampler(glow::SAMPLER_BINDING);
                gl.bind_sampler(3, None);
                gl.bind_texture(EXTERNAL, Some(tex));
                if !ui.get_preview_url().is_empty() {
                    self.streaming = true;
                    active = movie_frame(android, ui, tex, &mut matrix);
                    gl.bind_texture(EXTERNAL, Some(tex));
                    if active {
                        self.serial = self.serial.wrapping_add(1);
                        scene.frame = self.serial;
                    }
                } else if self.streaming {
                    stop_movie(android);
                    self.streaming = false;
                }
            } else if ui.get_trailer() >= 0 {
                ui.set_trailer(-1);
            }
            if ui.get_playing() != active {
                ui.set_playing(active);
            }
            let images = self.art.unwrap_or([self.output; 2]);
            let bindings = [0, 1, 2].map(|i| {
                gl.active_texture(glow::TEXTURE0 + i);
                let old = (
                    gl.get_parameter_texture(glow::TEXTURE_BINDING_2D),
                    gl.get_parameter_sampler(glow::SAMPLER_BINDING),
                );
                gl.bind_sampler(i, None);
                gl.bind_texture(glow::TEXTURE_2D, Some(images[(i as usize).min(1)]));
                old
            });
            gl.active_texture(glow::TEXTURE0);
            let mask = gl.get_parameter_bool_array::<4>(glow::COLOR_WRITEMASK);
            let flags = [
                glow::BLEND,
                glow::SCISSOR_TEST,
                glow::DEPTH_TEST,
                glow::STENCIL_TEST,
                glow::CULL_FACE,
            ]
            .map(|flag| (flag, gl.is_enabled(flag)));
            for (flag, enabled) in flags {
                if enabled {
                    gl.disable(flag);
                }
            }
            gl.color_mask(true, true, true, true);
            gl.bind_framebuffer(glow::FRAMEBUFFER, None);
            gl.viewport(0, 0, w, h);
            gl.use_program(Some(self.background));
            if self.movie.is_some() {
                gl.uniform_1_i32(
                    gl.get_uniform_location(self.background, "playing").as_ref(),
                    active as i32,
                );
                if active {
                    gl.uniform_matrix_4_f32_slice(
                        gl.get_uniform_location(self.background, "transform")
                            .as_ref(),
                        false,
                        &matrix,
                    );
                }
            }
            gl.uniform_1_f32(
                gl.get_uniform_location(self.background, "wallDim").as_ref(),
                scene.wall_dim,
            );
            gl.uniform_1_f32(Some(&self.entrance), scene.entrance);
            gl.uniform_3_f32_slice(Some(&self.lower), &scene.lower);
            gl.uniform_4_f32_slice(Some(&self.scene), &scene.tint_art);
            gl.uniform_4_f32(Some(&self.layer), 1., -1., scene.softness, scene.dimming);
            // Finish offscreen work before starting the window render pass.
            // Switching targets mid-frame forces a tile store on mobile GPUs.
            if let Some(lenses) = &mut self.optics {
                lenses.draw(gl, ui, scene, self.framebuffer);
                gl.bind_framebuffer(glow::DRAW_FRAMEBUFFER, None);
                gl.viewport(0, 0, w, h);
                gl.use_program(Some(self.background));
                gl.bind_texture(glow::TEXTURE_2D, Some(images[0]));
            }
            if scene.width > 0.
                && scene.height > 0.
                && scene.top + scene.height > 0.
                && scene.top < 1.
                && self.last != Some((scene, focus))
            {
                let capture = self.last.map(|(last, _)| last) != Some(scene);
                self.draw_panel(scene, focus, capture);
                self.last = Some((scene, focus));
                gl.bind_framebuffer(glow::DRAW_FRAMEBUFFER, None);
                gl.viewport(0, 0, w, h);
                gl.use_program(Some(self.background));
                gl.bind_texture(glow::TEXTURE_2D, Some(images[0]));
                gl.uniform_4_f32(Some(&self.layer), 1., -1., scene.softness, scene.dimming);
            }
            if !active
                && scene.tint_art[3] == 0.
                && scene.entrance == 1.
                && let Some(g) = &self.gradient
            {
                gl.use_program(Some(g.shader));
                gl.uniform_4_f32(
                    Some(&g.start),
                    scene.tint_art[0],
                    scene.tint_art[1],
                    scene.tint_art[2],
                    scene.dimming,
                );
                gl.uniform_3_f32_slice(Some(&g.end), &scene.lower);
            }
            gl.invalidate_framebuffer(glow::DRAW_FRAMEBUFFER, &[glow::COLOR]);
            gl.draw_arrays(glow::TRIANGLES, 0, 3);

            gl.use_program(program);
            gl.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            gl.bind_framebuffer(glow::DRAW_FRAMEBUFFER, draw);
            gl.bind_framebuffer(glow::READ_FRAMEBUFFER, read);
            for (i, (texture, sampler)) in bindings.into_iter().enumerate() {
                gl.active_texture(glow::TEXTURE0 + i as u32);
                gl.bind_texture(glow::TEXTURE_2D, texture);
                gl.bind_sampler(i as u32, sampler);
            }
            if self.movie.is_some() {
                gl.active_texture(glow::TEXTURE3);
                gl.bind_texture(EXTERNAL, old_external);
                gl.bind_sampler(3, old_sampler);
            }
            gl.active_texture(unit as u32);
            gl.color_mask(mask[0], mask[1], mask[2], mask[3]);
            for (flag, enabled) in flags {
                if enabled {
                    gl.enable(flag);
                }
            }
        }
        Ok(())
    }

    fn draw_panel(&self, scene: Scene, focus: f32, capture: bool) {
        let gl = &self.gl;
        let [w, h] = scene.size;
        let margin = scene.height * 0.19;
        let top = ((scene.top - margin) * h as f32).floor().max(0.) as i32;
        let bottom = ((scene.top + scene.height + margin) * h as f32)
            .ceil()
            .min(h as f32) as i32;
        let span = (bottom - top) as f32;
        unsafe {
            // Sample the same scene directly, before touching the window. A
            // blit from the window would force a full tile store and reload.
            gl.bind_framebuffer(glow::DRAW_FRAMEBUFFER, Some(self.framebuffer));
            if capture {
                gl.framebuffer_texture_2d(
                    glow::DRAW_FRAMEBUFFER,
                    glow::COLOR_ATTACHMENT0,
                    glow::TEXTURE_2D,
                    Some(self.strip),
                    0,
                );
                gl.viewport(0, 0, STRIP_W, STRIP_H);
                gl.uniform_4_f32(
                    Some(&self.layer),
                    top as f32 / h as f32,
                    span / h as f32,
                    scene.softness,
                    scene.dimming,
                );
                gl.draw_arrays(glow::TRIANGLES, 0, 3);
            }
            gl.framebuffer_texture_2d(
                glow::DRAW_FRAMEBUFFER,
                glow::COLOR_ATTACHMENT0,
                glow::TEXTURE_2D,
                Some(self.output),
                0,
            );
            gl.bind_texture(glow::TEXTURE_2D, Some(self.strip));
            if capture {
                gl.tex_parameter_i32(glow::TEXTURE_2D, glow::TEXTURE_MAX_LEVEL, 3);
                gl.tex_parameter_i32(
                    glow::TEXTURE_2D,
                    glow::TEXTURE_MIN_FILTER,
                    glow::LINEAR_MIPMAP_LINEAR as i32,
                );
                gl.generate_mipmap(glow::TEXTURE_2D);
            }
            gl.viewport(0, 0, WIDTH, HEIGHT);
            gl.use_program(Some(self.program));
            gl.uniform_4_f32(
                Some(&self.crop),
                (1. - scene.width) * 0.5,
                (scene.top * h as f32 - top as f32) / span,
                scene.width,
                scene.height * h as f32 / span,
            );
            gl.uniform_4_f32(
                Some(&self.panel),
                scene.width * w as f32 / (scene.height * h as f32),
                focus,
                scene.dimming,
                scene.top,
            );
            gl.draw_arrays(glow::TRIANGLES, 0, 3);
        }
    }

    fn release(self) {
        unsafe {
            self.gl.delete_framebuffer(self.framebuffer);
            if let Some(lenses) = self.optics {
                lenses.release(&self.gl);
            }
            if let Some(t) = self.movie {
                self.gl.delete_texture(t);
            }
            self.gl.delete_texture(self.output);
            self.gl.delete_texture(self.strip);
            if let Some(images) = self.art {
                for texture in images {
                    self.gl.delete_texture(texture);
                }
            }
            if let Some(g) = self.gradient {
                self.gl.delete_program(g.shader);
            }
            self.gl.delete_program(self.background);
            self.gl.delete_program(self.program);
        }
    }
}
