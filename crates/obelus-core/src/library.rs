//! Finds the songs in a music library and reads what is known about them. Never writes to it.
//!
//! Tags always win. The path only fills in what they leave out, and anything doubtful along the
//! way is reported as an [`Issue`] instead of being dropped quietly.

mod layout;
mod tags;
mod text;

use std::collections::{BTreeMap, BTreeSet, HashSet};
use std::path::{Path, PathBuf};
use std::time::Duration;
use std::{fmt, io};

use walkdir::WalkDir;

use layout::Place;

#[derive(Debug)]
pub struct Library {
    pub tracks: Vec<Track>,
    pub issues: Vec<Issue>,
}

#[derive(Debug, Clone, PartialEq)]
pub struct Track {
    pub path: PathBuf,
    pub format: Format,
    pub duration: Duration,
    pub title: String,
    pub artist: Credit,
    pub album_artist: Credit,
    pub album: String,
    /// The release date, as precise as it is known: "2014", "2014-02" or "2014-02-11".
    pub date: String,
    pub original_date: Option<String>,
    pub track: u32,
    pub disc: u32,
    /// As tagged, so one value can still hold several genres: "Alternative Rock, Electronic".
    pub genres: Vec<String>,
    pub gain: Gain,
    pub musicbrainz: MusicBrainz,
    pub embedded_picture: bool,
    pub embedded_lyrics: bool,
    /// The cover file in the album folder, shared by all discs.
    pub cover: Option<PathBuf>,
    /// The `.lrc` file beside the song.
    pub lyrics: Option<PathBuf>,
}

/// The people behind a song or an album. Each list can be empty or have several entries.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct Credit {
    /// As it should be displayed, which can be one entry for several artists: "A feat. B".
    pub names: Vec<String>,
    pub sort_names: Vec<String>,
    /// Each artist by itself.
    pub artists: Vec<String>,
    pub musicbrainz_ids: Vec<String>,
}

#[derive(Debug, Clone, Default, PartialEq, Eq)]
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
    OutsideLayout,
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
    NoCover,
    NoEmbeddedPicture,
}

impl fmt::Display for Problem {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        // Debug formatting makes invisible characters visible in damaged text.
        match self {
            Self::Unreadable(error) => write!(f, "{error}"),
            Self::UnsupportedFormat => write!(f, "not FLAC, MP3, Opus or Vorbis"),
            Self::OutsideLayout => write!(f, "not at Artist/(year) Album/[Disc #/]## - Track"),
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
            Self::InconsistentAlbum { field, values } => write!(f, "{field}: {values:?}"),
            Self::DuplicateTrack { disc, track } => write!(f, "disc {disc}, track {track}"),
            Self::PathMismatch { field, tag, path } => {
                write!(f, "{field}: tag {tag:?}, path {path:?}")
            }
            Self::WrongExtension(format) => write!(f, "contains {format:?}"),
            Self::MissingTag(field) => write!(f, "{field}"),
            Self::NoCover => write!(f, "no cover file"),
            Self::NoEmbeddedPicture => write!(f, "no embedded picture"),
        }
    }
}

/// Reads every song below `root`, whether or not Android would hide it because of `.nomedia`.
///
/// Fails only if `root` itself cannot be opened. `progress` is called with the number of files
/// read so far and the total.
pub fn scan(root: &Path, mut progress: impl FnMut(usize, usize)) -> io::Result<Library> {
    std::fs::read_dir(root)?;

    let mut songs = Vec::new();
    let mut covers = BTreeMap::new();
    let mut lyrics = HashSet::new();
    let mut issues = Vec::new();
    for entry in WalkDir::new(root).follow_links(true).sort_by_file_name() {
        let entry = match entry {
            Ok(entry) => entry,
            Err(error) => {
                issues.push(Issue {
                    path: error.path().unwrap_or(root).to_owned(),
                    problem: Problem::Unreadable(error.to_string()),
                });
                continue;
            }
        };
        if !entry.file_type().is_file() {
            continue;
        }
        let path = entry.into_path();
        let Some(extension) = path.extension().and_then(|e| e.to_str()) else {
            continue;
        };
        match extension.to_ascii_lowercase().as_str() {
            "flac" | "mp3" | "ogg" | "oga" | "opus" => songs.push(path),
            "aac" | "aif" | "aiff" | "alac" | "ape" | "dff" | "dsf" | "m4a" | "m4b" | "mka"
            | "mpc" | "tta" | "wav" | "wma" | "wv" => {
                issues.push(Issue {
                    path,
                    problem: Problem::UnsupportedFormat,
                });
            }
            "lrc" => {
                lyrics.insert(path);
            }
            "avif" | "jpeg" | "jpg" | "png" | "webp" => {
                if let (Some(folder), Some(stem)) = (path.parent(), path.file_stem())
                    && stem.eq_ignore_ascii_case("cover")
                {
                    covers.entry(folder.to_owned()).or_insert(path);
                }
            }
            _ => {}
        }
    }

    let mut albums = BTreeMap::<PathBuf, Vec<Track>>::new();
    let total = songs.len();
    for (index, path) in songs.into_iter().enumerate() {
        progress(index, total);
        let relative = path.strip_prefix(root).expect("walked from the root");
        let Some(place) = layout::parse(relative) else {
            issues.push(Issue {
                path,
                problem: Problem::OutsideLayout,
            });
            continue;
        };
        let folder = root.join(relative.iter().take(2).collect::<PathBuf>());

        let mut problems = Vec::new();
        match tags::read(&path, &place, &mut problems) {
            Ok(mut track) => {
                track.cover = covers.get(&folder).cloned();
                track.lyrics = lyrics.get(&path.with_extension("lrc")).cloned();
                albums.entry(folder).or_default().push(track);
            }
            Err(problem) => problems.push(problem),
        }
        issues.extend(problems.into_iter().map(|problem| Issue {
            path: path.clone(),
            problem,
        }));
    }
    progress(total, total);

    for (folder, tracks) in &albums {
        let mut problems = Vec::new();
        check_album(tracks, &mut problems);
        issues.extend(problems.into_iter().map(|problem| Issue {
            path: folder.clone(),
            problem,
        }));
    }
    Ok(Library {
        tracks: albums.into_values().flatten().collect(),
        issues,
    })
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
        if !seen.insert((disc, track)) {
            problems.push(Problem::DuplicateTrack { disc, track });
        }
    }
    if tracks.iter().all(|track| track.cover.is_none()) {
        problems.push(Problem::NoCover);
    }
}
