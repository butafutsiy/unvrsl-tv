//! Hidden packages keep their slots in the saved order. Moving apps in the
//! visible grid changes only the other slots. "!" cannot start a package name.
use std::collections::{BTreeMap, HashMap};

pub(crate) struct Hidden<T>(BTreeMap<usize, T>);

impl<T> Hidden<T> {
    pub fn new() -> Self {
        Self(BTreeMap::new())
    }

    pub fn split(mut apps: Vec<T>, order: &str, package: impl Fn(&T) -> &str) -> (Vec<T>, Self) {
        let saved: HashMap<_, _> = order
            .lines()
            .enumerate()
            .map(|(i, line)| (line.trim_start_matches('!'), (i, line.starts_with('!'))))
            .collect();
        apps.sort_by_key(|app| saved.get(package(app)).map_or(usize::MAX, |entry| entry.0));
        let mut visible = Vec::new();
        let mut hidden = Self::new();
        for (slot, app) in apps.into_iter().enumerate() {
            if saved.get(package(&app)).is_some_and(|entry| entry.1) {
                hidden.0.insert(slot, app);
            } else {
                visible.push(app);
            }
        }
        (visible, hidden)
    }

    pub fn items_mut(&mut self) -> impl Iterator<Item = &mut T> {
        self.0.values_mut()
    }

    pub fn items(&self) -> impl ExactSizeIterator<Item = &T> {
        self.0.values()
    }

    pub fn order(&self, visible: &[T], package: impl Fn(&T) -> &str) -> String {
        let mut result = String::new();
        let mut apps = visible.iter();
        for slot in 0..visible.len() + self.0.len() {
            if slot > 0 {
                result.push('\n');
            }
            let app = if let Some(app) = self.0.get(&slot) {
                result.push('!');
                app
            } else {
                apps.next().expect("hidden slots are within the catalogue")
            };
            result.push_str(package(app));
        }
        result
    }

    // Return the position in the hidden list, allowing a failed save to be undone.
    pub fn hide(&mut self, visible: &mut Vec<T>, index: usize) -> Option<usize> {
        if index >= visible.len() {
            return None;
        }
        let mut slot = index;
        for &reserved in self.0.keys() {
            if reserved > slot {
                break;
            }
            slot += 1;
        }
        self.0.insert(slot, visible.remove(index));
        Some(slot - index)
    }

    pub fn restore(&mut self, visible: &mut Vec<T>, index: usize) -> Option<usize> {
        let slot = *self.0.keys().nth(index)?;
        let position = slot - index;
        visible.insert(position, self.0.remove(&slot)?);
        Some(position)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn migrates_existing_order_and_keeps_hidden_slots_during_moves() {
        let (mut apps, mut hidden) = Hidden::split(vec!["a", "b", "c", "d"], "b\na\nd\nc", |s| *s);
        assert_eq!(hidden.hide(&mut apps, 1), Some(0));
        assert_eq!(apps, ["b", "d", "c"]);
        crate::grid::relocate(&mut apps, 2, 0);
        let saved = hidden.order(&apps, |s| *s);
        assert_eq!(saved, "c\n!a\nb\nd");
        let (mut apps, mut hidden) = Hidden::split(vec!["a", "b", "c", "e"], &saved, |s| *s);
        assert_eq!(apps, ["c", "b", "e"]);
        assert_eq!(hidden.restore(&mut apps, 0), Some(1));
        assert_eq!(apps, ["c", "a", "b", "e"]);
    }

    #[test]
    fn all_hidden_survives_restart_and_out_of_order_restore() {
        let mut apps = vec!["a", "b", "c"];
        let mut hidden = Hidden::new();
        for i in [1, 1, 0] {
            hidden.hide(&mut apps, i).unwrap();
        }
        assert!(apps.is_empty());
        let saved = hidden.order(&apps, |s| *s);
        let (mut apps, mut hidden) = Hidden::split(vec!["c", "b", "a"], &saved, |s| *s);
        assert!(apps.is_empty());
        for i in [2, 0, 0] {
            hidden.restore(&mut apps, i).unwrap();
        }
        assert_eq!(apps, ["a", "b", "c"]);
        assert_eq!(hidden.restore(&mut apps, 0), None);
    }

    #[test]
    fn hide_and_rollback_at_every_dock_boundary() {
        for mask in 0..256 {
            let mut hidden = Hidden::new();
            let mut visible = (0..8).collect::<Vec<_>>();
            for i in (0..8).rev() {
                if mask & (1 << i) != 0 {
                    hidden.hide(&mut visible, i).unwrap();
                }
            }
            let expected = visible.clone();
            let before = hidden.items().copied().collect::<Vec<_>>();
            for i in 0..visible.len() {
                let index = hidden.hide(&mut visible, i).unwrap();
                assert_eq!(hidden.restore(&mut visible, index), Some(i));
                assert_eq!(visible, expected);
                assert!(hidden.items_mut().map(|n| *n).eq(before.iter().copied()));
            }
        }
    }

    #[test]
    fn removing_hidden_app_and_adding_new_one_compacts_slots() {
        let (apps, hidden) = Hidden::split(vec!["b", "c", "d"], "!a\nb\n!c", |s| *s);
        assert_eq!(apps, ["b", "d"]);
        assert_eq!(hidden.order(&apps, |s| *s), "b\n!c\nd");
    }
}
