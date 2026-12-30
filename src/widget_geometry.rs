/// Unfocused card crop in normalized screen coordinates. Keep this in sync
/// with Dashboard's shared TV design-unit geometry in ui/widgets.slint.
pub(crate) fn widget_crops(w:i32,h:i32,count:usize,clock:bool)->Vec<[f32;4]> {
    widget_crops_layout(w,h,count,clock,0,1)
}

/// Native normalized card geometry. Two bits per visible slot encode
/// 0=normal,1=wide,2=compact; invalid 3 is normal. Alignment 0/1/2=left/center/right.
pub(crate) fn widget_weight(mode:u8)->f32 {match mode {1=>1.5,2=>0.75,_=>1.}}
pub(crate) fn widget_crops_layout(w:i32,h:i32,count:usize,clock:bool,size_code:u8,alignment:i32)->Vec<[f32;4]> {
    widget_crops_in_workspace(w,h,count,clock,size_code,alignment,false)
}

pub(crate) fn widget_crops_in_workspace(w:i32,h:i32,count:usize,clock:bool,size_code:u8,alignment:i32,editing:bool)->Vec<[f32;4]> {
    if w<=0||h<=0||count==0||count>4{return Vec::new();}
    let (w,h)=(w as f32,h as f32);
    let u=(w/16.).min(h/9.);
    let gap=u*0.18;
    let weights=(0..count).map(|i|widget_weight((size_code>>(2*i))&3)).collect::<Vec<f32>>();
    let n=weights.iter().sum::<f32>();
    let workspace=if editing {u*10.15} else {w};
    let cw=(u*3.48).min((workspace-u*1.50-gap*(count-1) as f32)/n);
    let row=n*cw+gap*(count-1) as f32;
    let mut x=match alignment{0=>u*0.75,2=>workspace-u*0.75-row,_=>(workspace-row)*0.5};
    let y=u*(1.10+if clock{2.45}else{1.55});
    weights.into_iter().map(|weight|{
        let width=cw*weight;
        let crop=[x/w,y/h,width/w,u*1.62/h];
        x+=width+gap;crop
    }).collect()
}

// Two-row layout shares the same safe 16:9 design units and bottom bound
// as Dashboard (5.42u before the Dock). A compact clock reserves its own
// smaller band; hidden/top-right clock leaves the entire grid available.
pub(crate) fn grid_shape(code:i32)->Option<(i32,i32,i32,i32)> {
    if code<0||code>=40{return None;}
    let x=code&3;let y=(code>>2)&1;let shape=(code>>3)&7;
    let (w,h)=match shape {0=>(1,1),1=>(2,1),2=>(2,2),3=>(3,2),4=>(4,1),_=>return None};
    if x+w>4||y+h>2{return None;}
    Some((x,y,w,h))
}
pub(crate) fn grid_top(position:i32,clock:bool)->f32 {
    if !clock||position==2||position==1 {1.28}
    else if position==5||position==8 {2.42}
    else {3.55}
}
pub(crate) fn widget_grid_crops(w:i32,h:i32,slots:&[i32],position:i32,clock:bool)->Vec<[f32;4]> {
    widget_grid_crops_in_workspace(w,h,slots,position,clock,false,false)
}

pub(crate) fn widget_grid_crops_in_workspace(w:i32,h:i32,slots:&[i32],position:i32,clock:bool,editing:bool,widget_desktop:bool)->Vec<[f32;4]> {
    if w<=0||h<=0||slots.is_empty()||slots.len()>5{return Vec::new();}
    let(w,h)=(w as f32,h as f32);let u=(w/16.).min(h/9.);
    let gap=u*0.18;let top=u*grid_top(position,clock);let bottom=u*5.42;
    let workspace=if editing {u*10.15} else {w};
    let inset=if widget_desktop && !editing {1.42*u} else {0.75*u};
    let cw=(workspace-2.*inset-3.*gap)/4.;let ch=(bottom-top-gap)/2.;
    let mut used=0u16;let mut out=Vec::new();
    for &code in slots {
        let Some((x,y,sw,sh))=grid_shape(code) else{return Vec::new();};
        let mut bits=0u16;
        for r in y..y+sh {for c in x..x+sw {bits|=1u16<<(4*r+c);}}
        if used&bits!=0{return Vec::new();}
        used|=bits;
        out.push([(inset+x as f32*(cw+gap))/w,(top+y as f32*(ch+gap))/h,
            (sw as f32*cw+(sw-1) as f32*gap)/w,(sh as f32*ch+(sh-1) as f32*gap)/h]);
    }
    out
}
/// Navigate by the nearest actual card center in the requested direction.
/// Favor overlap on the perpendicular axis; never jump across the screen
/// to an unrelated row when no neighbor exists.
pub(crate) fn grid_neighbor(slots:&[i32],index:usize,dx:i32,dy:i32)->Option<usize>{
    let (x,y,w,h)=grid_shape(*slots.get(index)?)?;
    let (cx,cy)=(2*x+w,2*y+h);let mut best=None;
    for(i,&slot) in slots.iter().enumerate(){
        if i==index {continue;}
        let Some((a,b,c,d))=grid_shape(slot) else{continue};
        let (ax,ay)=(2*a+c,2*b+d);
        let(primary,cross,overlap,gap)=if dx!=0{
            ((ax-cx)*dx,(ay-cy).abs(),y<b+d&&b<y+h,
                if dx>0{a-(x+w)}else{x-(a+c)})
        } else {
            ((ay-cy)*dy,(ax-cx).abs(),x<a+c&&a<x+w,
                if dy>0{b-(y+h)}else{y-(b+d)})
        };
        if primary<=0 {continue;}
        // Distance between actual edges, rather than only centers, prevents
        // a large card from losing its nearest adjacent neighbor to a small
        // card farther away. Overlap remains the primary preference.
        let rank=(if overlap{0}else{100})+gap.max(0)*20+cross*3+primary;
        if best.is_none_or(|(old,_)|rank<old){best=Some((rank,i));}
    }
    best.map(|(_,i)|i)
}

/// Exact preview-tray glass crop, synchronized with launcher.slint.
pub(crate) fn preview_tray_crop(w:i32,h:i32)->Option<[f32;4]> {
    if w<=0||h<=0 {return None;}
    let (w,h)=(w as f32,h as f32);
    let u=(w/16.).min(h/9.);
    Some([u*0.42/w,u*0.19/h,u*11.90/w,u*0.84/h])
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn grid_multirow_crops_stay_aligned_and_do_not_overlap(){
        // large 2x2 left; two 2x1 on the right
        let slots=[16,10,14];
        for position in 0..=10 {
            for shown in [false,true]{
                let a=widget_grid_crops(1280,720,&slots,position,shown);
                let b=widget_grid_crops(1920,1080,&slots,position,shown);
                assert_eq!(a.len(),3);
                for (p,q) in a.iter().zip(b.iter()){
                    for(v,w)in p.iter().zip(q.iter()){assert!((v-w).abs()<0.00001);}
                    assert!(p[0]>=0.75/16.-0.00001);
                    assert!(p[0]+p[2]<=1.-0.75/16.+0.00001);
                    assert!(p[1]+p[3]<=5.42/9.+0.00001);
                }
                assert!(a[0][3]>a[1][3]*2.);
                assert!(a[0][0]+a[0][2]<a[1][0]);
                assert!(a[1][1]+a[1][3]<a[2][1]);
            }
        }
        assert!(widget_grid_crops(1280,720,&[16,0],8,true).is_empty());
        assert!(widget_grid_crops(1280,720,&[39],8,true).is_empty());
        assert_eq!(grid_neighbor(&slots,0,1,0),Some(1));
        assert_eq!(grid_neighbor(&slots,1,0,1),Some(2));
        assert_eq!(grid_neighbor(&slots,2,0,-1),Some(1));
        assert_eq!(grid_neighbor(&slots,1,-1,0),Some(0));
        assert_eq!(grid_neighbor(&slots,2,1,0),None);
        assert_eq!(grid_neighbor(&[0,17,7],0,1,0),Some(1));
        assert_eq!(grid_neighbor(&[0,17,7],1,-1,0),Some(0));
    }
    #[test]
    fn editor_grid_reserves_panel_and_dock_title_space() {
        let slots=[16,2,3,6,7];
        let normal=widget_grid_crops(1920,1080,&slots,8,true);
        let editing=widget_grid_crops_in_workspace(1920,1080,&slots,8,true,true,true);
        let centered=widget_grid_crops_in_workspace(1920,1080,&slots,8,true,false,true);
        assert!((centered[0][0]*16.0-1.42).abs()<0.00001);
        assert!((centered[4][0]+centered[4][2]-(1.0-1.42/16.0)).abs()<0.00001);
        assert_eq!(normal.len(),5);
        assert_eq!(editing.len(),5);
        for (main,preview) in normal.iter().zip(editing.iter()) {
            assert_eq!(main[1],preview[1]);
            assert_eq!(main[3],preview[3]);
            assert!(preview[0]+preview[2]<10.15/16.);
            assert!(main[1]+main[3]<=5.42/9.+0.00001);
        }
    }

    #[test]
    fn tray_geometry_matches_native_preview_at_both_resolutions() {
        let a=preview_tray_crop(1280,720).unwrap();
        let b=preview_tray_crop(1920,1080).unwrap();
        for (x,y) in a.iter().zip(b.iter()) {assert!((x-y).abs()<0.000001);}
        assert!((a[0]*16.-0.42).abs()<0.00001);
        assert!((a[1]*9.-0.19).abs()<0.00001);
        assert!((a[2]*16.-11.90).abs()<0.00001);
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
    fn balanced_medium_pair_is_centered_and_never_stretches(){
        for (w,h) in [(1280,720),(1920,1080)] {
            let pair=widget_crops_layout(w,h,2,true,0,1);
            assert!((pair[0][2] - 3.48/16.).abs()<0.00001);
            assert!((pair[1][2] - 3.48/16.).abs()<0.00001);
            assert!((pair[0][0]+pair[1][0]+pair[1][2]-1.).abs()<0.00001);
            let wide=widget_crops_layout(w,h,2,true,1,1);
            let compact=widget_crops_layout(w,h,2,true,2,1);
            assert!(wide[0][2]>pair[0][2] && compact[0][2]<pair[0][2]);
        }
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
