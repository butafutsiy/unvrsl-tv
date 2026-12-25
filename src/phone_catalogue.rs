//! Pure validation for the local phone catalogue. Native State owns all apps,
//! hidden slots, favorites and persistence. The phone sends a complete visible
//! permutation, never an Android action or a hidden-app operation.
use std::collections::{HashMap, HashSet};
use std::hash::{Hash, Hasher};

pub(crate) const MAX_APPS: usize = 256;
pub(crate) const MAX_BYTES: usize = 65536;

pub(crate) struct Edit<'a> {
    pub revision: &'a str,
    pub favorites: usize,
    pub packages: Vec<&'a str>,
}

fn valid_package(value: &str) -> bool {
    !value.is_empty() && value.len() <= 255 && value.split('.').all(|segment| {
        let mut bytes = segment.bytes();
        bytes.next().is_some_and(|b| b.is_ascii_alphabetic()) &&
            bytes.all(|b| b.is_ascii_alphanumeric() || b == b'_')
    })
}

pub(crate) fn parse_edit(raw: &str, max_favorites: usize) -> Option<Edit<'_>> {
    if raw.len() > MAX_BYTES { return None; }
    let mut lines=raw.split('\n');
    let revision=lines.next()?;
    let parts:Vec<_>=revision.split('-').collect();
    if parts.len()!=2 || parts.iter().any(|p| p.len()!=16 ||
        !p.bytes().all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b))) { return None; }
    let text=lines.next()?;
    if text.len()!=1 || !text.as_bytes()[0].is_ascii_digit() {return None;}
    let favorites=text.parse::<usize>().ok()?;
    let packages:Vec<_>=lines.collect();
    if favorites>max_favorites || favorites>packages.len() || packages.len()>MAX_APPS { return None; }
    let mut seen=HashSet::with_capacity(packages.len());
    if !packages.iter().all(|p|valid_package(p)&&seen.insert(*p)){return None;}
    Some(Edit{revision,favorites,packages})
}

// A complete permutation: no omitted/new/hidden/duplicate packages may reach
// the canonical serializer. Returns original indices in proposed order.
pub(crate) fn plan<'a>(current: impl IntoIterator<Item=&'a str>, proposed:&[&str]) -> Option<Vec<usize>> {
    let mut positions=HashMap::new();
    for (i,pkg) in current.into_iter().enumerate(){
        if positions.insert(pkg,i).is_some(){return None;}
    }
    if positions.len()!=proposed.len() || proposed.len()>MAX_APPS{return None;}
    let order:Option<Vec<_>>=proposed.iter().map(|p|positions.remove(*p)).collect();
    let result=order?;
    positions.is_empty().then_some(result)
}

// Apply only a validated permutation. Return its inverse for a failed durable
// write; never mutate UI until persistence has actually succeeded.
pub(crate) fn permute<T>(values:&mut [T], order:&[usize])->Vec<usize> {
    assert_eq!(values.len(),order.len());
    let mut locations:Vec<_>=(0..values.len()).collect();
    let mut inverse=vec![0;values.len()];
    for (target,&original) in order.iter().enumerate() {
        let source=locations.iter().position(|&i|i==original).expect("validated permutation");
        values.swap(target,source); locations.swap(target,source); inverse[original]=target;
    }
    inverse
}

pub(crate) fn revision<T:Hash>(epoch:u64, order:&str, favorites:usize, apps:impl IntoIterator<Item=T>)->String {
    let mut hash=std::collections::hash_map::DefaultHasher::new();
    order.hash(&mut hash); favorites.hash(&mut hash);
    for app in apps { app.hash(&mut hash); }
    format!("{:016x}-{:016x}",epoch,hash.finish())
}

fn json_string(value:&str)->String {
    let mut out=String::from("\"");
    for ch in value.chars() {
        match ch {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            c if c <= '\u{001f}' => out.push_str(&format!("\\u{:04x}",c as u32)),
            c => out.push(c),
        }
    }
    out.push('"');out
}

pub(crate) fn snapshot<'a>(revision:&str, favorite_count:usize, max:usize,
        apps:impl IntoIterator<Item=(&'a str,&'a str)>)->Option<String> {
    let apps:Vec<_>=apps.into_iter().collect();
    if apps.len()>MAX_APPS || favorite_count>apps.len() || favorite_count>max ||
       apps.iter().any(|(pkg,_)|!valid_package(pkg)) {return None;}
    let mut out=format!("{{\"revision\":{},\"favoriteCount\":{},\"maxFavorites\":{},\"apps\":[",
                        json_string(revision),favorite_count,max);
    for (i,(pkg,title)) in apps.iter().enumerate(){
        if i!=0{out.push(',');}
        let title=title.chars().take(100).collect::<String>();
        out.push_str(&format!("{{\"package\":{},\"title\":{}}}",json_string(pkg),json_string(&title)));
    }
    out.push_str("]}");Some(out)
}

#[cfg(test)]
mod tests {
    use super::*;
    const R:&str="1234567890abcdef-0123456789abcdef";
    #[test] fn strict_payload_and_membership(){
        let raw=format!("{R}\n2\ncom.b\ncom.a\ncom.c");
        let edit=parse_edit(&raw,6).unwrap();
        assert_eq!(edit.favorites,2);
        assert!(plan(["com.a","com.b","com.c"],&edit.packages).is_some());
        assert!(plan(["com.a","com.b","com.c"],&["com.b","com.a","com.hidden"]).is_none());
        assert!(plan(["com.a","com.b"],&["com.a","com.a"]).is_none());
        assert!(plan(["com.a","com.b"],&["com.a"]).is_none());
        for body in ["7\ncom.a","1\n!com.a","0\ncom.a\ncom.a","0\ncom..a","2\ncom.a","0\ncom.a\n","01\ncom.a"] {
            assert!(parse_edit(&format!("{R}\n{body}"),6).is_none());
        }
        assert!(parse_edit(&format!("{R}\n0"),6).is_some());
        assert!(parse_edit("stale\n0",6).is_none());
    }
    #[test] fn permutation_inverse_and_hidden_preservation(){
        let (mut visible,hidden)=crate::visibility::Hidden::split(
            vec!["com.a","com.secret","com.b","com.c"],"com.a\n!com.secret\ncom.b\ncom.c",|s|*s);
        let old=hidden.order(&visible,|s|*s);
        let order=plan(visible.iter().copied(),&["com.c","com.b","com.a"]).unwrap();
        let inverse=permute(&mut visible,&order);
        assert_eq!(hidden.order(&visible,|s|*s),"com.c\n!com.secret\ncom.b\ncom.a");
        permute(&mut visible,&inverse);
        assert_eq!(hidden.order(&visible,|s|*s),old);
    }
    #[test] fn optional_action_membership_and_stale_phone_edits(){
        const VPN:&str="com.unvrsl.tv.universal.vpn_tile";
        let raw=format!("{R}\n2\ncom.a\n{VPN}\ncom.b");
        let edit=parse_edit(&raw,6).unwrap();
        assert!(plan(["com.a","com.b",VPN],&edit.packages).is_some());
        // A phone cannot invent or unhide the synthetic tile when not opted in.
        assert!(plan(["com.a","com.b"],&edit.packages).is_none());
        let old=revision(1,"com.a\ncom.b",1,[("com.a",1),("com.b",1)]);
        let new=revision(2,&format!("com.a\n{VPN}\ncom.b"),2,[("com.a",1),(VPN,0),("com.b",1)]);
        assert_ne!(old,new);
        let snap=snapshot(&new,2,6,[("com.a","A"),(VPN,"VPN · переключатель"),("com.b","B")]).unwrap();
        assert!(snap.contains(VPN)&&snap.contains("VPN · переключатель"));
    }
    #[test] fn revision_changes_and_snapshot_escapes_title(){
        let a=revision(1,"com.a\n!com.h",1,[("com.a",1)]);
        assert_ne!(a,revision(2,"com.a\n!com.h",1,[("com.a",1)]));
        assert_ne!(a,revision(1,"!com.h\ncom.a",1,[("com.a",1)]));
        assert_ne!(a,revision(1,"com.a\n!com.h",0,[("com.a",1)]));
        let data=snapshot(&a,1,6,[("com.a","Имя \"<script>\">\n")]).unwrap();
        assert!(data.contains("\\\"<script>\\\""));
        assert!(data.contains("\\u000a"));
        assert!(!data.contains("com.h"));
    }
}
