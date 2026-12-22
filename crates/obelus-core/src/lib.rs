//! The platform-independent part of Obelus, called from Kotlin through UniFFI.

pub mod gain;
pub mod library;
pub mod lyrics;
pub mod visualizer;

use std::path::PathBuf;

use library::{AlbumFolder, Issue, StoredTag, Track};
use lyrics::Lyrics;

uniffi::setup_scaffolding!();

// Paths reach Kotlin as strings. Those of songs and albums are always valid UTF-8, because
// anything else is reported as outside of any album.
uniffi::custom_type!(PathBuf, String, {
    remote,
    lower: |path| path.to_string_lossy().into_owned(),
    try_lift: |path| Ok(path.into()),
});

#[derive(Debug, uniffi::Error)]
#[uniffi(flat_error)]
pub enum CoreError {
    Failed(String),
}

impl std::fmt::Display for CoreError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        let Self::Failed(reason) = self;
        f.write_str(reason)
    }
}

/// In characters. An album can have hundreds of songs that all disagree.
const MAX_DETAIL: usize = 5000;

/// An [`Issue`], ready to be shown.
#[derive(Debug, uniffi::Record)]
pub struct Finding {
    pub path: PathBuf,
    /// The place of the heading in a report.
    pub rank: u8,
    pub heading: String,
    /// Empty if the heading says it all.
    pub detail: String,
}

impl From<Issue> for Finding {
    fn from(Issue { path, problem }: Issue) -> Self {
        let (rank, heading) = problem.heading();
        Self {
            path,
            rank,
            heading: heading.into_owned(),
            detail: library::cut(&problem.to_string(), MAX_DETAIL).to_owned(),
        }
    }
}

#[derive(Debug, uniffi::Record)]
pub struct FoundAlbums {
    pub albums: Vec<AlbumFolder>,
    pub findings: Vec<Finding>,
}

#[derive(Debug, uniffi::Record)]
pub struct ReadAlbum {
    pub tracks: Vec<Track>,
    pub findings: Vec<Finding>,
}

/// See [`library::find_albums`].
#[uniffi::export]
pub fn find_albums(library: PathBuf) -> Result<FoundAlbums, CoreError> {
    let (albums, issues) =
        library::find_albums(&library).map_err(|e| CoreError::Failed(e.to_string()))?;
    let findings = issues.into_iter().map(Finding::from).collect();
    Ok(FoundAlbums { albums, findings })
}

/// See [`library::read_album`].
#[uniffi::export]
pub fn read_album(folder: &AlbumFolder) -> ReadAlbum {
    let (tracks, issues) = library::read_album(folder);
    let findings = issues.into_iter().map(Finding::from).collect();
    ReadAlbum { tracks, findings }
}

/// What [`read_album`] would return for an album in which nothing can be read, without trying.
#[uniffi::export]
pub fn skip_album(folder: &AlbumFolder, reason: String) -> ReadAlbum {
    let path = folder.path.clone();
    let problem = library::Problem::Unreadable(reason);
    ReadAlbum {
        tracks: Vec::new(),
        findings: vec![Issue { path, problem }.into()],
    }
}

/// See [`library::stored_tags`].
#[uniffi::export]
pub fn stored_tags(song: PathBuf) -> Result<Vec<StoredTag>, CoreError> {
    library::stored_tags(&song).map_err(CoreError::Failed)
}

/// The picture inside a song, still encoded as JPEG, AVIF or whatever else it is.
#[uniffi::export]
pub fn embedded_picture(song: PathBuf) -> Result<Option<Vec<u8>>, CoreError> {
    library::embedded_picture(&song).map_err(CoreError::Failed)
}

/// The lyrics inside a song, or in the `.lrc` file beside it if only that one has times.
#[uniffi::export]
pub fn read_lyrics(song: PathBuf, file: Option<PathBuf>) -> Option<Lyrics> {
    let embedded = library::embedded_lyrics(&song).unwrap_or_default();
    let beside = file.and_then(|file| library::read_text(&file, lyrics::MAX_BYTES).ok());
    lyrics::best_of(embedded.into_iter().chain(beside))
}
