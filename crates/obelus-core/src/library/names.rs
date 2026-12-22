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

/// One of several album artists. Tags often have an ID for each, but only one name for all of
/// them, "A & B". Whoever uses this has to find the missing names elsewhere in the library.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct Member {
    pub key: String,
    pub name: Option<String>,
    pub sort_name: Option<String>,
}

impl Credit {
    /// Tidies up the values of the tags. The same name can be there twice, for example because
    /// both "ALBUMARTIST" and "ALBUM ARTIST" are filled in, or as one text: "A; A".
    pub(super) fn new(
        names: Vec<String>,
        sort_names: Vec<String>,
        artists: Vec<String>,
        musicbrainz_ids: Vec<String>,
    ) -> Self {
        let mut seen = HashSet::new();
        let ids: Vec<_> = musicbrainz_ids
            .into_iter()
            .filter(|id| seen.insert(id.clone()))
            .collect();
        let mut artists = without_repeats(artists);
        let names = without_repeats(names);
        // Semicolons can be part of a name. Only as many IDs as parts prove that they are not.
        if artists.is_empty()
            && let [name] = &names[..]
        {
            let parts = without_repeats(split_list(name));
            if parts.len() > 1 && parts.len() == ids.len() {
                artists = parts;
            }
        }
        Self {
            names,
            sort_names: without_repeats(sort_names),
            artists,
            musicbrainz_ids: ids,
        }
    }
}

/// Keeps the first of each name, also within a value.
fn without_repeats(names: Vec<String>) -> Vec<String> {
    let mut seen = HashSet::new();
    names
        .into_iter()
        .map(|name| {
            let parts = split_list(&name);
            let repeats = parts.len() > 1
                && parts
                    .iter()
                    .all(|part| name_key(part) == name_key(&parts[0]));
            if repeats { parts[0].clone() } else { name }
        })
        .filter(|name| seen.insert(name_key(name)))
        .collect()
}

fn split_list(names: &str) -> Vec<String> {
    let parts = names.split(';').map(str::trim);
    parts
        .filter(|part| !part.is_empty())
        .map(str::to_owned)
        .collect()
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

    /// The artists who share this credit, or nothing if it can't be told that there are several.
    /// Names are never split, because "&" and commas are part of many.
    pub fn members(&self) -> Vec<Member> {
        let people = self.people();
        let ids = &self.musicbrainz_ids;
        let members: Vec<_> = if people.len() == ids.len() || ids.is_empty() {
            let named = people.into_iter();
            named.map(|it| (it.key, Some(it.name))).collect()
        } else {
            ids.iter().map(|id| (id.clone(), None)).collect()
        };
        if members.len() < 2 {
            return Vec::new();
        }
        let has_sort_names = self.sort_names.len() == members.len();
        members
            .into_iter()
            .enumerate()
            .map(|(index, (key, name))| Member {
                key,
                name,
                sort_name: has_sort_names.then(|| self.sort_names[index].clone()),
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
    pub(super) fn new(name: &str) -> Self {
        Self {
            key: genre_key(name),
            name: name.to_owned(),
        }
    }

    /// Taggers often put several genres in one value: "Alternative Rock, Electronic".
    pub(super) fn split(values: &[String]) -> Vec<Self> {
        let mut seen = HashSet::new();
        values
            .iter()
            .flat_map(|value| value.split([',', ';']))
            .map(str::trim)
            .filter(|name| !name.is_empty())
            .map(Self::new)
            .filter(|genre| seen.insert(genre.key.clone()))
            .collect()
    }
}

/// "Hip-Hop", "hip hop" and "HipHop" are one genre.
pub(super) fn genre_key(name: &str) -> String {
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
    fn drops_repeated_names() {
        let new = |names: &[&str], artists: &[&str], ids: &[&str]| {
            let raw = credit(names, artists, ids);
            Credit::new(
                raw.names.clone(),
                raw.names,
                raw.artists,
                raw.musicbrainz_ids,
            )
        };
        let once = new(&["A Band"], &[], &["1"]);
        for names in [
            &["A Band", "A Band"][..],
            &["A Band; A Band"],
            &["A Band", "a band;A Band"],
        ] {
            assert_eq!(new(names, &[], &["1"]), once);
            assert_eq!(new(names, &[], &["1", "1"]), once);
            assert_eq!(new(names, &[], &[]).key(), new(&["A Band"], &[], &[]).key());
        }
    }

    #[test]
    fn splits_names_only_with_as_many_ids() {
        let people = |name: &str, ids: &[&str]| -> Vec<_> {
            let ids = ids.iter().map(|id| (*id).to_owned()).collect();
            let credit = Credit::new(vec![name.to_owned()], vec![], vec![], ids);
            assert_eq!(credit.display_name(), name);
            let people = credit.people().into_iter();
            people.map(|person| (person.key, person.name)).collect()
        };
        let pair = |key: &str, name: &str| (key.to_owned(), name.to_owned());
        assert_eq!(
            people("A; B", &["1", "2"]),
            [pair("1", "A"), pair("2", "B")]
        );
        assert_eq!(people("Me; Myself", &["1"]), [pair("1", "Me; Myself")]);
        assert_eq!(
            people("Me; Myself", &[]),
            [pair("name:me; myself", "Me; Myself")]
        );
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
    fn finds_members_of_joint_credits() {
        let members = |names: &[&str], artists: &[&str], ids: &[&str]| -> Vec<_> {
            let members = credit(names, artists, ids).members().into_iter();
            members.map(|it| (it.key, it.name)).collect()
        };
        let named = |key: &str, name: &str| (key.to_owned(), Some(name.to_owned()));
        assert_eq!(
            members(&["A & B"], &["A", "B"], &["1", "2"]),
            [named("1", "A"), named("2", "B")]
        );
        assert_eq!(
            members(&["A & B"], &[], &["1", "2"]),
            [("1".to_owned(), None), ("2".to_owned(), None)]
        );
        assert_eq!(
            members(&["A", "B"], &[], &[]),
            [named("name:a", "A"), named("name:b", "B")]
        );
        // One artist, whatever the name looks like.
        assert_eq!(members(&["Me & Myself"], &[], &["1"]), []);
        assert_eq!(members(&["Me & Myself"], &[], &[]), []);
        assert_eq!(members(&["Me", "Myself"], &[], &["1"]), []);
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
