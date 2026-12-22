use super::{Launcher, Scene, program, texture, upload};
use glow::{Context, HasContext};
use slint::{BorrowedOpenGLTextureBuilder, Image, Model};

const FIELD: [i32; 2] = [280, 320];
const SHEET: [i32; 2] = [672, 768];
const CLOCK: [i32; 2] = [256, 96];

pub(super) struct Optics {
    lens: glow::Program,
    area: glow::UniformLocation,
    shift: glow::UniformLocation,
    material: glow::UniformLocation,
    region: glow::UniformLocation,
    card: glow::UniformLocation,
    field: glow::Texture,
    sheet: glow::Texture,
    veil: Option<glow::Texture>,
    veil_ready: bool,
    clock: glow::Texture,
    poster: Option<Image>,
    last: Option<(Scene, f32, i32, f32, f32)>,
}

impl Optics {
    pub fn new(gl: &Context, bg: glow::Program) -> Result<Self, String> {
        let lens = program(gl, include_str!("../../../ui/lenses.frag"))?;
        let mut allocated = Vec::new();
        let mut target = |[w, h]: [i32; 2]| {
            let t = texture(gl, w, h, None)?;
            allocated.push(t);
            Ok::<_, String>(t)
        };
        let result = (|| unsafe {
            let uniform = |p, name| {
                gl.get_uniform_location(p, name)
                    .ok_or_else(|| format!("Missing {name}"))
            };
            let sampler = uniform(bg, "poster")?;
            let current = gl.get_parameter_program(glow::CURRENT_PROGRAM);
            gl.use_program(Some(bg));
            gl.uniform_1_i32(Some(&sampler), 2);
            gl.use_program(Some(lens));
            gl.uniform_1_i32(gl.get_uniform_location(lens, "veilMap").as_ref(), 2);
            gl.use_program(current);
            Ok(Self {
                lens,
                area: uniform(lens, "box")?,
                shift: uniform(lens, "shift")?,
                material: uniform(lens, "material")?,
                region: uniform(bg, "region")?,
                card: uniform(bg, "card")?,
                field: target(FIELD)?,
                sheet: target(SHEET)?,
                veil: None,
                veil_ready: false,
                clock: target(CLOCK)?,
                poster: None,
                last: None,
            })
        })();
        if result.is_err() {
            unsafe {
                for t in allocated {
                    gl.delete_texture(t);
                }
                gl.delete_program(lens);
            }
        }
        result
    }

    pub fn install(&self, ui: &Launcher) {
        let borrow = |t: glow::Texture, [w, h]: [i32; 2]| unsafe {
            BorrowedOpenGLTextureBuilder::new_gl_2d_rgba_texture(t.0, [w as u32, h as u32].into())
                .build()
        };
        ui.set_panel_glass(borrow(self.sheet, SHEET));
        ui.set_clock_glass(borrow(self.clock, CLOCK));
        ui.set_optics_ready(true);
    }

    pub fn detach(ui: &Launcher) {
        ui.set_optics_ready(false);
        ui.set_clock_glass(Image::default());
        ui.set_panel_glass(Image::default());
    }

    // Runs with the background program, wallpaper and soft wallpaper already bound.
    pub fn draw(
        &mut self,
        gl: &Context,
        ui: &Launcher,
        scene: Scene,
        framebuffer: glow::Framebuffer,
    ) {
        let progress = ui.get_opened();
        // Match the visibility of the clock in launcher.slint. Retain the
        // cached field while the grid scrolls, and revalidate it on return.
        if progress == 0. && (ui.get_expanded() || ui.get_focused_row() != 0) {
            return;
        }
        let quick = ui.get_quick() >= 0;
        let panel = if quick {
            ui.get_quick_index() - ui.get_quick_start()
        } else {
            ui.get_sheet_focus()
        };
        let width = ui.get_clock_width();
        let focus = ui.get_clock_focus();
        let key = (
            scene,
            progress,
            if quick {
                100 + 10 * ui.get_quick_count() + panel
            } else {
                panel
            },
            // The clock is hidden while the control sheet is visible.
            if progress > 0. { 0. } else { width },
            if progress > 0. { 0. } else { focus },
        );
        // Prepare the poster at rest, never upload it for every trailer frame.
        let stable = scene.frame == 0
            && scene.entrance == 1.
            && scene.dimming == 0.
            && (scene.wall > 0 || scene.tint_art[3] == 0.);
        let image =
            ((stable || progress > 0.) && ui.get_has_poster()).then(|| ui.get_overlay_poster());
        let changed = self.poster != image;
        if !changed && self.last == Some(key) {
            return;
        }
        unsafe {
            self.poster = image;
            // Capture in screen coordinates. Sliding the sheet changes the
            // lookup offset, not the backdrop or its mip chain.
            let capture = changed || self.last.is_none_or(|(prev, ..)| prev != scene);
            self.last = Some(key);
            gl.bind_framebuffer(glow::DRAW_FRAMEBUFFER, Some(framebuffer));
            let attach = |t| {
                gl.framebuffer_texture_2d(
                    glow::DRAW_FRAMEBUFFER,
                    glow::COLOR_ATTACHMENT0,
                    glow::TEXTURE_2D,
                    Some(t),
                    0,
                )
            };
            if capture {
                // Render just the right-hand crop. At rest the second 16:9 shelf
                // poster is the only one under the controls, at (8.28,1.65).
                self.veil_ready = false;
                attach(self.field);
                gl.active_texture(glow::TEXTURE2);
                let poster = self
                    .poster
                    .as_ref()
                    .and_then(|img| upload(gl, img.clone()).ok());
                if let Some(t) = poster {
                    gl.bind_texture(glow::TEXTURE_2D, Some(t));
                    gl.uniform_4_f32(Some(&self.card), 8.28, 1.65, 6.92, 3.8925);
                } else {
                    gl.uniform_4_f32(Some(&self.card), 0., 0., 0., 0.);
                }
                gl.active_texture(glow::TEXTURE0);
                gl.uniform_4_f32(Some(&self.region), 10.4, 0., 5.6, 6.4);
                gl.viewport(0, 0, FIELD[0], FIELD[1]);
                gl.draw_arrays(glow::TRIANGLES, 0, 3);
                if let Some(t) = poster {
                    gl.delete_texture(t);
                }
                gl.uniform_4_f32(Some(&self.region), 0., 0., 0., 0.);
            }
            attach(if progress > 0. {
                self.sheet
            } else {
                self.clock
            });
            gl.invalidate_framebuffer(glow::DRAW_FRAMEBUFFER, &[glow::COLOR_ATTACHMENT0]);
            gl.bind_texture(glow::TEXTURE_2D, Some(self.field));
            if capture {
                gl.tex_parameter_i32(glow::TEXTURE_2D, glow::TEXTURE_MAX_LEVEL, 5);
                gl.tex_parameter_i32(
                    glow::TEXTURE_2D,
                    glow::TEXTURE_MIN_FILTER,
                    glow::LINEAR_MIPMAP_LINEAR as i32,
                );
                gl.generate_mipmap(glow::TEXTURE_2D);
            }
            gl.use_program(Some(self.lens));
            let shift = if progress > 0. {
                0.8 * (1. - progress)
            } else {
                0.
            };
            gl.uniform_1_f32(Some(&self.shift), shift);
            let lenses = ui.get_lenses();
            let light = lenses
                .row_data(panel as usize)
                .map(|r| (r.x + r.w * 0.5, r.y + r.h * 0.5))
                .unwrap_or((3., 0.));
            let draw = |rect: &[f32; 4], mode, highlight| {
                gl.uniform_4_f32_slice(Some(&self.area), rect);
                gl.uniform_4_f32(Some(&self.material), mode, highlight, light.0, light.1);
                gl.draw_arrays(glow::TRIANGLES, 0, 3);
            };
            if progress > 0. {
                gl.viewport(0, 0, SHEET[0], SHEET[1]);
                // The blurred backdrop is fixed in display coordinates. Only
                // its opacity ramp moves. Cache at full sheet resolution.
                if self.veil.is_none() {
                    self.veil = texture(gl, SHEET[0], SHEET[1], None).ok();
                }
                if let Some(veil) = self.veil {
                    if !self.veil_ready {
                        gl.active_texture(glow::TEXTURE2);
                        gl.bind_texture(glow::TEXTURE_2D, Some(self.field));
                        gl.active_texture(glow::TEXTURE0);
                        attach(veil);
                        gl.uniform_1_f32(Some(&self.shift), 0.);
                        draw(&[0., 0., 5.6, 6.4], 0., 0.);
                        gl.uniform_1_f32(Some(&self.shift), shift);
                        attach(self.sheet);
                        self.veil_ready = true;
                    }
                    gl.active_texture(glow::TEXTURE2);
                    gl.bind_texture(glow::TEXTURE_2D, Some(veil));
                    gl.active_texture(glow::TEXTURE0);
                    draw(&[0., 0., 5.6, 6.4], -1., 0.);
                } else {
                    draw(&[0., 0., 5.6, 6.4], 0., 0.);
                }
                for (i, r) in lenses.iter().enumerate() {
                    if (quick && i >= ui.get_quick_count() as usize)
                        || (!quick && (i == 0 || i == 2 || (i == 12 && panel < 8)))
                    {
                        continue;
                    }
                    gl.viewport(
                        (r.x * 120.).round() as i32,
                        (r.y * 120.).round() as i32,
                        (r.w * 120.).round() as i32,
                        (r.h * 120.).round() as i32,
                    );
                    let mode = match i {
                        _ if quick => 1.,
                        1 => 4.,
                        3 => 2.,
                        _ => 1.,
                    };
                    draw(
                        &[r.x, r.y, r.w, r.h],
                        mode,
                        if panel == i as i32 { 1. } else { 0. },
                    );
                }
            } else {
                gl.viewport(0, 0, CLOCK[0], CLOCK[1]);
                draw(
                    &[5.18 - width, 0.445, width, ui.get_clock_height()],
                    3.,
                    focus,
                );
            }
        }
    }

    pub fn release(self, gl: &Context) {
        unsafe {
            for t in [self.sheet, self.clock, self.field]
                .into_iter()
                .chain(self.veil)
            {
                gl.delete_texture(t);
            }
            gl.delete_program(self.lens);
        }
    }
}
