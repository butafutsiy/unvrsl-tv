// Cubic Bézier with control points (r,0), (0,0), (0,0), (0,r).
// Both ends have nonzero tangent and zero curvature, matching straight edges.
#[cfg(test)]
fn inset(y: f64, radius: f64) -> f64 {
    let t = (y / radius).clamp(0.0, 1.0).cbrt();
    radius * (1.0 - t).powi(3)
}

#[cfg(test)]
pub fn mask(width: u32, height: u32, extent: f64) -> Vec<u8> {
    rasterize(width, height, height as f64 * extent, inset)
}

// For n > 2 the superellipse has zero curvature at both straight joins (G2).
const TILE_RADIUS: f64 = 0.24;
const TILE_POWER: f64 = 2.54;
// Parallel contour of the enlarged tile, including the 23 px glass reveal.
// The fitted power keeps the normal offset within 0.12 px at 1080p.
const DOCK_RADIUS: f64 = (184.0 * TILE_RADIUS + 23.0) / 230.0;
const DOCK_POWER: f64 = 2.32;
fn continuous(y: f64, radius: f64, n: f64) -> f64 {
    let v = (1.0 - y / radius).max(0.0);
    radius * (1.0 - (1.0 - v.powf(n)).powf(1.0 / n))
}

pub fn control(width: u32, height: u32) -> Vec<u8> {
    let power = if width == height { 2.45 } else { 2.10 };
    let extent = if width == height { 0.30 } else { 0.50 };
    rasterize(width, height, height as f64 * extent, |y, r| {
        continuous(y, r, power)
    })
}

pub fn tile(width: u32, height: u32) -> Vec<u8> {
    rasterize(width, height, height as f64 * TILE_RADIUS, |y, r| {
        continuous(y, r, TILE_POWER)
    })
}

pub fn dock(width: u32, height: u32) -> Vec<u8> {
    rasterize(width, height, height as f64 * DOCK_RADIUS, |y, r| {
        continuous(y, r, DOCK_POWER)
    })
}

fn rasterize(width: u32, height: u32, radius: f64, edge: impl Fn(f64, f64) -> f64) -> Vec<u8> {
    let mut alpha = vec![255; (width * height) as usize];
    // Integrate horizontal pixel coverage across eight sub-rows, mirroring each corner.
    for y in 0..radius.ceil() as u32 {
        let edges: [f64; 8] =
            std::array::from_fn(|i| edge(y as f64 + (i as f64 + 0.5) / 8.0, radius));
        for x in 0..edges[0].ceil() as u32 {
            let coverage: f64 = edges
                .iter()
                .map(|edge| (x as f64 + 1.0 - edge).clamp(0.0, 1.0))
                .sum();
            for row in [y, height - 1 - y] {
                for col in [x, width - 1 - x] {
                    alpha[(row * width + col) as usize] = (coverage * 255.0 / 8.0).round() as u8;
                }
            }
        }
    }
    alpha
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn both_ends_match_the_straight_edges() {
        // With y=t³, x=(1-t)³. The reflected end has the same derivatives.
        for t in [0.1_f64, 0.3, 0.5, 0.8] {
            let x = inset(t.powi(3), 1.0);
            assert!((inset(x, 1.0) - t.powi(3)).abs() < 1e-10);
        }
        let h = 0.0001;
        let slope = inset(1.0 - h, 1.0) / h;
        let curvature = (inset(1.0 - 2.0 * h, 1.0) - 2.0 * inset(1.0 - h, 1.0)) / (h * h);
        assert!(slope.abs() < 1e-8 && curvature.abs() < 0.0001);
    }

    #[test]
    fn focused_corner_follows_glass_at_constant_distance() {
        for i in 0..=100 {
            let x = i as f64 / 100.;
            let y = (1. - x.powf(TILE_POWER)).powf(1. / TILE_POWER);
            let nx = x.powf(TILE_POWER - 1.);
            let ny = y.powf(TILE_POWER - 1.);
            let offset = 23. / nx.hypot(ny);
            let px = 184. * TILE_RADIUS * x + offset * nx;
            let py = 184. * TILE_RADIUS * y + offset * ny;
            let r = (px.powf(DOCK_POWER) + py.powf(DOCK_POWER)).powf(1. / DOCK_POWER);
            assert!((r - 230. * DOCK_RADIUS).abs() < 0.12);
        }
    }

    #[test]
    fn reference_edges_at_full_hd() {
        for (pixels, width, samples) in [
            (
                dock(1830, 230),
                1830,
                [(4, 38), (10, 27), (20, 16), (40, 4)],
            ),
            (tile(250, 150), 250, [(1, 21), (4, 15), (8, 9), (15, 4)]),
        ] {
            for (row, expected) in samples {
                let x = pixels[row * width..][..width]
                    .iter()
                    .position(|a| *a >= 128)
                    .unwrap();
                assert!(x.abs_diff(expected) <= 2, "row {row}: {x} vs {expected}");
            }
        }
        assert_eq!(mask(332, 332, 0.48)[0], 0);
        assert_eq!(control(332, 332)[0], 0);
        assert_eq!(control(332, 154)[77 * 332], 255);
    }

    #[test]
    fn banner_mask_is_symmetric_and_antialiased() {
        let alpha = tile(320, 180);
        assert_eq!(alpha[0], 0);
        assert_eq!(alpha[160], 255);
        assert!(alpha.iter().eq(alpha.iter().rev()));
        assert!(alpha.iter().any(|&a| a > 0 && a < 255));
    }
}
