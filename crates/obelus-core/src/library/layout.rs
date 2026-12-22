//! The folder structure Obelus understands:
//!
//! ```text
//! [library]/Artist/(year) Album/## - Track.[ext]
//! [library]/Artist/(year) Album/cover.[ext]
//! [library]/Artist/(year) Album/Disc #/## - Track.[ext]
//! ```
//!
//! Only the artist and album folders are required. The year, the number and name of a disc and the
//! name of a file can look different, and are used as far as they can be understood.

use std::path::Path;

/// What the path of a song says about it.
#[derive(Debug, PartialEq, Eq)]
pub(super) struct Place<'a> {
    pub artist: &'a str,
    pub year: Option<&'a str>,
    pub album: &'a str,
    pub disc: Option<u32>,
    pub track: Option<u32>,
    pub title: &'a str,
    /// The file name with the number, in case that is part of the title: "99 Problems".
    pub name: &'a str,
}

/// Reads a path relative to the library. `None` means that it is not inside an album folder.
pub(super) fn parse(relative: &Path) -> Option<Place<'_>> {
    let parts = relative
        .iter()
        .map(|part| part.to_str())
        .collect::<Option<Vec<_>>>()?;
    let [artist, folder, discs @ .., _] = &parts[..] else {
        return None;
    };
    let (year, album) = match split_year(folder) {
        Some((year, album)) => (Some(year), album),
        None => (None, *folder),
    };
    let name = relative.file_stem()?.to_str()?;
    let (disc, track, title) = split_number(name).unwrap_or((None, None, name));
    Some(Place {
        artist,
        year,
        album,
        disc: discs.last().and_then(|folder| disc_number(folder)).or(disc),
        track,
        title,
        name,
    })
}

/// "(1999) Album"
fn split_year(folder: &str) -> Option<(&str, &str)> {
    let (year, album) = folder.strip_prefix('(')?.split_once(") ")?;
    let is_year = year.len() == 4 && year.bytes().all(|b| b.is_ascii_digit());
    (is_year && !album.is_empty()).then_some((year, album))
}

/// The first number in "Disc 2", "CD2" or "Digital Media 02", unless it looks like a year.
fn disc_number(folder: &str) -> Option<u32> {
    let start = folder.find(|c: char| c.is_ascii_digit())?;
    let (digits, _) = split_digits(&folder[start..]);
    (digits.len() <= 2).then(|| digits.parse().ok())?
}

/// The disc, track and title in "01 - Title", "01. Title", "01 Title" or "1-01 Title".
fn split_number(name: &str) -> Option<(Option<u32>, Option<u32>, &str)> {
    let (first, rest) = split_digits(name);
    let (disc, track, rest) = match rest.strip_prefix('-').map(split_digits) {
        Some((second, rest)) if second.len() == 2 => (Some(first), second, rest),
        _ => (None, first, rest),
    };
    let (separator, title) = [" - ", ". ", ") ", ".", "_", "-", " "]
        .into_iter()
        .find_map(|separator| Some((separator, rest.strip_prefix(separator)?)))?;
    // These could also be part of the title: "7 Rings", "1-800-273-8255". Two digits are safer.
    let is_number = match separator {
        " " | "-" => track.len() == 2,
        _ => (1..=3).contains(&track.len()),
    };
    if !is_number || title.is_empty() {
        return None;
    }
    let disc = disc.and_then(|disc| disc.parse().ok());
    Some((disc, track.parse().ok(), title))
}

fn split_digits(text: &str) -> (&str, &str) {
    let end = text.bytes().take_while(u8::is_ascii_digit).count();
    text.split_at(end)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_the_layout() {
        assert_eq!(
            parse(Path::new("†††/(2014) †††/01 - †his Is a †rick.ogg")),
            Some(Place {
                artist: "†††",
                year: Some("2014"),
                album: "†††",
                disc: None,
                track: Some(1),
                title: "†his Is a †rick",
                name: "01 - †his Is a †rick",
            })
        );
        assert_eq!(
            parse(Path::new(
                "A/(1999) B (Live) (2) C/Disc 2/10 - D - E vs. F.flac"
            )),
            Some(Place {
                artist: "A",
                year: Some("1999"),
                album: "B (Live) (2) C",
                disc: Some(2),
                track: Some(10),
                title: "D - E vs. F",
                name: "10 - D - E vs. F",
            })
        );
    }

    #[test]
    fn needs_an_artist_and_an_album() {
        assert_eq!(parse(Path::new("01 - Loose.ogg")), None);
        assert_eq!(parse(Path::new("Artist/01 - No album.ogg")), None);
        for (folder, year, album) in [
            ("Album", None, "Album"),
            ("(99) Album", None, "(99) Album"),
            ("(1999) ", None, "(1999) "),
            ("(What's the Story) Album", None, "(What's the Story) Album"),
        ] {
            let path = format!("Artist/{folder}/01 - Song.ogg");
            let place = parse(Path::new(&path)).unwrap();
            assert_eq!((place.year, place.album), (year, album));
        }
    }

    #[test]
    fn understands_many_file_names() {
        for (name, disc, track, title) in [
            ("01. Song", None, Some(1), "Song"),
            ("01 Song", None, Some(1), "Song"),
            ("1_Song", None, Some(1), "Song"),
            ("101 - Song", None, Some(101), "Song"),
            ("2-03 Song", Some(2), Some(3), "Song"),
            ("2-03. Song", Some(2), Some(3), "Song"),
            ("Song", None, None, "Song"),
            ("7 Rings", None, None, "7 Rings"),
            ("1999", None, None, "1999"),
            ("1979 - Remix", None, None, "1979 - Remix"),
            ("1-800-273-8255", None, None, "1-800-273-8255"),
            ("50ft Queenie", None, None, "50ft Queenie"),
            ("01 - ", None, None, "01 - "),
            ("+1 - Song", None, None, "+1 - Song"),
        ] {
            let path = format!("Artist/Album/{name}.ogg");
            let place = parse(Path::new(&path)).unwrap();
            assert_eq!(
                (place.disc, place.track, place.title),
                (disc, track, title),
                "{name}"
            );
        }
    }

    #[test]
    fn understands_many_disc_folders() {
        for (folder, disc) in [
            ("CD1", Some(1)),
            ("Digital Media 02", Some(2)),
            ("disc 3 - Live 1999", Some(3)),
            ("Bonus", None),
            ("Live 1999", None),
        ] {
            let path = format!("Artist/(1999) Album/{folder}/01 - Song.ogg");
            assert_eq!(parse(Path::new(&path)).unwrap().disc, disc, "{folder}");
        }
    }
}
