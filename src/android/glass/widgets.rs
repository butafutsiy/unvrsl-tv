//! Bounded reusable crops of the actual wallpaper through the existing Dock
//! material. No framebuffer readback, CPU bitmap, intermediate blur or new
//! external artwork. Focused cards use Slint's original white mask.
use super::{Launcher, Scene, rgba_texture};
use glow::{Context, HasContext};
use slint::{BorrowedOpenGLTextureBuilder, Model, ModelRc, VecModel};

pub(super) const SIZE: [i32; 2] = [384, 180];

// Reduce only sampled optical textures; the UI, lettering and focus remain
// at native screen resolution. No per-frame quality oscillation.
fn budget_size([w,h]:[i32;2],economy:bool)->[i32;2] {
    if economy {[(w*2/3).max(1),(h*2/3).max(1)]} else {[w,h]}
}

/// Do not compile a frost pipeline during startup or while Home is hidden.
/// A persisted frost preference also waits for its first stationary visible card.
pub(super) fn frost_requested(ui:&Launcher,scene:Scene)->bool {
    ui.get_active() && ui.get_enable_glass() && ui.get_dashboard_glass_visible()
        && ui.get_dashboard_glass_style()==1 && (1..=5).contains(&ui.get_dashboard_cards().row_count())
        && scene.entrance==1. && scene.frame==0
}


#[derive(Default)]
pub(super) struct WidgetGlass {
    textures: Vec<(glow::Texture,[i32;2])>,
    last: Option<(Scene,usize,bool,u16,i32,i32,i32,i32,[i32;5],bool,bool,bool)>,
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
        for (t,_) in self.textures.drain(..) {
            unsafe { gl.delete_texture(t) };
        }
        self.last = None;
    }
    pub(super) fn render(
        &mut self, gl: &Context, ui: &Launcher, mut scene: Scene,
        mut draw: impl FnMut(glow::Texture,[f32;4],[i32;2],f32) -> Result<(),String>,
    ) {
        // Float entrance and selection animations are not cache keys; start
        // at rest and use ordinary mask until the first material is ready.
        let count = ui.get_dashboard_cards().row_count();
        let clock = ui.get_enable_clock() && ui.get_center_clock();
        if !ui.get_active() || !ui.get_enable_glass() || count == 0 || count > 5 || scene.size.iter().any(|&v|v<=0) {
            self.clear(gl, ui); return;
        }
        // Hidden Home (CC/settings/library) does not paint these images. Keep
        // at most four bounded textures parked while the activity is foreground;
        // a new key redraws them before repaint, and pause/context loss releases.
        if !ui.get_dashboard_glass_visible() {return;}
        if scene.entrance != 1. || scene.frame != 0 {self.clear(gl,ui);return;}
        if self.failed { return; }
        // Dock position and its focused glint do not change widget crops.
        scene.top=0.;scene.width=0.;scene.height=0.;
        let model=ui.get_dashboard_card_sizes();
        let mask=(0..count).fold(0u16,|acc,i|{let mode=model.row_data(i).filter(|m|(0..=2).contains(m)).unwrap_or(0) as u16;acc|(mode<<(2*i))});
        let alignment=ui.get_dashboard_alignment().clamp(0,2);
        let style=ui.get_dashboard_glass_style().clamp(0,2);
        let preset=ui.get_dashboard_grid_preset();
        let position=ui.get_dashboard_clock_position();
        let mut slots=[0i32;5];
        if preset!=0 {
            for(i,v) in ui.get_dashboard_grid_cells().iter().take(5).enumerate(){slots[i]=v;}
        }
        let editing=ui.get_desktop_editing();
        let widget_desktop=ui.get_desktop_layout()==2;
        let economy=ui.get_glass_economy();
        let key=(scene,count,clock,mask,alignment,style,preset,position,slots,editing,widget_desktop,economy);
        if self.last==Some(key) { return; }
        let crops=if preset!=0 {
            crate::widget_geometry::widget_grid_crops_in_workspace(scene.size[0],scene.size[1],&slots[..count],position,ui.get_enable_clock(),editing,widget_desktop)
        }else {crate::widget_geometry::widget_crops_in_workspace(scene.size[0],scene.size[1],count,clock,mask as u8,alignment,editing)};
        if crops.len()!=count || crops.iter().any(|crop|crop.iter().any(|v|!v.is_finite())||crop[2]<=0.||crop[3]<=0.) { self.clear(gl,ui); return; }
        // Preserve the original texture size by default; wide cards receive
        // enough horizontal samples without exceeding 576×180 per card.
        let sizes=crops.iter().map(|crop|{
            if preset==0&&mask==0 {return budget_size(SIZE,economy);}
            let aspect=(crop[2]*scene.size[0] as f32)/(crop[3]*scene.size[1] as f32);
            let height=if preset==0{180}else{224};
            let width=((aspect*height as f32/32.).round() as i32*32).clamp(192,576);
            budget_size([width,height],economy)
        }).collect::<Vec<_>>();
        let allocate=self.textures.len()!=count||self.textures.iter().zip(&sizes).any(|((_,old),new)|old!=new);
        if allocate { self.clear(gl,ui); }
        let result=(|| {
            if allocate {
                // The unsized RGBA/UNSIGNED_BYTE format is valid on ES2 and ES3.
                // Do not infer a supported storage format from a host version string.
                for &size in &sizes {self.textures.push((rgba_texture(gl,size[0],size[1],None,glow::RGBA)?,size));}
            }
            for (&(t,size),crop) in self.textures.iter().zip(crops) { draw(t,crop,size,1.+style as f32)?; }
            Ok::<(),String>(())
        })();
        if let Err(e)=result {
            eprintln!("Dashboard glass: {e}");
            self.clear(gl,ui);self.failed=true;
            return;
        }
        if allocate {
            let images=self.textures.iter().map(|(t,size)|unsafe {
                BorrowedOpenGLTextureBuilder::new_gl_2d_rgba_texture(t.0,[size[0] as u32,size[1] as u32].into()).build()
            }).collect::<Vec<_>>();
            ui.set_widget_glass(ModelRc::new(VecModel::from(images)));
        }
        self.last=Some(key);
    }
}

/// Extra preview control surface; independent of the four dashboard textures.
/// 960×82 is close to its native 11.79:1 layout aspect, < 0.32 MiB RGBA.
const TRAY_SIZE: [i32; 2] = [960, 82];
const SIDE_SIZE: [i32; 2] = [480, 560];

#[derive(Default)]
pub(super) struct TrayGlass {
    texture: Option<glow::Texture>,
    last: Option<(Scene,bool,bool)>,
    side: bool,
    economy: bool,
    failed: bool,
}

impl TrayGlass {
    pub(super) fn clear(&mut self, gl: &Context, ui: &Launcher) {
        if self.texture.is_some() {
            ui.set_preview_tray_glass(slint::Image::default());
            ui.set_side_glass(slint::Image::default());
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
        mut draw: impl FnMut(glow::Texture, [f32;4], [i32;2],f32) -> Result<(),String>,
    ) {
        // Video during transition is not a cacheable surface; the native
        // fallback remains visible until an actual stationary backdrop exists.
        let side=ui.get_side_glass_visible();
        let preview=ui.get_preview_tray_glass_visible();
        if !ui.get_active() || !ui.get_enable_glass() || !(side || preview) {
            self.clear(gl,ui);return;
        }
        let economy=ui.get_glass_economy();
        if self.side!=side || self.economy!=economy {self.clear(gl,ui);self.side=side;self.economy=economy;}
        if scene.entrance != 1. || scene.frame != 0 {self.clear(gl,ui);return;}
        if self.failed { return; }
        scene.top=0.;scene.width=0.;scene.height=0.;
        if self.last==Some((scene,side,economy)) { return; }
        let size=budget_size(if side {SIDE_SIZE}else{TRAY_SIZE},economy);
        let [w,h]=scene.size;
        let crop=if side && w>0 && h>0 {
            let (w,h)=(w as f32,h as f32);
            let u=(w/16.).min(h/9.);
            Some([(w-u*5.90)/w,(u*0.30)/h,(u*5.55)/w,(u*5.87)/h])
        }else{crate::widget_geometry::preview_tray_crop(w,h)};
        let Some(crop)=crop else {
            self.clear(gl,ui); return;
        };
        let allocate=self.texture.is_none();
        let result=(|| {
            if allocate {self.texture=Some(rgba_texture(gl,size[0],size[1],None,glow::RGBA)?);}
            let target=self.texture.ok_or_else(||String::from("Missing preview tray texture"))?;
            draw(target,crop,size,if side {4.}else{0.})?;
            Ok::<(),String>(())
        })();
        if let Err(e)=result {
            eprintln!("Preview tray glass: {e}");
            self.clear(gl,ui);self.failed=true;return;
        }
        if allocate {
            if let Some(target)=self.texture {
                let image=unsafe {
                    BorrowedOpenGLTextureBuilder::new_gl_2d_rgba_texture(target.0,[size[0] as u32,size[1] as u32].into()).build()
                };
                if side {ui.set_side_glass(image);} else {ui.set_preview_tray_glass(image);}
            }
        }
        self.last=Some((scene,side,economy));
    }
}
