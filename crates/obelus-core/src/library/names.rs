//! Decides which spellings of a name mean the same artist or genre.

use std::collections::HashSet;

use unicode_normalization::UnicodeNormalization;

use super::Credit;

/// One artist, without the others they worked with.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Person {
    pub key: String,
    pub name: String,
}

#[uniffi::export]
impl Credit {
    pub fn display_name(&self) -> String {
        self.names.join("; ")
    }

    pub fn sort_name(&self) -> String {
        if self.sort_names.is_empty() {
            self.display_name()
        } else {
            self.sort_names.join("; ")
        }
    }

    /// The same for everything credited to exactly these artists, however they are spelled.
    pub fn key(&self) -> String {
        if self.musicbrainz_ids.is_empty() {
            return name_key(&self.display_name());
        }
        let mut ids: Vec<_> = self.musicbrainz_ids.iter().map(String::as_str).collect();
        ids.sort_unstable();
        ids.dedup();
        ids.join("+")
    }

    /// Everyone involved, one by one. Someone credited alone has the key of the whole credit.
    pub fn people(&self) -> Vec<Person> {
        let names = if self.artists.is_empty() {
            &self.names
        } else {
            &self.artists
        };
        let ids = &self.musicbrainz_ids;
        names
            .iter()
            .enumerate()
            .map(|(index, name)| Person {
                // Without one ID per name there is no telling which ID belongs to whom.
                key: match ids.get(index) {
                    Some(id) if ids.len() == names.len() => id.clone(),
                    _ => name_key(name),
                },
                name: name.clone(),
            })
            .collect()
    }
}

fn name_key(name: &str) -> String {
    format!("name:{}", name.nfc().collect::<String>().to_lowercase())
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Genre {
    pub key: String,
    pub name: String,
}

impl Genre {
    /// Taggers often put several genres in one value: "Alternative Rock, Electronic".
    pub(super) fn split(values: &[String]) -> Vec<Self> {
        let mut seen = HashSet::new();
        values
            .iter()
            .flat_map(|value| value.split([',', ';']))
            .map(str::trim)
            .filter(|name| !name.is_empty())
            .map(|name| Self {
                key: genre_key(name),
                name: name.to_owned(),
            })
            .filter(|genre| seen.insert(genre.key.clone()))
            .collect()
    }
}

/// "Hip-Hop", "hip hop" and "HipHop" are one genre.
fn genre_key(name: &str) -> String {
    let lower: String = name.nfc().collect::<String>().to_lowercase();
    let key: String = lower.chars().filter(|c| c.is_alphanumeric()).collect();
    // Never merge genres that have no letters at all.
    if key.is_empty() { lower } else { key }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn credit(names: &[&str], artists: &[&str], ids: &[&str]) -> Credit {
        let owned = |list: &[&str]| list.iter().map(|s| (*s).to_owned()).collect();
        Credit {
            names: owned(names),
            sort_names: Vec::new(),
            artists: owned(artists),
            musicbrainz_ids: owned(ids),
        }
    }

    #[test]
    fn ids_decide_who_is_who() {
        let crosses = credit(&["†††"], &[], &["id-1"]);
        assert_eq!(crosses.key(), credit(&["Crosses"], &[], &["id-1"]).key());
        assert_ne!(crosses.key(), credit(&["†††"], &[], &["id-2"]).key());
        assert_eq!(crosses.people()[0].key, crosses.key());
    }

    #[test]
    fn names_decide_without_ids() {
        // The same letter, precomposed and as "o" with a separate accent.
        assert_eq!(
            credit(&["Bj\u{f6}rk"], &[], &[]).key(),
            credit(&["BJO\u{308}RK"], &[], &[]).key()
        );
        assert_ne!(
            credit(&["†††"], &[], &[]).key(),
            credit(&["!!!"], &[], &[]).key()
        );
    }

    #[test]
    fn separates_people() {
        let keys = |credit: Credit| -> Vec<_> {
            let people = credit.people().into_iter();
            people.map(|person| person.key).collect()
        };
        assert_eq!(
            keys(credit(&["A feat. B"], &["A", "B"], &["1", "2"])),
            ["1", "2"]
        );
        assert_eq!(
            keys(credit(&["A feat. B"], &[], &["1", "2"])),
            ["name:a feat. b"]
        );
    }

    #[test]
    fn splits_and_merges_genres() {
        let split = |values: &[&str]| -> Vec<_> {
            let values: Vec<_> = values.iter().map(|s| (*s).to_owned()).collect();
            let genres = Genre::split(&values).into_iter();
            genres.map(|genre| (genre.key, genre.name)).collect()
        };
        let pair = |key: &str, name: &str| (key.to_owned(), name.to_owned());
        assert_eq!(
            split(&["Hip-Hop, R&B; ", "hip hop", "霧, ***"]),
            [
                pair("hiphop", "Hip-Hop"),
                pair("rb", "R&B"),
                pair("霧", "霧"),
                pair("***", "***")
            ]
        );
    }
}
