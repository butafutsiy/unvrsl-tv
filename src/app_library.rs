//! Search projects the visible catalogue without changing its persisted order.
pub(crate) fn slots<'a>(
    query: &str,
    apps: impl IntoIterator<Item = (&'a str, &'a str)>,
) -> Vec<usize> {
    let q = query.trim().to_lowercase();
    let words: Vec<_> = q.split_whitespace().collect();
    apps.into_iter().enumerate().filter_map(|(i, (title, package))| {
        if words.is_empty() {
            return Some(i);
        }
        let label = title.to_lowercase();
        let pkg = package.to_lowercase();
        words.iter().all(|word| label.contains(*word) || pkg.contains(*word)).then_some(i)
    }).collect()
}

#[cfg(test)]
mod tests {
    use super::slots;

    #[test]
    fn all_apps_and_unicode_search_keep_authoritative_slots() {
        let apps = [
            ("YouTube", "com.youtube"),
            ("Калькулятор", "com.calc"),
            ("Игра", "com.game"),
            ("VK Видео", "com.vkvideo"),
        ];
        assert_eq!(slots("", apps), vec![0, 1, 2, 3]);
        assert_eq!(slots("КАЛЬК", apps), vec![1]);
        assert_eq!(slots("VK видео", apps), vec![3]);
        assert_eq!(slots("com.game", apps), vec![2]);
        assert!(slots("missing", apps).is_empty());
    }
}
