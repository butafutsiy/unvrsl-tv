#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub(crate) enum Focus {
    App(usize),
    Profile,
    None,
}

impl Focus {
    pub(crate) fn after_refresh(
        self,
        retained_index: Option<usize>,
        count: usize,
        allow_profile: bool,
    ) -> Self {
        match self {
            Self::Profile if allow_profile => Self::Profile,
            _ if count > 0 => Self::App(retained_index.unwrap_or(0)),
            _ if allow_profile => Self::Profile,
            _ => Self::None,
        }
    }

    pub(crate) fn move_by(
        self,
        dx: i32,
        dy: i32,
        columns: usize,
        count: usize,
        allow_profile: bool,
    ) -> Self {
        match self {
            Self::Profile if dy > 0 && count > 0 => Self::App(0),
            Self::App(index) => {
                let column = index % columns;
                match (dx, dy) {
                    (-1, 0) if column > 0 => Self::App(index - 1),
                    (1, 0) if column + 1 < columns && index + 1 < count => Self::App(index + 1),
                    (0, -1) if index >= columns => Self::App(index - columns),
                    (0, -1) if allow_profile => Self::Profile,
                    (0, 1) if index - column + columns < count => {
                        Self::App((index + columns).min(count - 1))
                    }
                    _ => self,
                }
            }
            _ => self,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::Focus::{App, None, Profile};

    #[test]
    fn moves_in_four_directions_without_wrapping_at_row_edges() {
        assert_eq!(App(0).move_by(1, 0, 5, 12, false), App(1));
        assert_eq!(App(1).move_by(-1, 0, 5, 12, false), App(0));
        assert_eq!(App(4).move_by(1, 0, 5, 12, false), App(4));
        assert_eq!(App(5).move_by(-1, 0, 5, 12, false), App(5));
        assert_eq!(App(6).move_by(0, -1, 5, 12, false), App(1));
        assert_eq!(App(9).move_by(0, 1, 5, 12, false), App(11));
        assert_eq!(App(11).move_by(0, 1, 5, 12, false), App(11));
    }

    #[test]
    fn reaches_profile_and_returns_to_grid() {
        assert_eq!(App(2).move_by(0, -1, 5, 8, true), Profile);
        assert_eq!(Profile.move_by(0, 1, 5, 8, true), App(0));
        assert_eq!(Profile.move_by(0, 1, 5, 0, true), Profile);
    }

    #[test]
    fn restores_selection_or_falls_back_after_refresh() {
        assert_eq!(App(3).after_refresh(Some(2), 8, false), App(2));
        assert_eq!(App(3).after_refresh(Option::None, 8, false), App(0));
        assert_eq!(Profile.after_refresh(Option::None, 8, false), App(0));
        assert_eq!(None.after_refresh(Option::None, 0, true), Profile);
        assert_eq!(App(3).after_refresh(Option::None, 0, false), None);
    }
}

pub(crate) fn relocate<T>(items: &mut Vec<T>, from: usize, to: usize) {
    if from != to {
        let item = items.remove(from);
        items.insert(to, item);
    }
}

#[test]
fn move_between_rows_and_cancel() {
    let original = (0..13).collect::<Vec<_>>();
    let mut items = original.clone();
    relocate(&mut items, 2, 12);
    assert_eq!(&items[..6], &[0, 1, 3, 4, 5, 6]);
    relocate(&mut items, 12, 2);
    assert_eq!(items, original);
}

pub(crate) fn panel_move(current: i32, dx: i32, dy: i32) -> i32 {
    // Native Control Center: two rows of compact tiles, two full-width settings destinations.
    // 4 Wi-Fi / 5 VPN; 8 Bluetooth / 10 HDMI; 1 Launcher / 11 TV.
    let links = match current {
        4 => [4, 5, 4, 8],
        5 => [4, 5, 5, 10],
        8 => [8, 10, 4, 1],
        10 => [8, 10, 5, 1],
        1 => [1, 1, 8, 11],
        11 => [11, 11, 1, 11],
        _ => return 1,
    };
    let direction = match (dx, dy) {
        (-1, 0) => 0, (1, 0) => 1, (0, -1) => 2, (0, 1) => 3,
        _ => return current,
    };
    links[direction]
}

#[test]
fn all_controls_reachable() {
    let mut seen = vec![1];
    let mut i = 0;
    while i < seen.len() {
        for (x, y) in [(0, 1), (0, -1), (1, 0), (-1, 0)] {
            let next = panel_move(seen[i], x, y);
            if !seen.contains(&next) {
                seen.push(next);
            }
        }
        i += 1;
    }
    assert_eq!(seen.len(), 6);
    assert!(seen.iter().all(|i| [1,4,5,8,10,11].contains(i)));
    assert_eq!(panel_move(1,0,1),11);
    assert_eq!(panel_move(11,0,-1),1);
}

// The first six tiles of the old saved order become favorites on the first
// launch only. An explicitly empty favorite list is not mistaken for defaults.
pub(crate) fn arrange_favorites<T>(apps: &mut [T], saved: Option<&str>, max: usize, key: impl Fn(&T) -> &str) -> usize {
    let Some(saved) = saved else { return apps.len().min(max) };
    let names = saved.lines().take(max).collect::<Vec<_>>();
    apps.sort_by_key(|app| names.iter().position(|name| *name == key(app)).unwrap_or(usize::MAX));
    apps.iter().take(max).take_while(|app| names.contains(&key(app))).count()
}

// Returns the new slot and count, preserving order of all other tiles.
// A full Dock explicitly replaces its last favorite rather than overfilling.
pub(crate) fn favorite_toggle<T>(apps: &mut Vec<T>, index: usize, count: usize, max: usize) -> Option<(usize, usize)> {
    if index >= apps.len() || count > apps.len() || count > max || max == 0 { return None }
    let (to, next_count) = if index < count {
        (count - 1, count - 1)
    } else if count == max {
        (max - 1, count)
    } else {
        (count, count + 1)
    };
    relocate(apps, index, to);
    Some((to, next_count))
}

#[test]
fn explicit_favorites_survive_refresh_and_empty_dock() {
    let mut apps = vec!["a","b","c","d","e","f","g"];
    assert_eq!(arrange_favorites(&mut apps, None, 6, |x| *x), 6);
    assert_eq!(arrange_favorites(&mut apps, Some("c\na\nmissing"), 6, |x| *x), 2);
    assert_eq!(&apps[..3], &["c","a","b"]);
    assert_eq!(arrange_favorites(&mut apps, Some(""), 6, |x| *x), 0);
}

#[test]
fn explicit_pin_unpin_and_full_replacement_never_wrap() {
    let mut apps = vec![0,1,2,3,4,5,6,7];
    assert_eq!(favorite_toggle(&mut apps, 7, 6, 6), Some((5,6)));
    assert_eq!(apps, [0,1,2,3,4,7,5,6]);
    assert_eq!(favorite_toggle(&mut apps, 1, 6, 6), Some((5,5)));
    assert_eq!(apps, [0,2,3,4,7,1,5,6]);
    assert_eq!(favorite_toggle(&mut apps, 6, 5, 6), Some((5,6)));
    assert_eq!(apps, [0,2,3,4,7,5,1,6]);
}

// Exactly three full rows in the library; Home never keeps nonfavorite rows visible.
pub(crate) fn catalogue_window(library: bool, row: usize, count: usize, favorites: usize, columns: usize) -> std::ops::Range<usize> {
    if !library { return 0..favorites.min(count); }
    let start = (row / 3 * 3 * columns).min(count);
    start..(start + 3 * columns).min(count)
}

#[test]
fn catalogue_residency_matches_complete_pages_and_empty_dock() {
    assert_eq!(catalogue_window(false,0,100,6,6),0..6);
    assert_eq!(catalogue_window(false,0,100,0,6),0..0);
    assert_eq!(catalogue_window(true,0,100,6,6),0..18);
    assert_eq!(catalogue_window(true,2,100,6,6),0..18);
    assert_eq!(catalogue_window(true,3,100,6,6),18..36);
    assert_eq!(catalogue_window(true,3,19,6,6),18..19);
}
