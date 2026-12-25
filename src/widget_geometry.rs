/// Unfocused card crop in normalized screen coordinates. Keep this in sync
/// with Dashboard's shared TV design-unit geometry in ui/widgets.slint.
pub(crate) fn widget_crops(w:i32,h:i32,count:usize,clock:bool)->Vec<[f32;4]> {
    widget_crops_layout(w,h,count,clock,0,1)
}

/// Native normalized card geometry. Two bits per visible slot encode
/// 0=normal,1=wide,2=compact; invalid 3 is normal. Alignment 0/1/2=left/center/right.
pub(crate) fn widget_weight(mode:u8)->f32 {match mode {1=>1.5,2=>0.75,_=>1.}}
pub(crate) fn widget_crops_layout(w:i32,h:i32,count:usize,clock:bool,size_code:u8,alignment:i32)->Vec<[f32;4]> {
    if w<=0||h<=0||count==0||count>4{return Vec::new();}
    let (w,h)=(w as f32,h as f32);
    let u=(w/16.).min(h/9.);
    let gap=u*0.18;
    let weights=(0..count).map(|i|widget_weight((size_code>>(2*i))&3)).collect::<Vec<f32>>();
    let n=weights.iter().sum::<f32>();
    let cw=(u*3.48).min((w-u*1.50-gap*(count-1) as f32)/n);
    let row=n*cw+gap*(count-1) as f32;
    let mut x=match alignment{0=>u*0.75,2=>w-u*0.75-row,_=>(w-row)*0.5};
    let y=u*(1.10+if clock{2.45}else{1.55});
    weights.into_iter().map(|weight|{
        let width=cw*weight;
        let crop=[x/w,y/h,width/w,u*1.62/h];
        x+=width+gap;crop
    }).collect()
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
    fn bounded_weighted_layouts_no_overlap_at_both_resolutions() {
        for n in 1..=4 {
            for mut modes in 0..3_usize.pow(n as u32) {
                let mut mask=0u8;
                for i in 0..n {mask|=((modes%3) as u8)<<(2*i);modes/=3;}
                for alignment in 0..=2 {
                    for clock in [true,false] {
                        let a=widget_crops_layout(1280,720,n,clock,mask,alignment);
                        let b=widget_crops_layout(1920,1080,n,clock,mask,alignment);
                        for (p,q) in a.iter().zip(b.iter()) {
                            for (v,w) in p.iter().zip(q.iter()){assert!((v-w).abs()<0.00001);}
                            assert!(p[0]>=0.75/16.-0.00001);
                            assert!(p[0]+p[2]<=1.-0.75/16.+0.00001);
                            assert!(p[2]>=1.99/16.);
                        }
                        assert!(a.windows(2).all(|p|p[0][0]+p[0][2]<p[1][0]));
                        if alignment==0{assert!((a[0][0]-0.75/16.).abs()<0.00001);}
                        if alignment==2{assert!((a[n-1][0]+a[n-1][2]-(1.-0.75/16.)).abs()<0.00001);}
                        if mask==0 && alignment==1 {assert_eq!(a,widget_crops(1280,720,n,clock));}
                    }
                }
            }
        }
        let pair=widget_crops_layout(1280,720,2,false,1,1);
        assert!((pair[0][2]/pair[1][2]-1.5).abs()<0.0001);
        let compact=widget_crops_layout(1280,720,2,false,2,1);
        assert!((compact[0][2]/compact[1][2]-0.75).abs()<0.0001);
        assert_eq!(widget_crops_layout(1280,720,2,false,3,1),widget_crops(1280,720,2,false));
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
