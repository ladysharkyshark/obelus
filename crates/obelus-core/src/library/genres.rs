//! Which genres there are, and which of them belong together.

use std::collections::HashMap;
use std::sync::LazyLock;

use super::names::{Genre, genre_key};

/// Each family in brackets, followed by its genres.
const LIST: &str = include_str!("genres.txt");

struct Known {
    /// In the order of the list.
    families: Vec<Genre>,
    /// Every genre, and the index of its family.
    genres: HashMap<String, (Genre, usize)>,
}

static KNOWN: LazyLock<Known> = LazyLock::new(|| {
    let mut known = Known {
        families: Vec::new(),
        genres: HashMap::new(),
    };
    let text: Vec<_> = LIST.lines().filter(|line| !line.starts_with('#')).collect();
    for family in text.join(" ").split('[').skip(1) {
        let (name, genres) = family
            .split_once(']')
            .expect("a family ends with a bracket");
        let index = known.families.len();
        known.families.push(Genre::new(name));
        for name in std::iter::once(name).chain(genres.split(',').map(str::trim)) {
            let genre = Genre::new(name);
            known.genres.insert(genre.key.clone(), (genre, index));
        }
    }
    known
});

fn find(name: &str) -> Option<&'static (Genre, usize)> {
    KNOWN.genres.get(&genre_key(name)).or_else(|| {
        let (rest, last) = name.trim().rsplit_once(' ')?;
        let is_music = last.eq_ignore_ascii_case("music");
        is_music.then(|| KNOWN.genres.get(&genre_key(rest)))?
    })
}

/// All families, in the order to offer them in.
#[uniffi::export]
pub fn genre_families() -> Vec<Genre> {
    KNOWN.families.clone()
}

/// The family of a genre. Of an unknown one, the end of the name decides, because "Norwegian Black
/// Metal" is a kind of black metal.
#[uniffi::export]
pub fn genre_family(name: &str) -> Option<Genre> {
    let ends = name
        .char_indices()
        .filter(|(_, c)| c.is_whitespace() || matches!(c, '-' | '/'))
        .map(|(index, c)| &name[index + c.len_utf8()..]);
    std::iter::once(name)
        .chain(ends)
        .find_map(find)
        .map(|(_, family)| KNOWN.families[*family].clone())
}

/// The genre that a tag of MusicBrainz means, or nothing, because people tag anything there.
#[uniffi::export]
pub fn known_genre(tag: &str) -> Option<Genre> {
    find(tag).map(|(genre, _)| genre.clone())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn family(name: &str) -> Option<String> {
        genre_family(name).map(|family| family.name)
    }

    #[test]
    fn every_genre_is_in_one_family() {
        let names = LIST
            .lines()
            .filter(|line| !line.starts_with('#'))
            .collect::<Vec<_>>()
            .join(" ");
        let names: Vec<_> = names
            .split([',', '[', ']'])
            .map(str::trim)
            .filter(|name| !name.is_empty())
            .collect();
        assert_eq!(names.len(), KNOWN.genres.len(), "a genre is there twice");
        assert!(names.len() > 1000);
    }

    #[test]
    fn finds_the_family_whatever_the_spelling() {
        assert_eq!(family("post rock").as_deref(), Some("Rock"));
        assert_eq!(family("Hip-Hop").as_deref(), Some("Hip Hop"));
        assert_eq!(family("r&b").as_deref(), Some("R&B"));
        assert_eq!(family("Electronic Music").as_deref(), Some("Electronic"));
        assert_eq!(family("SHOEGAZE").as_deref(), Some("Rock"));
        assert_eq!(family("Witch House").as_deref(), Some("Electronic"));
    }

    #[test]
    fn the_end_of_the_name_decides_about_unknown_genres() {
        assert_eq!(family("Norwegian Black Metal").as_deref(), Some("Metal"));
        assert_eq!(family("Swedish indie-pop").as_deref(), Some("Pop"));
        assert_eq!(family("Hip-Hop/Rap").as_deref(), Some("Hip Hop"));
        assert_eq!(family("alt/indie??").as_deref(), Some("Rock"));
        assert_eq!(family("Misc"), None);
        assert_eq!(family("†††"), None);
        assert_eq!(family(""), None);
    }

    #[test]
    fn only_genres_count_among_tags() {
        let known = |tag| known_genre(tag).map(|genre| genre.name);
        assert_eq!(known("dream pop").as_deref(), Some("Dream Pop"));
        assert_eq!(known("idm").as_deref(), Some("IDM"));
        for tag in [
            "seen live",
            "american",
            "2014",
            "favorite rock",
            "music",
            "",
        ] {
            assert_eq!(known(tag), None, "{tag}");
        }
    }
}
