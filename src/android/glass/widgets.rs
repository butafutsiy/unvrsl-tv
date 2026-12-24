//! Bounded reusable crops of the actual wallpaper through the existing Dock
//! material. No framebuffer readback, CPU bitmap, intermediate blur or new
//! external artwork. Focused cards use Slint's original white mask.
use super::{Launcher, Scene, rgba_texture};
use glow::{Context, HasContext};
use slint::{BorrowedOpenGLTextureBuilder, Model, ModelRc, VecModel};

pub(super) const SIZE: [i32; 2] = [384, 180];

#[derive(Default)]
pub(super) struct WidgetGlass {
    textures: Vec<glow::Texture>,
    last: Option<(Scene, usize, bool)>,
    failed: bool,
}

impl WidgetGlass {
    pub(super) fn clear(&mut self, gl: &Context, ui: &Launcher) {
        // Detach every borrowed image before deleting the GL name.
        if !self.textures.is_empty() {
            ui.set_widget_glass(ModelRc::default());
            self.release(gl);
        }
        self.last = None;
    }
    pub(super) fn release(&mut self, gl: &Context) {
        for t in self.textures.drain(..) {
            unsafe { gl.delete_texture(t) };
        }
        self.last = None;
    }
    pub(super) fn render(
        &mut self, gl: &Context, ui: &Launcher, mut scene: Scene,
        mut draw: impl FnMut(glow::Texture, [f32;4]) -> Result<(),String>,
    ) {
        // Float entrance and selection animations are not cache keys; start
        // at rest and use ordinary mask until the first material is ready.
        let count = ui.get_dashboard_cards().row_count();
        let clock = ui.get_enable_clock() && ui.get_center_clock();
        if !ui.get_dashboard_glass_visible() || scene.entrance != 1. || scene.frame != 0 || count == 0 || count > 4 {
            self.clear(gl, ui);
            return;
        }
        if self.failed { return; }
        // Dock position and its focused glint do not change widget crops.
        scene.top=0.;scene.width=0.;scene.height=0.;
        let key=(scene,count,clock);
        if self.last==Some(key) { return; }
        let crops=crate::widget_geometry::widget_crops(scene.size[0],scene.size[1],count,clock);
        if crops.len()!=count { self.clear(gl,ui); return; }
        let allocate=self.textures.len()!=count;
        if allocate { self.clear(gl,ui); }
        let result=(|| {
            if allocate {
                // The unsized RGBA/UNSIGNED_BYTE format is valid on ES2 and ES3.
                // Do not infer a supported storage format from a host version string.
                for _ in 0..count {self.textures.push(rgba_texture(gl,SIZE[0],SIZE[1],None,glow::RGBA)?);}
            }
            for (&t,crop) in self.textures.iter().zip(crops) { draw(t,crop)?; }
            Ok::<(),String>(())
        })();
        if let Err(e)=result {
            eprintln!("Dashboard glass: {e}");
            self.clear(gl,ui);self.failed=true;
            return;
        }
        if allocate {
            let images=self.textures.iter().map(|t|unsafe {
                BorrowedOpenGLTextureBuilder::new_gl_2d_rgba_texture(t.0,[SIZE[0] as u32,SIZE[1] as u32].into()).build()
            }).collect::<Vec<_>>();
            ui.set_widget_glass(ModelRc::new(VecModel::from(images)));
        }
        self.last=Some(key);
    }
}

/// Extra preview control surface; independent of the four dashboard textures.
/// 960×82 is close to its native 11.79:1 layout aspect, < 0.32 MiB RGBA.
pub(super) const TRAY_SIZE: [i32; 2] = [960, 82];

#[derive(Default)]
pub(super) struct TrayGlass {
    texture: Option<glow::Texture>,
    last: Option<Scene>,
    failed: bool,
}

impl TrayGlass {
    pub(super) fn clear(&mut self, gl: &Context, ui: &Launcher) {
        if self.texture.is_some() {
            ui.set_preview_tray_glass(slint::Image::default());
            self.release(gl);
        }
        self.last = None;
    }
    pub(super) fn release(&mut self, gl: &Context) {
        if let Some(t) = self.texture.take() {
            unsafe { gl.delete_texture(t) };
        }
        self.last = None;
    }
    pub(super) fn render(
        &mut self, gl: &Context, ui: &Launcher, mut scene: Scene,
        mut draw: impl FnMut(glow::Texture, [f32;4]) -> Result<(),String>,
    ) {
        // Video during transition is not a cacheable surface; the native
        // fallback remains visible until an actual stationary backdrop exists.
        if !ui.get_preview_tray_glass_visible() || scene.entrance != 1. || scene.frame != 0 {
            self.clear(gl, ui);
            return;
        }
        if self.failed { return; }
        scene.top=0.;scene.width=0.;scene.height=0.;
        if self.last==Some(scene) { return; }
        let Some(crop)=crate::widget_geometry::preview_tray_crop(scene.size[0],scene.size[1]) else {
            self.clear(gl,ui); return;
        };
        let allocate=self.texture.is_none();
        let result=(|| {
            if allocate {self.texture=Some(rgba_texture(gl,TRAY_SIZE[0],TRAY_SIZE[1],None,glow::RGBA)?);}
            let target=self.texture.ok_or_else(||String::from("Missing preview tray texture"))?;
            draw(target,crop)?;
            Ok::<(),String>(())
        })();
        if let Err(e)=result {
            eprintln!("Preview tray glass: {e}");
            self.clear(gl,ui);self.failed=true;return;
        }
        if allocate {
            if let Some(target)=self.texture {
                ui.set_preview_tray_glass(unsafe {
                    BorrowedOpenGLTextureBuilder::new_gl_2d_rgba_texture(target.0,[TRAY_SIZE[0] as u32,TRAY_SIZE[1] as u32].into()).build()
                });
            }
        }
        self.last=Some(scene);
    }
}
