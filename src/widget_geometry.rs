/// Unfocused card crop in normalized screen coordinates. Keep this in sync
/// with Dashboard's shared TV design-unit geometry in ui/widgets.slint.
pub(crate) fn widget_crops(w: i32, h: i32, count: usize, clock: bool) -> Vec<[f32; 4]> {
    if w <= 0 || h <= 0 || count == 0 || count > 4 {
        return Vec::new();
    }
    let (w,h) = (w as f32,h as f32);
    let u = (w / 16.).min(h / 9.);
    let n = count as f32;
    let gap = u * 0.18;
    let cw = (u*3.48).min((w-u*1.50-gap*(n-1.))/n);
    let row = n*cw+gap*(n-1.);
    let y = u * (1.10 + if clock {2.45} else {1.55});
    (0..count).map(|i| [(w-row)*0.5/w+i as f32*(cw+gap)/w,y/h,cw/w,u*1.62/h]).collect()
}

/// Exact preview-tray glass crop, synchronized with launcher.slint.
pub(crate) fn preview_tray_crop(w:i32,h:i32)->Option<[f32;4]> {
    if w<=0||h<=0 {return None;}
    let (w,h)=(w as f32,h as f32);
    let u=(w/16.).min(h/9.);
    Some([u*0.42/w,u*0.19/h,u*9.90/w,u*0.84/h])
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn tray_geometry_matches_native_preview_at_both_resolutions() {
        let a=preview_tray_crop(1280,720).unwrap();
        let b=preview_tray_crop(1920,1080).unwrap();
        for (x,y) in a.iter().zip(b.iter()) {assert!((x-y).abs()<0.000001);}
        assert!((a[0]*16.-0.42).abs()<0.00001);
        assert!((a[1]*9.-0.19).abs()<0.00001);
        assert!((a[2]*16.-9.90).abs()<0.00001);
        assert!((a[3]*9.-0.84).abs()<0.00001);
        assert!(preview_tray_crop(0,720).is_none());
    }
    #[test]
    fn uniform_resolution_and_centered_cards() {
        for n in 1..=4 {
            let a=widget_crops(1280,720,n,true);
            let b=widget_crops(1920,1080,n,true);
            for (p,q) in a.iter().zip(b.iter()) { for (v,w) in p.iter().zip(q.iter()) {assert!((v-w).abs()<0.00001);} }
            assert!((a[0][0]+a[n-1][0]+a[n-1][2]-1.).abs()<0.00001);
            assert!(a[0][1]+a[0][3]<0.65);
            assert!(a.windows(2).all(|p|p[0][0]+p[0][2]<p[1][0]));
            assert!(widget_crops(1280,720,n,false)[0][1]<a[0][1]);
        }
        assert!(widget_crops(0,720,1,true).is_empty());
        assert!(widget_crops(1280,720,0,true).is_empty());
        assert!(widget_crops(1280,720,5,true).is_empty());
    }
}
