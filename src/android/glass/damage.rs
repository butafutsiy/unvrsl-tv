use super::{Launcher, Scene};
use slint::ComponentHandle;
use std::ffi::{CStr, c_char, c_void};
use std::time::{Duration, Instant};

type SetDamage = unsafe extern "C" fn(*mut c_void, *mut c_void, *const i32, i32) -> u32;

#[link(name = "EGL")]
unsafe extern "C" {
    // Only resolve eglSetDamageRegionKHR with this signature.
    #[link_name = "eglGetProcAddress"]
    fn get_damage_proc(name: *const c_char) -> Option<SetDamage>;
    fn eglGetCurrentDisplay() -> *mut c_void;
    fn eglGetCurrentSurface(which: i32) -> *mut c_void;
    fn eglQueryString(display: *mut c_void, name: i32) -> *const c_char;
    fn eglQuerySurface(
        display: *mut c_void,
        surface: *mut c_void,
        key: i32,
        value: *mut i32,
    ) -> u32;
}

const EGL_EXTENSIONS: i32 = 0x3055;
const EGL_DRAW: i32 = 0x3059;
const EGL_BUFFER_AGE_KHR: i32 = 0x313D;

type Base = (Scene, f32, i32, bool);

pub(super) struct PanelDamage {
    set_damage: SetDamage,
    background: std::rc::Rc<i_slint_renderer_skia::OpaqueBackground>,
    history: [Option<Base>; 4],
    resting_since: Option<Instant>,
}

impl PanelDamage {
    pub fn new(ui: &Launcher) -> Option<Self> {
        // glutin only checks EXT_buffer_age. Android Mali exposes the same
        // attribute via KHR_partial_update even without the EXT extension.
        unsafe {
            let extensions = eglQueryString(eglGetCurrentDisplay(), EGL_EXTENSIONS);
            if extensions.is_null()
                || !CStr::from_ptr(extensions)
                    .to_bytes()
                    .split(|c| *c == b' ')
                    .any(|e| e == b"EGL_KHR_partial_update")
            {
                return None;
            }
        }
        Some(Self {
            set_damage: unsafe { get_damage_proc(c"eglSetDamageRegionKHR".as_ptr())? },
            background: i_slint_renderer_skia::OpaqueBackground::register(ui.window()),
            history: [None; 4],
            resting_since: None,
        })
    }

    pub fn reset(&mut self) {
        self.history.fill(None);
        self.resting_since = None;
    }

    pub fn update(&mut self, ui: &Launcher, scene: Scene, focus: f32) -> Option<[i32; 4]> {
        // Only the clock and controls can change on this screen. Wait out
        // the grid movement before recording a reusable buffer.
        let base = if ui.get_panel_base_static()
            && scene.entrance == 1.
            && scene.frame == 0
            && scene.tint_art[3] == 1.
            && scene.dimming == 0.
            && scene.softness == 0.
        {
            let since = self.resting_since.get_or_insert_with(Instant::now);
            (since.elapsed() >= Duration::from_millis(280))
                .then(|| (scene, focus, ui.get_grid_revision(), ui.get_enable_glass()))
        } else {
            self.resting_since = None;
            None
        };
        let mut age = 0;
        let [w, h] = scene.size;
        let reuse = base.is_some()
            && ui.get_opened() > 0.
            && unsafe {
                eglQuerySurface(
                    eglGetCurrentDisplay(),
                    eglGetCurrentSurface(EGL_DRAW),
                    EGL_BUFFER_AGE_KHR,
                    &mut age,
                ) != 0
            }
            && age > 0
            && self.history.get(age as usize - 1) == Some(&base);
        self.history.rotate_right(1);
        self.history[0] = base;
        if !reuse {
            return None;
        }
        // Round outward and leave room for edge filtering and pixel alignment.
        let u = (w as f32 / 16.).min(h as f32 / 9.);
        let width = ((4.6 * u).ceil() as i32 + 2).min(w);
        let height = ((5.8 * u).ceil() as i32 + 2).min(h);
        // With KHR_partial_update alone only pixels OUTSIDE the damage
        // region are preserved. Declare it before the first window draw.
        let rect = [w - width, h - height, width, height];
        unsafe {
            if (self.set_damage)(
                eglGetCurrentDisplay(),
                eglGetCurrentSurface(EGL_DRAW),
                rect.as_ptr(),
                1,
            ) == 0
            {
                return None;
            }
        }
        self.background.clip([w - width, 0, w, height]);
        Some(rect)
    }
}
