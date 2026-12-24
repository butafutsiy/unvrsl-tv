//! Icon residency is bounded by the viewport, independently of catalogue size.
use std::ops::Range;

pub(crate) const COLUMNS: usize = 6;

pub(crate) fn resident(row: usize, count: usize) -> Range<usize> {
    let end = if row == 0 { 2 } else { row + 3 };
    (row.saturating_sub(2) * COLUMNS).min(count)..(end * COLUMNS).min(count)
}

// The selected app loads first, followed by its row and adjacent rows.
pub(crate) fn priority(window: Range<usize>, selected: usize) -> impl Iterator<Item = usize> {
    let row = selected / COLUMNS * COLUMNS;
    let above = window.start..row.min(window.end);
    let below = (row + COLUMNS).max(window.start)..window.end;
    std::iter::once(selected)
        .filter({
            let range = window.clone();
            move |i| range.contains(i)
        })
        .chain(
            (row.max(window.start)..(row + COLUMNS).min(window.end))
                .filter(move |&i| i != selected),
        )
        .chain(above.rev())
        .chain(below)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn bounded_and_first_row_only_prefetches_one_row() {
        assert_eq!(resident(0, 10000), 0..12);
        assert_eq!(resident(1, 10000), 0..24);
        assert_eq!(resident(90, 10000).len(), 30);
        assert_eq!(resident(3, 19), 6..19);
        assert_eq!(resident(0, 0), 0..0);
    }

    #[test]
    fn priority_covers_exactly_the_window() {
        for count in 1..100 {
            for selected in 0..count {
                let range = resident(selected / COLUMNS, count);
                let mut slots: Vec<_> = priority(range.clone(), selected).collect();
                assert_eq!(slots[0], selected);
                slots.sort_unstable();
                assert_eq!(slots, range.collect::<Vec<_>>());
            }
        }
    }
}
