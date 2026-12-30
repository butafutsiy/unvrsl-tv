mod panel;
pub(super) use panel::Panel;
// GLES 2 only. The window and the Control Centre continue to belong to Skia.
use super::*;
use std::ffi::c_void;

const VERTEX: &str = include_str!("../../../ui/dock-es2.vert");
const LENS: &str = include_str!("../../../ui/dock-es2.frag");
fn lens_source()->String {LENS.replace(r#"#include "home-glass.glsl""#,include_str!("../../../ui/home-glass.glsl"))}
const ART: &[u8] = include_bytes!(concat!(env!("OUT_DIR"), "/dock-yt.rgba"));

// GLES 2 has no core VAOs. Save Skia's pointer (possibly a client address,
// not just a VBO offset). glow's pointer setter only accepts i32 offsets.
#[link(name = "GLESv2")]
unsafe extern "C" {
    fn glGetVertexAttribiv(index: u32, key: u32, value: *mut i32);
    fn glGetVertexAttribPointerv(index: u32, key: u32, value: *mut *const c_void);
    fn glVertexAttribPointer(
        index: u32,
        size: i32,
        ty: u32,
        normalized: u8,
        stride: i32,
        pointer: *const c_void,
    );
}

struct FrostLens {
    shader:glow::Program,
    panel:glow::UniformLocation,
    tint:glow::UniformLocation,
    lower:glow::UniformLocation,
    crop:glow::UniformLocation,
    layer:glow::UniformLocation,
}
impl FrostLens {
    fn new(gl:&Context)->Result<Self,String>{
        let src=lens_source().replacen("#version 100","#version 100
#define FROST_WIDGET",1);
        let shader=link_program(gl,VERTEX,&src)?;
        let result=(||unsafe {
            let loc=|name|gl.get_uniform_location(shader,name).ok_or_else(||format!("Missing ES2 frost uniform {name}"));
            let lens=Self{shader,panel:loc("panel")?,tint:loc("tint")?,lower:loc("lower")?,
                crop:loc("crop")?,layer:loc("layer")?};
            let current=gl.get_parameter_program(glow::CURRENT_PROGRAM);
            gl.use_program(Some(shader));
            gl.uniform_1_i32(gl.get_uniform_location(shader,"wall").as_ref(),0);
            gl.uniform_1_i32(gl.get_uniform_location(shader,"artwork").as_ref(),1);
            gl.use_program(current);
            Ok(lens)
        })();
        if result.is_err(){unsafe{gl.delete_program(shader)};}
        result
    }
}

pub(super) struct Dock {
    lens: glow::Program,
    frost:Option<FrostLens>,
    frost_attempted:bool,
    triangle: glow::Buffer,
    target: glow::Framebuffer,
    output: glow::Texture,
    art: glow::Texture,
    panel: glow::UniformLocation,
    widget_mode: glow::UniformLocation,
    widgets: widgets::WidgetGlass,
    tray: widgets::TrayGlass,
    tint: glow::UniformLocation,
    lower: glow::UniformLocation,
    crop: glow::UniformLocation,
    layer: glow::UniformLocation,
    last: Option<(Scene, f32)>,
}

impl Dock {
    pub(super) fn new(gl: &Context) -> Result<Self, String> {
        unsafe {
            let lens = link_program(gl, VERTEX, &lens_source())?;
            let mut buffer = None;
            let mut framebuffer = None;
            let mut textures = Vec::new();
            let result = (|| {
                let loc = |program, name| {
                    gl.get_uniform_location(program, name)
                        .ok_or_else(|| format!("Missing Dock uniform {name}"))
                };
                let artwork = loc(lens, "artwork")?;
                let previous = gl.get_parameter_program(glow::CURRENT_PROGRAM);
                gl.use_program(Some(lens));
                gl.uniform_1_i32(Some(&artwork), 1);
                gl.use_program(previous);
                let triangle = make_triangle(gl)?;
                buffer = Some(triangle);
                let target = gl.create_framebuffer()?;
                framebuffer = Some(target);
                let mut allocate = |w, h, data| {
                    let tex = rgba_texture(gl, w, h, data, glow::RGBA)?;
                    textures.push(tex);
                    Ok::<_, String>(tex)
                };
                let output = allocate(WIDTH, HEIGHT, None)?;
                let art = allocate(512, 288, Some(ART))?;
                Ok(Self {
                    lens,
                    frost:None,
                    frost_attempted:false,
                    triangle,
                    target,
                    output,
                    art,
                    panel: loc(lens, "panel")?,
                    widget_mode: loc(lens,"widgetMode")?,
                    widgets: widgets::WidgetGlass::default(),
                    tray: widgets::TrayGlass::default(),
                    tint: loc(lens, "tint")?,
                    lower: loc(lens, "lower")?,
                    crop: loc(lens, "crop")?,
                    layer: loc(lens, "layer")?,
                    last: None,
                })
            })();
            if result.is_err() {
                for tex in textures {
                    gl.delete_texture(tex);
                }
                if let Some(b) = buffer {
                    gl.delete_buffer(b);
                }
                if let Some(f) = framebuffer {
                    gl.delete_framebuffer(f);
                }
                gl.delete_program(lens);
            }
            result
        }
    }

    pub(super) fn release(mut self, gl: &Context) {
        self.widgets.release(gl);
        self.tray.release(gl);
        unsafe {
            for tex in [self.output, self.art] {
                gl.delete_texture(tex);
            }
            gl.delete_framebuffer(self.target);
            gl.delete_buffer(self.triangle);
            if let Some(frost)=self.frost.take(){gl.delete_program(frost.shader);}
            gl.delete_program(self.lens);
        }
    }

    pub(super) fn render(&mut self, wall: &BasicWall, ui: &Launcher) -> Result<(), String> {
        let mut scene = Scene::current(ui);
        let [w, h] = scene.size;
        if w <= 0 || h <= 0 {return Ok(());}
        scene.wall = wall.revision;
        scene.wall_dim = ui.get_wall_dim();
        self.render_widgets(wall,ui,scene);
        if scene.height <= 0. || scene.width <= 0. {return Ok(());}

        let focus = ui.get_glint();
        if self.last == Some((scene, focus)) {
            return Ok(());
        }
        let gl = &wall.gl;
        render_pass::<2>(gl, self.triangle, self.target, || {
            self.draw(wall, scene, focus)
        })?;
        unsafe {
            if self.last.is_none() {
                ui.set_es2_dock(
                    BorrowedOpenGLTextureBuilder::new_gl_2d_rgba_texture(
                        self.output.0,
                        [WIDTH as u32, HEIGHT as u32].into(),
                    )
                    .build(),
                );
            }
        }
        self.last = Some((scene, focus));
        Ok(())
    }

    fn render_widgets(&mut self, wall:&BasicWall, ui:&Launcher, s:Scene) {
        let gl=&wall.gl;
        let aspect=s.size[0] as f32/s.size[1] as f32;
        if !self.frost_attempted && widgets::frost_requested(ui,s) {
            self.frost_attempted=true;
            match FrostLens::new(gl){
                Ok(frost)=>self.frost=Some(frost),
                Err(error)=>eprintln!("ES2 frost unavailable, retaining native clear glass: {error}"),
            }
        }
        let frost=self.frost.as_ref();
        let draw_crop=|tex,crop:[f32;4],size:[i32;2],mode:f32| {
            // render_pass restores Skia pointers, texture bindings and FBO on ES2.
            render_pass::<2>(gl,self.triangle,self.target,||unsafe {
                gl.framebuffer_texture_2d(glow::FRAMEBUFFER,glow::COLOR_ATTACHMENT0,glow::TEXTURE_2D,Some(tex),0);
                if gl.check_framebuffer_status(glow::FRAMEBUFFER)!=glow::FRAMEBUFFER_COMPLETE {return Err("Incomplete widget framebuffer".into());}
                gl.viewport(0,0,size[0],size[1]);
                let f=frost.filter(|_|mode==2.);
                let (shader,panel,tint,lower,crop_loc,layer)=if let Some(f)=f {
                    (f.shader,&f.panel,&f.tint,&f.lower,&f.crop,&f.layer)
                }else{(self.lens,&self.panel,&self.tint,&self.lower,&self.crop,&self.layer)};
                gl.use_program(Some(shader));
                gl.uniform_2_f32_slice(gl.get_uniform_location(shader,"material").as_ref(),&s.material);
                gl.active_texture(glow::TEXTURE1);gl.bind_texture(glow::TEXTURE_2D,Some(self.art));
                gl.active_texture(glow::TEXTURE0);gl.bind_texture(glow::TEXTURE_2D,if s.wall>0 {wall.texture} else {Some(self.art)});
                gl.uniform_4_f32_slice(Some(tint),&s.tint_art);
                gl.uniform_3_f32_slice(Some(lower),&s.lower);
                gl.uniform_4_f32_slice(Some(crop_loc),&crop);
                gl.uniform_4_f32(Some(layer),0.76+0.24*s.entrance,if s.wall>0 {1.-s.wall_dim}else{-1.},s.dimming,aspect);
                gl.uniform_4_f32(Some(panel),crop[2]*aspect/crop[3],0.50,0.,crop[1]);
                if f.is_none(){gl.uniform_1_f32(Some(&self.widget_mode),if mode==2.{1.}else{mode});}
                gl.draw_arrays(glow::TRIANGLES,0,3);
                if f.is_none(){gl.uniform_1_f32(Some(&self.widget_mode),0.);}
                let error=gl.get_error();
                if error!=glow::NO_ERROR {return Err(format!("ES2 widget draw GL {error:#x}"));}
                Ok(())
            })
        };
        self.widgets.render(gl,ui,s,|tex,crop,size,mode|draw_crop(tex,crop,size,mode));
        self.tray.render(gl,ui,s,|tex,crop,size,mode|draw_crop(tex,crop,size,mode));
    }

    fn draw(&self, wall: &BasicWall, s: Scene, focus: f32) -> Result<(), String> {
        let gl = &wall.gl;
        let aspect = s.size[0] as f32 / s.size[1] as f32;
        let x = s.height / aspect;
        unsafe {
            {
                // The shared FBO may have held a small widget crop.
                gl.framebuffer_texture_2d(
                    glow::FRAMEBUFFER,
                    glow::COLOR_ATTACHMENT0,
                    glow::TEXTURE_2D,
                    Some(self.output),
                    0,
                );
                if gl.check_framebuffer_status(glow::FRAMEBUFFER) != glow::FRAMEBUFFER_COMPLETE {
                    return Err(String::from("Incomplete Dock framebuffer"));
                }
            }
            gl.viewport(0, 0, WIDTH, HEIGHT);
            gl.use_program(Some(self.lens));
            gl.uniform_2_f32_slice(gl.get_uniform_location(self.lens,"material").as_ref(),&s.material);
            gl.active_texture(glow::TEXTURE1);
            gl.bind_texture(glow::TEXTURE_2D, Some(self.art));
            gl.active_texture(glow::TEXTURE0);
            gl.bind_texture(
                glow::TEXTURE_2D,
                if s.wall > 0 {
                    wall.texture
                } else {
                    Some(self.art)
                },
            );
            gl.uniform_4_f32_slice(Some(&self.tint), &s.tint_art);
            gl.uniform_3_f32_slice(Some(&self.lower), &s.lower);
            gl.uniform_4_f32(
                Some(&self.crop),
                (1. - s.width) * 0.5,
                s.top,
                s.width,
                s.height,
            );
            gl.uniform_4_f32(
                Some(&self.layer),
                0.76 + 0.24 * s.entrance,
                if s.wall > 0 { 1. - s.wall_dim } else { -1. },
                s.dimming,
                aspect,
            );
            gl.uniform_4_f32(Some(&self.panel), s.width / x, focus, s.dimming, s.top);
            gl.draw_arrays(glow::TRIANGLES, 0, 3);
        }
        Ok(())
    }
}

fn make_triangle(gl: &Context) -> Result<glow::Buffer, String> {
    unsafe {
        let triangle = gl.create_buffer()?;

        let old = gl.get_parameter_buffer(glow::ARRAY_BUFFER_BINDING);
        gl.bind_buffer(glow::ARRAY_BUFFER, Some(triangle));
        gl.buffer_data_u8_slice(glow::ARRAY_BUFFER, &[0, 0, 2, 0, 0, 2], glow::STATIC_DRAW);
        gl.bind_buffer(glow::ARRAY_BUFFER, old);
        Ok(triangle)
    }
}

// Restore Skia's context even if the driver rejects an offscreen target.
fn render_pass<const N: usize>(
    gl: &Context,
    triangle: glow::Buffer,
    target: glow::Framebuffer,
    draw: impl FnOnce() -> Result<(), String>,
) -> Result<(), String> {
    let index = 0; // Bound before linking the GLES 2 program.
    unsafe {
        let mut viewport = [0; 4];
        gl.get_parameter_i32_slice(glow::VIEWPORT, &mut viewport);
        let fbo = gl.get_parameter_framebuffer(glow::FRAMEBUFFER_BINDING);
        let program = gl.get_parameter_program(glow::CURRENT_PROGRAM);
        let unit = gl.get_parameter_i32(glow::ACTIVE_TEXTURE);
        let textures = std::array::from_fn::<_, N, _>(|i| {
            gl.active_texture(glow::TEXTURE0 + i as u32);
            gl.get_parameter_texture(glow::TEXTURE_BINDING_2D)
        });
        let mask = gl.get_parameter_bool_array::<4>(glow::COLOR_WRITEMASK);
        let flags = [
            glow::BLEND,
            glow::SCISSOR_TEST,
            glow::DEPTH_TEST,
            glow::STENCIL_TEST,
            glow::CULL_FACE,
        ]
        .map(|flag| (flag, gl.is_enabled(flag)));
        let buffer = gl.get_parameter_buffer(glow::ARRAY_BUFFER_BINDING);
        let [enabled, binding, size, ty, norm, stride] = [
            glow::VERTEX_ATTRIB_ARRAY_ENABLED,
            glow::VERTEX_ATTRIB_ARRAY_BUFFER_BINDING,
            glow::VERTEX_ATTRIB_ARRAY_SIZE,
            glow::VERTEX_ATTRIB_ARRAY_TYPE,
            glow::VERTEX_ATTRIB_ARRAY_NORMALIZED,
            glow::VERTEX_ATTRIB_ARRAY_STRIDE,
        ]
        .map(|key| {
            let mut v = 0;
            glGetVertexAttribiv(index, key, &mut v);
            v
        });
        let mut ptr = std::ptr::null();
        glGetVertexAttribPointerv(index, glow::VERTEX_ATTRIB_ARRAY_POINTER, &mut ptr);
        gl.bind_buffer(glow::ARRAY_BUFFER, Some(triangle));
        gl.vertex_attrib_pointer_f32(index, 2, glow::UNSIGNED_BYTE, false, 0, 0);
        gl.enable_vertex_attrib_array(index);
        for (flag, on) in flags {
            if on {
                gl.disable(flag);
            }
        }
        gl.color_mask(true, true, true, true);
        gl.bind_framebuffer(glow::FRAMEBUFFER, Some(target));
        let result = draw();

        gl.bind_framebuffer(glow::FRAMEBUFFER, fbo);
        gl.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        gl.use_program(program);
        gl.bind_buffer(
            glow::ARRAY_BUFFER,
            std::num::NonZeroU32::new(binding as u32).map(glow::NativeBuffer),
        );
        glVertexAttribPointer(index, size, ty as u32, norm as u8, stride, ptr);
        if enabled == 0 {
            gl.disable_vertex_attrib_array(index);
        }
        gl.bind_buffer(glow::ARRAY_BUFFER, buffer);
        gl.color_mask(mask[0], mask[1], mask[2], mask[3]);
        for (flag, on) in flags {
            if on {
                gl.enable(flag);
            }
        }
        for (i, t) in textures.into_iter().enumerate() {
            gl.active_texture(glow::TEXTURE0 + i as u32);
            gl.bind_texture(glow::TEXTURE_2D, t);
        }
        gl.active_texture(unit as u32);
        result
    }
}
