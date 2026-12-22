//! The one folder structure Obelus supports:
//!
//! ```text
//! [library]/Artist/(year) Album/## - Track.[ext]
//! [library]/Artist/(year) Album/cover.[ext]
//! [library]/Artist/(year) Album/Disc #/## - Track.[ext]
//! ```

use std::path::Path;

/// What the path of a song says about it.
#[derive(Debug, PartialEq, Eq)]
pub(super) struct Place<'a> {
    pub artist: &'a str,
    pub year: &'a str,
    pub album: &'a str,
    pub disc: Option<u32>,
    pub track: u32,
    pub title: &'a str,
}

/// Reads a path relative to the library. `None` means it is outside the layout.
pub(super) fn parse(relative: &Path) -> Option<Place<'_>> {
    let parts = relative
        .iter()
        .map(|part| part.to_str())
        .collect::<Option<Vec<_>>>()?;
    let (artist, album, disc) = match parts[..] {
        [artist, album, _] => (artist, album, None),
        [artist, album, disc, _] => {
            let (word, number) = disc.split_once(' ')?;
            if !word.eq_ignore_ascii_case("disc") {
                return None;
            }
            (artist, album, Some(digits(number)?))
        }
        _ => return None,
    };

    let (year, album) = album.strip_prefix('(')?.split_once(") ")?;
    if year.len() != 4 {
        return None;
    }
    digits(year)?;

    let (track, title) = relative.file_stem()?.to_str()?.split_once(" - ")?;
    if album.is_empty() || title.is_empty() {
        return None;
    }
    Some(Place {
        artist,
        year,
        album,
        disc,
        track: digits(track)?,
        title,
    })
}

/// Unlike `str::parse`, rejects a leading `+`.
fn digits(text: &str) -> Option<u32> {
    text.bytes()
        .all(|b| b.is_ascii_digit())
        .then(|| text.parse().ok())?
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
                year: "2014",
                album: "†††",
                disc: None,
                track: 1,
                title: "†his Is a †rick",
            })
        );
        assert_eq!(
            parse(Path::new(
                "A/(1999) B (Live) (2) C/Disc 2/10 - D - E vs. F.flac"
            )),
            Some(Place {
                artist: "A",
                year: "1999",
                album: "B (Live) (2) C",
                disc: Some(2),
                track: 10,
                title: "D - E vs. F",
            })
        );
    }

    #[test]
    fn rejects_everything_else() {
        for path in [
            "01 - Loose.ogg",
            "Artist/01 - No album.ogg",
            "Artist/Album without year/01 - Song.ogg",
            "Artist/(99) Album/01 - Song.ogg",
            "Artist/(1999) /01 - Song.ogg",
            "Artist/(1999) Album/Song.ogg",
            "Artist/(1999) Album/01 Song.ogg",
            "Artist/(1999) Album/ - Song.ogg",
            "Artist/(1999) Album/+1 - Song.ogg",
            "Artist/(1999) Album/.trashed-1 - Song.ogg",
            "Artist/(1999) Album/Bonus/01 - Song.ogg",
            "Artist/(1999) Album/Disc 1/Extra/01 - Song.ogg",
        ] {
            assert_eq!(parse(Path::new(path)), None, "{path}");
        }
    }
}
