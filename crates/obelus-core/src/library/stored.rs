//! Lists the tags of a song exactly as they are in the file, so that a person can tell mistakes in
//! the file from mistakes of this app. Nothing here is cleaned up, merged or repaired. Only what
//! Lofty cannot decode is missing, and the scan reports that as damaged.

use std::fs::File;
use std::io::{BufReader, Seek};
use std::path::Path;

use lofty::config::ParseOptions;
use lofty::file::{AudioFile, FileType};
use lofty::flac::FlacFile;
use lofty::id3::v1::{GENRES, Id3v1Tag};
use lofty::id3::v2::{Frame, Id3v2Tag, Id3v2Version};
use lofty::mpeg::MpegFile;
use lofty::ogg::OggPictureStorage;
use lofty::ogg::OpusFile;
use lofty::ogg::VorbisFile;
use lofty::ogg::tag::VorbisComments;
use lofty::picture::Picture;
use lofty::probe::Probe;
use lofty::tag::ItemValue;

/// In characters. Enough for lyrics, but not so much that showing it takes long.
const MAX_LENGTH: usize = 20_000;

/// All tags of one kind. A file can have several, such as an MP3 with both ID3v2 and APE.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct StoredTag {
    /// "Vorbis comments", "ID3v2.4" and so on.
    pub kind: String,
    /// In the order of the file, with repeated fields.
    pub fields: Vec<StoredField>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct StoredField {
    pub name: String,
    /// A description if it is not text: "PNG, 12345 bytes". Only the beginning if it is very long.
    pub value: String,
    /// The characters in the value that can't be seen, but make it different from one that looks
    /// the same: "U+00A0". Line breaks and tabs don't count.
    pub invisible: Vec<String>,
}

impl StoredField {
    fn new(name: impl Into<String>, value: impl Into<String>) -> Self {
        let mut value = value.into();
        let shown = super::cut(&value, MAX_LENGTH).len();
        if shown < value.len() {
            value.truncate(shown);
            value.push('…');
        }
        Self {
            name: name.into(),
            invisible: invisible(&value),
            value,
        }
    }

    fn picture(name: &str, picture: &Picture) -> Self {
        let mime = picture.mime_type().map_or("unknown type", |m| m.as_str());
        let size = picture.data().len();
        Self::new(name, format!("{mime}, {size} bytes"))
    }
}

/// The tags of a song. Obelus only uses the first of them.
pub fn stored_tags(song: &Path) -> Result<Vec<StoredTag>, String> {
    read(song).map_err(|error| super::tags::describe(&*error))
}

fn read(song: &Path) -> Result<Vec<StoredTag>, Box<dyn std::error::Error>> {
    let mut file = BufReader::new(File::open(song)?);
    let file_type = Probe::new(&mut file).guess_file_type()?.file_type();
    file.rewind()?;
    let options = ParseOptions::new()
        .read_properties(false)
        .implicit_conversions(false);
    Ok(match file_type {
        Some(FileType::Opus) => {
            let song = OpusFile::read_from(&mut file, options)?;
            vec![vorbis(Some(song.vorbis_comments()), &[])]
        }
        Some(FileType::Vorbis) => {
            let song = VorbisFile::read_from(&mut file, options)?;
            vec![vorbis(Some(song.vorbis_comments()), &[])]
        }
        Some(FileType::Flac) => {
            let song = FlacFile::read_from(&mut file, options)?;
            let pictures: Vec<_> = song.pictures().iter().map(|(it, _)| it).collect();
            let comments = song.vorbis_comments();
            let has_comments = comments.is_some() || !pictures.is_empty();
            let comments = has_comments.then(|| vorbis(comments, &pictures));
            comments
                .into_iter()
                .chain(song.id3v2().map(id3v2))
                .collect()
        }
        Some(FileType::Mpeg) => {
            let song = MpegFile::read_from(&mut file, options)?;
            let ape = song.ape().map(|tag| StoredTag {
                kind: "APE".to_owned(),
                fields: tag
                    .into_iter()
                    .flat_map(|item| fields(item.key(), &text(item.value())))
                    .collect(),
            });
            // The order in which Lofty looks for a tag to use.
            let tags = [song.id3v2().map(id3v2), song.id3v1().map(id3v1), ape];
            tags.into_iter().flatten().collect()
        }
        _ => return Err("not a supported format".into()),
    })
}

fn vorbis(comments: Option<&VorbisComments>, pictures: &[&Picture]) -> StoredTag {
    let items = comments.into_iter().flat_map(VorbisComments::items);
    let inside = comments.into_iter().flat_map(|it| it.pictures());
    let pictures = inside.map(|(it, _)| it).chain(pictures.iter().copied());
    StoredTag {
        kind: "Vorbis comments".to_owned(),
        fields: items
            .map(|(name, value)| StoredField::new(name, value))
            .chain(pictures.map(|it| StoredField::picture("METADATA_BLOCK_PICTURE", it)))
            .collect(),
    }
}

fn id3v2(tag: &Id3v2Tag) -> StoredTag {
    let version = match tag.original_version() {
        Id3v2Version::V2 => "2",
        Id3v2Version::V3 => "3",
        Id3v2Version::V4 => "4",
    };
    StoredTag {
        kind: format!("ID3v2.{version}"),
        fields: tag.into_iter().flat_map(frame).collect(),
    }
}

fn frame(frame: &Frame<'_>) -> Vec<StoredField> {
    let id = frame.id_str();
    // Most frames with a description are a field of their own: "TXXX:ALBUMARTISTS".
    let named = |description: &str| match description {
        "" => id.to_owned(),
        _ => format!("{id}:{description}"),
    };
    let bytes = |data: &[u8]| match str::from_utf8(data) {
        Ok(text) if !text.contains(char::is_control) => text.to_owned(),
        _ => format!("{} bytes", data.len()),
    };
    match frame {
        Frame::Text(it) => fields(id, &it.value),
        Frame::UserText(it) => fields(&named(&it.description), &it.content),
        Frame::Comment(it) => fields(&named(&it.description), &it.content),
        Frame::UnsynchronizedText(it) => fields(&named(&it.description), &it.content),
        Frame::Url(it) => fields(id, it.url()),
        Frame::UserUrl(it) => fields(&named(&it.description), &it.content),
        Frame::Timestamp(it) => fields(id, &it.timestamp.to_string()),
        Frame::KeyValue(it) => {
            let pairs = it.key_value_pairs.iter();
            pairs
                .map(|(key, value)| StoredField::new(named(key), &**value))
                .collect()
        }
        Frame::UniqueFileIdentifier(it) => fields(&named(&it.owner), &bytes(&it.identifier)),
        Frame::Private(it) => fields(&named(&it.owner), &bytes(&it.private_data)),
        Frame::Popularimeter(it) => {
            let value = format!("rating {}, played {} times", it.rating, it.counter);
            fields(&named(&it.email), &value)
        }
        Frame::Picture(it) => vec![StoredField::picture(id, &it.picture)],
        Frame::Binary(it) => fields(id, &format!("{} bytes", it.data.len())),
        _ => fields(id, "not text"),
    }
}

fn id3v1(tag: &Id3v1Tag) -> StoredTag {
    let genre = tag.genre.map(|genre| {
        let name = GENRES.get(usize::from(genre)).copied();
        name.map_or_else(|| genre.to_string(), str::to_owned)
    });
    let fields = [
        ("Title", tag.title.clone()),
        ("Artist", tag.artist.clone()),
        ("Album", tag.album.clone()),
        ("Year", tag.year.map(|year| year.to_string())),
        ("Comment", tag.comment.clone()),
        ("Track", tag.track_number.map(|track| track.to_string())),
        ("Genre", genre),
    ];
    StoredTag {
        kind: "ID3v1".to_owned(),
        fields: fields
            .into_iter()
            .filter_map(|(name, value)| Some(StoredField::new(name, value?)))
            .collect(),
    }
}

fn text(value: &ItemValue) -> String {
    match value {
        ItemValue::Text(text) | ItemValue::Locator(text) => text.clone(),
        ItemValue::Binary(data) => format!("{} bytes", data.len()),
    }
}

/// ID3v2.4 and APE put several values into one field, with a zero between them.
fn fields(name: &str, values: &str) -> Vec<StoredField> {
    let values = values.split('\0');
    values.map(|value| StoredField::new(name, value)).collect()
}

fn invisible(value: &str) -> Vec<String> {
    let edges = !value.contains('\n') && value != value.trim_matches(' ');
    let mut found: Vec<_> = value
        .chars()
        .filter(|&c| match c {
            '\n' | '\r' | '\t' => false,
            // Only noticeable between words. In lyrics, the ends of lines don't matter.
            ' ' => edges,
            // Soft hyphens, zero-width characters and marks for the direction of the text.
            '\u{ad}' | '\u{200b}'..='\u{200f}' | '\u{202a}'..='\u{202e}' => true,
            '\u{2060}'..='\u{2069}' | '\u{feff}' => true,
            _ => c.is_whitespace() || c.is_control(),
        })
        .collect();
    found.sort_unstable();
    found.dedup();
    found
        .into_iter()
        .map(|c| format!("U+{:04X}", u32::from(c)))
        .collect()
}
