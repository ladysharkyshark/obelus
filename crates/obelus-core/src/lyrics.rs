//! Lyrics, with or without the time of each line.
//!
//! LRC files look like this. A line can have several times, and lines need not be in order:
//!
//! ```text
//! [ar:Someone]
//! [offset:+200]
//! [00:12.34]First line
//! [00:20.00][01:10.00]Sung twice
//! ```

use std::time::Duration;

use crate::library::cut;

/// Much more than any song has. Also of the result, where repeated lines take up space each time.
pub(crate) const MAX_BYTES: usize = 1 << 20;
/// In characters. Longer lines take long to draw.
const MAX_LINE: usize = 10_000;

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Lyrics {
    /// Whether every line has a time. Otherwise none has.
    pub synced: bool,
    pub lines: Vec<Line>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Line {
    pub start: Option<Duration>,
    /// Empty where the singing pauses.
    pub text: String,
}

/// Picks the first lyrics with times, or else the first that are not empty.
pub(crate) fn best_of(sources: impl IntoIterator<Item = String>) -> Option<Lyrics> {
    let mut plain = None;
    for text in sources {
        let lyrics = parse(&text);
        if lyrics.synced {
            return Some(lyrics);
        }
        if plain.is_none() && !lyrics.lines.is_empty() {
            plain = Some(lyrics);
        }
    }
    plain
}

fn parse(text: &str) -> Lyrics {
    let mut synced = Vec::new();
    let mut plain = Vec::new();
    // In milliseconds. Positive means the lyrics should appear earlier.
    let mut offset = 0_i64;
    let mut left = MAX_BYTES;
    let text = &text[..text.floor_char_boundary(MAX_BYTES)];
    for line in text.trim_start_matches('\u{feff}').lines() {
        let mut rest = line.trim();
        let mut times = Vec::new();
        let mut is_header = false;
        while let Some((tag, after)) = rest.strip_prefix('[').and_then(|r| r.split_once(']')) {
            if let Some(time) = milliseconds(tag) {
                times.push(time);
            } else if let Some((name, value)) = header(tag)
                && times.is_empty()
                && after.trim().is_empty()
            {
                is_header = true;
                if name.eq_ignore_ascii_case("offset") {
                    offset = value.trim().parse().unwrap_or(0);
                }
            } else {
                // Square brackets that belong to the lyrics, such as "[Chorus]".
                break;
            }
            rest = after.trim();
        }
        if is_header {
            continue;
        }
        let mut words = without_word_times(rest);
        words.truncate(cut(&words, MAX_LINE).len());
        for time in times {
            if words.len() > left {
                break;
            }
            left -= words.len();
            synced.push((time, words.clone()));
        }
        plain.push(words);
    }

    if !synced.is_empty() {
        synced.sort_by_key(|(time, _)| *time); // Stable, so translations stay below their line.
        let lines = synced.into_iter().map(|(time, text)| Line {
            start: Some(Duration::from_millis((time - offset).max(0) as u64)),
            text,
        });
        return Lyrics {
            synced: true,
            lines: lines.collect(),
        };
    }
    let is_text = |line: &String| !line.is_empty();
    let first = plain.iter().position(is_text).unwrap_or(plain.len());
    let last = plain
        .iter()
        .rposition(is_text)
        .map_or(first, |last| last + 1);
    Lyrics {
        synced: false,
        lines: plain
            .drain(first..last)
            .map(|text| Line { start: None, text })
            .collect(),
    }
}

/// Reads "mm:ss", "mm:ss.xx", "mm:ss:xx" or "hh:mm:ss.xx", with any number of decimals.
fn milliseconds(tag: &str) -> Option<i64> {
    let is_number = |text: &str| !text.is_empty() && text.bytes().all(|b| b.is_ascii_digit());
    let (clock, fraction) = match tag.split_once('.') {
        Some((clock, fraction)) => (clock, fraction),
        None => match tag.rsplit_once(':') {
            Some((clock, fraction)) if clock.contains(':') => (clock, fraction),
            _ => (tag, "0"),
        },
    };
    if !is_number(fraction) || !clock.contains(':') {
        return None;
    }
    let mut seconds = 0_i64;
    for part in clock.split(':') {
        if !is_number(part) {
            return None;
        }
        seconds = seconds
            .checked_mul(60)?
            .checked_add(part.parse::<u32>().ok()?.into())?;
    }
    let fraction = format!("{fraction:0<3}")[..3].parse::<i64>().ok()?;
    seconds.checked_mul(1000)?.checked_add(fraction)
}

/// Reads "name:value", as in `[ar:Someone]`.
fn header(tag: &str) -> Option<(&str, &str)> {
    let (name, value) = tag.split_once(':')?;
    let is_name =
        name == "#" || (!name.is_empty() && name.bytes().all(|b| b.is_ascii_alphabetic()));
    is_name.then_some((name, value))
}

/// Removes the times that "enhanced" LRC puts before every word: "<00:12.34>First <00:12.80>line".
fn without_word_times(line: &str) -> String {
    let mut words = String::new();
    let mut rest = line;
    while let Some(start) = rest.find('<') {
        words.push_str(&rest[..start]);
        rest = &rest[start + 1..];
        // Up to the next "<", so that a line full of them isn't searched again for each.
        let tag = rest.split('<').next().unwrap_or_default();
        match tag.split_once('>') {
            Some((time, _)) if milliseconds(time).is_some() => rest = &rest[time.len() + 1..],
            _ => words.push('<'),
        }
    }
    words.push_str(rest);
    words.trim().to_owned()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn synced(text: &str) -> Vec<(u128, String)> {
        let lyrics = parse(text);
        assert!(lyrics.synced);
        let lines = lyrics.lines.into_iter();
        lines
            .map(|line| (line.start.unwrap().as_millis(), line.text))
            .collect()
    }

    #[test]
    fn reads_times() {
        assert_eq!(
            synced(
                "\u{feff}[ar:†††]\r\n[00:20.5][01:10.250]Twice\r\n[00:01]One [live]\n[00:03:07]\nNo time"
            ),
            [
                (1000, "One [live]".to_owned()),
                (3070, String::new()),
                (20500, "Twice".to_owned()),
                (70250, "Twice".to_owned()),
            ]
        );
    }

    #[test]
    fn applies_the_offset() {
        assert_eq!(
            synced("[offset:+500]\n[00:00.20]A\n[00:01.00]B"),
            [(0, "A".to_owned()), (500, "B".to_owned())]
        );
    }

    #[test]
    fn drops_word_times() {
        assert_eq!(
            synced("[00:01.00]<00:01.00>I <3 <00:01.50>you <00:02.00>"),
            [(1000, "I <3 you".to_owned())]
        );
    }

    #[test]
    fn keeps_plain_lyrics() {
        let lyrics = parse("\n[Chorus]\nLa: la\n\nLa\n\n");
        let lines: Vec<_> = lyrics.lines.iter().map(|line| &line.text[..]).collect();
        assert!(!lyrics.synced);
        assert_eq!(lines, ["[Chorus]", "La: la", "", "La"]);
    }

    #[test]
    fn prefers_lyrics_with_times() {
        let best = |sources: &[&str]| best_of(sources.iter().map(|s| (*s).to_owned()));
        assert!(best(&["Plain", "[00:01.00]Synced"]).unwrap().synced);
        assert_eq!(
            best(&["", "First", "Second"]).unwrap().lines[0].text,
            "First"
        );
        assert_eq!(best(&["", "[ar:Nobody]"]), None);
    }

    #[test]
    fn stays_small() {
        // Each time repeats the text.
        let text = format!("{}{}", "[0:1]".repeat(10_000), "x".repeat(5000));
        let lines = synced(&text);
        assert!(lines.iter().map(|(_, text)| text.len()).sum::<usize>() <= MAX_BYTES);
        assert_eq!(lines[0].1.len(), 5000);

        let long = parse(&"†".repeat(MAX_BYTES));
        assert_eq!(long.lines[0].text.chars().count(), MAX_LINE);
    }

    /// Without the shortcut, this takes minutes.
    #[test]
    fn copes_with_many_angle_brackets() {
        let text = "<".repeat(MAX_BYTES - 1) + ">";
        assert_eq!(without_word_times(&text), text);
    }

    #[test]
    fn survives_nonsense() {
        for text in [
            "[",
            "[]",
            "[:]",
            "[1:]x",
            "[999999999999:00]x",
            "[00:00.é]x",
            "<<>",
        ] {
            assert!(!parse(text).synced, "{text}");
        }
    }
}
