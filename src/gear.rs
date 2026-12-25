// Bake the two concentric gears at build time. Negative distances are inside the metal.
use image::{Rgba, RgbaImage, imageops};

fn join(a: f32, b: f32, k: f32) -> f32 {
    a.min(b) - (k - (a - b).abs()).max(0.).powi(2) / (4. * k)
}

fn polar(r: f32, angle: f32, count: f32) -> (f32, f32) {
    let a = (angle * count).sin().atan2((angle * count).cos()) / count;
    (r * a.cos(), (r * a.sin()).abs())
}

fn surface(x: f32, y: f32, front: bool) -> f32 {
    let r = x.hypot(y);
    let angle = y.atan2(x);
    let (outer, inner, n) = if front {
        (270., 234., 36.)
    } else {
        (178., 143., 24.)
    };
    let (u, v) = polar(r, angle, n);
    let tooth = (u - u.clamp(outer - 3., outer + 35.)).hypot(v) - 11.5;
    let rim = join(r - outer, tooth, 15.).max(inner - r);
    if !front {
        return rim;
    }
    let (u, v) = polar(r, angle, 3.);
    let spoke = (u - u.clamp(0., 245.)).hypot(v) - 22.;
    join(join(rim, spoke, 40.), r - 42., 22.).max(21. - r)
}

pub fn render() -> RgbaImage {
    let mut icon = RgbaImage::new(720, 720);
    for front in [false, true] {
        let layer = RgbaImage::from_fn(720, 720, |x, y| {
            let (x, y) = (x as f32 - 359.5, y as f32 - 359.5);
            let d = surface(x, y, front);
            if d > 1. {
                return Rgba([0; 4]);
            }
            let light = (surface(x - 1., y - 2., front) - d) * 18. * (d / 5.).exp();
            let shine = 19. * (-((y + 125. + x * 0.32) / 60.).powi(2)).exp();
            let base = if front {
                217. - y * 0.115 + shine
            } else {
                113. - y * 0.18
            };
            let v = (base + light).clamp(0., 255.) as u8;
            Rgba([v, v, v, (255. * (0.5 - d).clamp(0., 1.)) as u8])
        });
        let mut shadow = layer.clone();
        for p in shadow.pixels_mut() {
            *p = Rgba([0, 0, 0, p[3] / 2]);
        }
        imageops::overlay(&mut icon, &imageops::blur(&shadow, 11.), 0, 14);
        imageops::overlay(&mut icon, &layer, 0, 0);
    }
    icon
}
