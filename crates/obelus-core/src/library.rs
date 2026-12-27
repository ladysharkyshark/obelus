//! Finds the songs in a music library and reads what is known about them. Never writes to it.
//!
//! Tags always win. The path only fills in what they leave out, and anything doubtful along the
//! way is reported as an [`Issue`] instead of being dropped quietly.
//!
//! A scan has two steps: [`find_albums`] only lists files, which is fast, and [`read_album`] opens
//! them. The app compares fingerprints in between, to read only the albums that changed.

mod genres;
mod layout;
mod names;
mod stored;
mod tags;
mod text;

use std::borrow::Cow;
use std::cmp::Reverse;
use std::collections::{BTreeMap, BTreeSet, HashSet};
use std::hash::{DefaultHasher, Hash, Hasher};
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::path::{Path, PathBuf};
use std::time::{Duration, UNIX_EPOCH};
use std::{fmt, io};

use imagesize::{ImageResult, ImageSize};
use walkdir::{Metadata, WalkDir};

use layout::Place;
pub use names::{Genre, Person};
pub use stored::{StoredField, StoredTag, stored_tags};
pub use tags::{embedded_lyrics, embedded_picture};
pub(crate) use text::cut;
pub use text::read as read_text;

/// Part of every fingerprint. Raise it when songs should be read again, because this code now
/// understands them differently.
const SCANNER_VERSION: u32 = 7;

/// The files of one album, which have not been opened yet.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct AlbumFolder {
    pub path: PathBuf,
    pub songs: Vec<SongFile>,
    /// More than one if there are several formats, such as `cover.avif` and `cover.jpg`.
    pub covers: Vec<CoverFile>,
    /// Differs when any file of the album was added, removed or changed.
    pub fingerprint: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Hash, uniffi::Record)]
pub struct CoverFile {
    pub path: PathBuf,
    pub size: u64,
    /// In milliseconds since 1970.
    pub modified: u64,
}

#[derive(Debug, Clone, PartialEq, Eq, Hash, uniffi::Record)]
pub struct SongFile {
    pub path: PathBuf,
    pub size: u64,
    /// In milliseconds since 1970.
    pub modified: u64,
    /// The `.lrc` file beside the song.
    pub lyrics: Option<PathBuf>,
}

#[derive(Debug)]
pub struct Library {
    pub tracks: Vec<Track>,
    pub issues: Vec<Issue>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct Track {
    pub file: SongFile,
    pub format: Format,
    pub duration: Duration,
    pub title: String,
    pub artist: Credit,
    pub album_artist: Credit,
    pub album: String,
    /// The release date, as precise as it is known: "2014", "2014-02" or "2014-02-11".
    /// Empty if it is unknown.
    pub date: String,
    pub original_date: Option<String>,
    /// What MusicBrainz calls the release, in lowercase: "album", "single" or "ep", and more such as
    /// "live". Empty if it is unknown.
    pub release_types: Vec<String>,
    /// Zero if it is unknown.
    pub track: u32,
    pub disc: u32,
    pub genres: Vec<Genre>,
    pub gain: Gain,
    pub musicbrainz: MusicBrainz,
    pub embedded_picture: bool,
    /// The cover file of the album, if it is the one to show: it has more pixels than the embedded
    /// picture, or there is none.
    pub cover_file: Option<PathBuf>,
    pub embedded_lyrics: bool,
}

/// The people behind a song or an album. Each list can be empty or have several entries.
#[derive(Debug, Clone, Default, PartialEq, Eq, uniffi::Record)]
pub struct Credit {
    /// As it should be displayed, which can be one entry for several artists: "A feat. B".
    pub names: Vec<String>,
    pub sort_names: Vec<String>,
    /// Each artist by itself.
    pub artists: Vec<String>,
    pub musicbrainz_ids: Vec<String>,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, uniffi::Record)]
pub struct MusicBrainz {
    pub recording: Option<String>,
    pub release_track: Option<String>,
    pub release: Option<String>,
    pub release_group: Option<String>,
}

/// Loudness tags exactly as found in the file.
#[derive(Debug, Clone, Default, PartialEq, uniffi::Record)]
pub struct Gain {
    /// In dB, like the album gain.
    pub track: Option<f32>,
    pub track_peak: Option<f32>,
    pub album: Option<f32>,
    pub album_peak: Option<f32>,
    /// In 1/256 dB. Opus only, and not to be trusted: opusenc copies ReplayGain values into this
    /// tag without adjusting them to its different reference level.
    pub r128_track: Option<i16>,
    pub r128_album: Option<i16>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, uniffi::Enum)]
pub enum Format {
    Flac,
    Mp3,
    Opus,
    Vorbis,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Issue {
    /// The song, or the folder when the whole album is affected.
    pub path: PathBuf,
    pub problem: Problem,
}

/// Ordered from "this song is missing from the library" to "nice to know".
#[derive(Debug, Clone, PartialEq, Eq, PartialOrd, Ord)]
pub enum Problem {
    Unreadable(String),
    UnsupportedFormat,
    OutsideAlbum,
    /// The audio is fine, but the tags could not be read at all.
    UnreadableTags(String),
    /// The tags break their format's rules, so some fields may have been lost.
    DamagedTags(String),
    SuspiciousText {
        field: &'static str,
        text: String,
        guess: Option<String>,
    },
    RepairedText {
        field: &'static str,
        text: String,
        repaired: String,
        encoding: &'static str,
    },
    InvalidValue {
        field: &'static str,
        value: String,
    },
    /// Longer than any real tag, or with more values. Only the beginning is used.
    TooLong(&'static str),
    /// Tracks in one album folder disagree about the album.
    InconsistentAlbum {
        field: &'static str,
        values: Vec<String>,
    },
    DuplicateTrack {
        disc: u32,
        track: u32,
    },
    PathMismatch {
        field: &'static str,
        tag: String,
        path: String,
    },
    WrongExtension(Format),
    MissingTag(&'static str),
    /// Neither inside the song nor beside it.
    NoArtwork,
}

impl Problem {
    /// A heading for all problems of this kind, after its place in a report.
    pub fn heading(&self) -> (u8, Cow<'static, str>) {
        let (rank, heading) = match self {
            Self::Unreadable(_) => (0, "Skipped: unreadable"),
            Self::UnsupportedFormat => (1, "Skipped: not FLAC, MP3, Opus or Vorbis"),
            Self::OutsideAlbum => (2, "Skipped: not inside an artist and an album folder"),
            Self::UnreadableTags(_) => (3, "Tags unreadable, using the path instead"),
            Self::DamagedTags(_) => (4, "Tags damaged, some fields may be lost"),
            Self::SuspiciousText { .. } => (5, "Text that looks wrong, left as it is"),
            Self::RepairedText { .. } => (6, "Text in the wrong encoding, repaired by Obelus"),
            Self::InvalidValue { .. } => (7, "Values that make no sense, ignored"),
            Self::TooLong(_) => (8, "Tags that are far too long, shortened by Obelus"),
            Self::InconsistentAlbum { .. } => (9, "Albums whose tracks disagree"),
            Self::DuplicateTrack { .. } => (10, "Several tracks with the same number"),
            Self::PathMismatch { field, .. } => {
                return (11, format!("Path has a different {field}, tags win").into());
            }
            Self::WrongExtension(_) => (12, "Misleading file extension"),
            Self::MissingTag(field) => return (13, format!("No {field} in the tags").into()),
            Self::NoArtwork => (14, "No artwork"),
        };
        (rank, heading.into())
    }
}

/// The details below the heading. Empty if that says it all.
impl fmt::Display for Problem {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        // Debug formatting makes invisible characters visible in damaged text.
        match self {
            Self::Unreadable(error) => write!(f, "{error}"),
            Self::UnsupportedFormat
            | Self::OutsideAlbum
            | Self::MissingTag(_)
            | Self::NoArtwork => Ok(()),
            Self::UnreadableTags(error) | Self::DamagedTags(error) => write!(f, "{error}"),
            Self::SuspiciousText {
                field,
                text,
                guess: Some(guess),
            } => {
                write!(f, "{field}: {text:?}, maybe meant as {guess:?}")
            }
            Self::SuspiciousText {
                field,
                text,
                guess: None,
            } => write!(f, "{field}: {text:?}"),
            Self::RepairedText {
                field,
                text,
                repaired,
                encoding,
            } => {
                write!(f, "{field}: {text:?} read as {repaired:?} ({encoding})")
            }
            Self::InvalidValue { field, value } => write!(f, "{field}: {value:?}"),
            Self::TooLong(field) => write!(f, "{field}"),
            Self::InconsistentAlbum { field, values } => write!(f, "{field}: {values:?}"),
            Self::DuplicateTrack { disc, track } => write!(f, "disc {disc}, track {track}"),
            Self::PathMismatch { tag, path, .. } => write!(f, "tag {tag:?}, path {path:?}"),
            Self::WrongExtension(format) => write!(f, "contains {format:?}"),
        }
    }
}

/// Lists every album below `root`, whether or not Android would hide it because of `.nomedia`,
/// and what had to be skipped. Fails only if `root` itself cannot be opened.
pub fn find_albums(root: &Path) -> io::Result<(Vec<AlbumFolder>, Vec<Issue>)> {
    std::fs::read_dir(root)?;

    let mut songs = Vec::new();
    let mut covers = BTreeMap::<PathBuf, Vec<CoverFile>>::new();
    let mut lyrics = HashSet::new();
    let mut issues = Vec::new();
    let mut skip = |path: &Path, problem| {
        let path = path.to_owned();
        issues.push(Issue { path, problem });
    };
    for entry in WalkDir::new(root).follow_links(true).sort_by_file_name() {
        let entry = match entry {
            Ok(entry) => entry,
            Err(error) => {
                let problem = Problem::Unreadable(error.to_string());
                skip(error.path().unwrap_or(root), problem);
                continue;
            }
        };
        if !entry.file_type().is_file() {
            continue;
        }
        let path = entry.path();
        // Android's trash and unfinished downloads.
        let name = entry.file_name().as_encoded_bytes();
        if name.starts_with(b".trashed-") || name.starts_with(b".pending-") {
            continue;
        }
        let Some(extension) = path.extension().and_then(|e| e.to_str()) else {
            continue;
        };
        match extension.to_ascii_lowercase().as_str() {
            "flac" | "mp3" | "ogg" | "oga" | "opus" => match entry.metadata() {
                Ok(metadata) => songs.push(SongFile {
                    path: entry.into_path(),
                    size: metadata.len(),
                    modified: modified(&metadata),
                    lyrics: None,
                }),
                Err(error) => skip(path, Problem::Unreadable(error.to_string())),
            },
            "aac" | "aif" | "aiff" | "alac" | "ape" | "dff" | "dsf" | "m4a" | "m4b" | "mka"
            | "mpc" | "tta" | "wav" | "wma" | "wv" => skip(path, Problem::UnsupportedFormat),
            "lrc" => {
                lyrics.insert(entry.into_path());
            }
            "avif" | "jpeg" | "jpg" | "png" | "webp" => {
                if let (Some(folder), Some(stem)) = (path.parent(), path.file_stem())
                    && stem.eq_ignore_ascii_case("cover")
                {
                    match entry.metadata() {
                        Ok(metadata) => {
                            covers
                                .entry(folder.to_owned())
                                .or_default()
                                .push(CoverFile {
                                    path: path.to_owned(),
                                    size: metadata.len(),
                                    modified: modified(&metadata),
                                })
                        }
                        Err(error) => skip(path, Problem::Unreadable(error.to_string())),
                    }
                }
            }
            _ => {}
        }
    }

    let mut albums = BTreeMap::<PathBuf, Vec<SongFile>>::new();
    for mut song in songs {
        let relative = song.path.strip_prefix(root).expect("walked from the root");
        if layout::parse(relative).is_none() {
            skip(&song.path, Problem::OutsideAlbum);
            continue;
        }
        let folder = root.join(relative.iter().take(2).collect::<PathBuf>());
        song.lyrics = lyrics.take(&song.path.with_extension("lrc"));
        albums.entry(folder).or_default().push(song);
    }
    let albums = albums.into_iter().map(|(path, songs)| {
        let covers = covers.remove(&path).unwrap_or_default();
        let mut hasher = DefaultHasher::new();
        (SCANNER_VERSION, &songs, &covers).hash(&mut hasher);
        AlbumFolder {
            path,
            songs,
            covers,
            fingerprint: hasher.finish().cast_signed(),
        }
    });
    Ok((albums.collect(), issues))
}

/// In milliseconds since 1970.
fn modified(metadata: &Metadata) -> u64 {
    metadata
        .modified()
        .ok()
        .and_then(|time| time.duration_since(UNIX_EPOCH).ok())
        .map_or(0, |time| time.as_millis() as u64)
}

/// How many pixels a picture has, or zero if that can't be told. Whatever is wrong with the picture,
/// the song can still be played.
fn pixels(measure: impl FnOnce() -> ImageResult<ImageSize>) -> u64 {
    match catch_unwind(AssertUnwindSafe(measure)) {
        Ok(Ok(size)) => size.width as u64 * size.height as u64,
        _ => 0,
    }
}

/// Reads the songs of an album. Songs that cannot be played are left out and reported.
pub fn read_album(folder: &AlbumFolder) -> (Vec<Track>, Vec<Issue>) {
    // The library, above the artist folder.
    let root = folder.path.ancestors().nth(2).unwrap_or(&folder.path);
    // The first one if several are the largest.
    let cover = folder
        .covers
        .iter()
        .map(|cover| (&*cover.path, pixels(|| imagesize::size(&cover.path))))
        .min_by_key(|(_, pixels)| Reverse(*pixels));
    let mut tracks = Vec::new();
    let mut issues = Vec::new();
    for song in &folder.songs {
        let mut problems = Vec::new();
        match song.path.strip_prefix(root).ok().and_then(layout::parse) {
            Some(place) => {
                // One song that a library can't cope with must not keep the others from being read.
                let read = AssertUnwindSafe(|| tags::read(song, &place, cover, &mut problems));
                match catch_unwind(read) {
                    Ok(Ok(track)) => tracks.push(track),
                    Ok(Err(problem)) => problems.push(problem),
                    Err(_) => {
                        problems.push(Problem::Unreadable("Obelus can't cope with it".into()))
                    }
                }
            }
            None => problems.push(Problem::OutsideAlbum),
        }
        issues.extend(problems.into_iter().map(|problem| Issue {
            path: song.path.clone(),
            problem,
        }));
    }

    let mut problems = Vec::new();
    check_album(&tracks, &mut problems);
    if folder.covers.is_empty() {
        let without: Vec<_> = tracks.iter().filter(|t| !t.embedded_picture).collect();
        if !tracks.is_empty() && without.len() == tracks.len() {
            problems.push(Problem::NoArtwork);
        } else {
            issues.extend(without.into_iter().map(|track| Issue {
                path: track.file.path.clone(),
                problem: Problem::NoArtwork,
            }));
        }
    }
    issues.extend(problems.into_iter().map(|problem| Issue {
        path: folder.path.clone(),
        problem,
    }));
    (tracks, issues)
}

/// Reads the whole library at once. `progress` is called with the number of albums read so far
/// and the total.
pub fn scan(root: &Path, mut progress: impl FnMut(usize, usize)) -> io::Result<Library> {
    let (albums, mut issues) = find_albums(root)?;
    let mut tracks = Vec::new();
    for (index, album) in albums.iter().enumerate() {
        progress(index, albums.len());
        let (album_tracks, album_issues) = read_album(album);
        tracks.extend(album_tracks);
        issues.extend(album_issues);
    }
    progress(albums.len(), albums.len());
    Ok(Library { tracks, issues })
}

/// Looks for problems that only show when the tracks of an album are compared.
fn check_album(tracks: &[Track], problems: &mut Vec<Problem>) {
    let mut check = |field, value: fn(&Track) -> String| {
        let values: BTreeSet<_> = tracks.iter().map(value).collect();
        if values.len() > 1 {
            let values = values.into_iter().collect();
            problems.push(Problem::InconsistentAlbum { field, values });
        }
    };
    check("album", |track| track.album.clone());
    check("album artist", |track| track.album_artist.names.join("; "));
    check("release ID", |track| {
        track.musicbrainz.release.clone().unwrap_or_default()
    });

    let mut seen = HashSet::new();
    for &Track { disc, track, .. } in tracks {
        if track != 0 && !seen.insert((disc, track)) {
            problems.push(Problem::DuplicateTrack { disc, track });
        }
    }
}
