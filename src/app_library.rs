//! The TV library is a read-only projection of the authoritative catalogue.
pub(crate) const ALL: i32 = 0;
pub(crate) const FAVORITES: i32 = 1;
pub(crate) const MEDIA: i32 = 2;
pub(crate) const GAMES: i32 = 3;
pub(crate) const TOOLS: i32 = 4;
pub(crate) const OTHER: i32 = 5;

pub(crate) fn classify(package: &str, android_category: i32) -> i32 {
    let p = package.to_ascii_lowercase();
    // Common leanback apps omit ApplicationInfo.category. Keep fallback narrow
    // and based on package identity, never localized display titles.
    if p == "com.unvrsl.tv.universal.settings" || p.ends_with(".vpn_tile")
        || p.contains("vpn") || p.contains("filemanager") || p.contains("aida64")
        || p.contains("cxexplorer") || p.starts_with("com.android.settings") {
        return TOOLS;
    }
    if p.contains("youtube") || p.contains("rutube") || p.contains("netflix")
        || p.contains("spotify") || p.contains("lampa") || p.contains("kion")
        || p.contains("ivi") || p.contains("okko") || p.contains("kinopoisk")
        || p.contains("vkvideo") || p.contains("vkontakte") || p.contains("plex")
        || p.contains("kodi") || p.contains("vlc") || p.contains("twitch") {
        return MEDIA;
    }
    match android_category {
        0 => GAMES,
        1 | 2 | 3 => MEDIA,
        7 | 8 => TOOLS,
        _ => OTHER,
    }
}

pub(crate) fn slots<'a>(filter: i32, query: &str, favorite_count: usize,
                        apps: impl IntoIterator<Item=(&'a str,&'a str,i32)>) -> Vec<usize> {
    let q=query.trim().to_lowercase();
    let words:Vec<_>=q.split_whitespace().collect();
    apps.into_iter().enumerate().filter_map(|(i,(title,package,kind))|{
        let category=filter==ALL || (filter==FAVORITES && i<favorite_count) || filter==kind;
        if !category {return None;}
        if words.is_empty() {return Some(i);}
        let label=title.to_lowercase();
        let pkg=package.to_lowercase();
        words.iter().all(|word| label.contains(*word)||pkg.contains(*word)).then_some(i)
    }).collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test] fn category_and_unicode_search_keep_authoritative_slots(){
        let a=[("YouTube","com.youtube",MEDIA),("Калькулятор","com.calc",TOOLS),("Игра","com.game",GAMES),("VK Видео","com.vkvideo",MEDIA)];
        assert_eq!(slots(MEDIA,"",1,a),vec![0,3]);
        assert_eq!(slots(FAVORITES,"",1,a),vec![0]);
        assert_eq!(slots(ALL,"КАЛЬК",1,a),vec![1]);
        assert_eq!(slots(ALL,"VK видео",1,a),vec![3]);
        assert_eq!(slots(ALL,"missing",1,a),Vec::<usize>::new());
        assert_eq!(slots(TOOLS,"youtube",1,a),Vec::<usize>::new());
    }
    #[test] fn declared_category_or_known_tv_package(){
        assert_eq!(classify("com.google.android.youtube.tv",-1),MEDIA);
        assert_eq!(classify("com.unvrsl.tv.universal.vpn_tile",-1),TOOLS);
        assert_eq!(classify("com.example.game",0),GAMES);
        assert_eq!(classify("com.example.unknown",-1),OTHER);
    }
}
