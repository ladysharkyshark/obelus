//! Reads one audio file and combines its tags with its place in the library.

use std::fs::File;
use std::io::{BufReader, Seek};
use std::path::Path;
use std::str::FromStr;
use std::time::Duration;

use lofty::config::{ParseOptions, ParsingMode};
use lofty::error::FileParseError;
use lofty::file::{AudioFile, FileType, TaggedFile, TaggedFileExt};
use lofty::picture::{Picture, PictureType};
use lofty::probe::Probe;
use lofty::tag::{ItemKey, Tag, TagType};
use unicode_normalization::UnicodeNormalization;

use super::text::{self, Text};
use super::{Credit, Format, Gain, Genre, MusicBrainz, Place, Problem, SongFile, Track, pixels};

/// In characters. Much longer texts can't be read from the database, and take long to draw.
const MAX_LENGTH: usize = 1000;
/// Of one field.
const MAX_VALUES: usize = 50;
/// More than this comes from a damaged file.
const MAX_DURATION: Duration = Duration::from_secs(7 * 24 * 60 * 60);

const LYRICS: [ItemKey; 2] = [ItemKey::Lyrics, ItemKey::UnsyncLyrics];

/// `cover` is the largest cover file of the album, and how many pixels it has.
pub(super) fn read(
    song: &SongFile,
    place: &Place<'_>,
    cover: Option<(&Path, u64)>,
    problems: &mut Vec<Problem>,
) -> Result<Track, Problem> {
    let path = &song.path;
    let unreadable = |error: &dyn std::error::Error| Problem::Unreadable(describe(error));

    let mut file = BufReader::new(File::open(path).map_err(|e| unreadable(&e))?);
    // By content, because an .ogg file can hold Opus or Vorbis.
    let file_type = Probe::new(&mut file)
        .guess_file_type()
        .map_err(|e| unreadable(&e))?
        .file_type()
        .ok_or_else(|| Problem::Unreadable("not recognizable as audio".to_owned()))?;
    let (format, extensions): (_, &[_]) = match file_type {
        FileType::Flac => (Format::Flac, &["flac"]),
        FileType::Mpeg => (Format::Mp3, &["mp3"]),
        FileType::Opus => (Format::Opus, &["opus", "ogg", "oga"]),
        FileType::Vorbis => (Format::Vorbis, &["ogg", "oga"]),
        _ => return Err(Problem::UnsupportedFormat),
    };
    if !path
        .extension()
        .is_some_and(|e| extensions.iter().any(|x| e.eq_ignore_ascii_case(x)))
    {
        problems.push(Problem::WrongExtension(format));
    }

    let mut parse = |options: ParseOptions| -> Result<TaggedFile, FileParseError> {
        file.rewind()?;
        Probe::with_file_type(&mut file, file_type)
            .options(options)
            .read()
    };
    let parsed = match parse(ParseOptions::new()) {
        Ok(parsed) => parsed,
        Err(error) => {
            let parsed = parse(ParseOptions::new().read_tags(false)).map_err(|e| unreadable(&e))?;
            problems.push(Problem::UnreadableTags(describe(&error)));
            parsed
        }
    };
    // Lofty quietly leaves out what it cannot decode, unless it is told to be strict.
    if parsed.first_tag().is_some()
        && let Err(error) = parse(
            ParseOptions::new()
                .parsing_mode(ParsingMode::Strict)
                .read_properties(false)
                .read_cover_art(false),
        )
    {
        problems.push(Problem::DamagedTags(describe(&error)));
    }

    let no_tag = Tag::new(TagType::VorbisComments);
    let tag = parsed
        .primary_tag()
        .or_else(|| parsed.first_tag())
        .unwrap_or(&no_tag);
    let mut fields = Fields { tag, problems };

    let mut artist = fields.credit(
        "artist",
        [
            ItemKey::TrackArtist,
            ItemKey::TrackArtistSortOrder,
            ItemKey::TrackArtists,
            ItemKey::MusicBrainzArtistId,
        ],
    );
    let mut album_artist = fields.credit(
        "album artist",
        [
            ItemKey::AlbumArtist,
            ItemKey::AlbumArtistSortOrder,
            ItemKey::AlbumArtists,
            ItemKey::MusicBrainzReleaseArtistId,
        ],
    );
    if album_artist.names.is_empty() {
        fields.missing("album artist");
        album_artist.names.push(place.artist.to_owned());
    } else {
        fields.compare("album artist", &album_artist.names.join("; "), place.artist);
    }
    if artist.names.is_empty() {
        fields.missing("artist");
        artist.names.clone_from(&album_artist.names);
    }

    let title = fields.text("title", ItemKey::TrackTitle);
    if let Some(title) = &title
        && !alike(title, place.name)
    {
        fields.compare("title", title, place.title);
    }
    let title = title.unwrap_or_else(|| {
        fields.missing("title");
        place.title.to_owned()
    });
    let album = fields.text("album", ItemKey::AlbumTitle);
    if let Some(album) = &album {
        fields.compare("album", album, place.album);
    }
    let album = album.unwrap_or_else(|| {
        fields.missing("album");
        place.album.to_owned()
    });
    // Picard writes the year by itself as well, so the longest one says the most.
    let original_date = fields
        .texts("original date", ItemKey::OriginalReleaseDate)
        .into_iter()
        .max_by_key(String::len);
    let date = [ItemKey::RecordingDate, ItemKey::Year, ItemKey::ReleaseDate]
        .into_iter()
        .find_map(|key| fields.text("date", key));
    if let (Some(date), Some(year)) = (&date, place.year)
        && !original_date.as_ref().is_some_and(|d| d.starts_with(year))
    {
        fields.compare("year", date, year);
    }
    let date = date.unwrap_or_else(|| {
        fields.missing("date");
        place.year.unwrap_or_default().to_owned()
    });

    // ID3v2.3 has no lists, so Picard joins the values.
    let release_types: Vec<_> = fields
        .texts("release type", ItemKey::MusicBrainzReleaseType)
        .iter()
        .flat_map(|types| types.split(['/', ';']))
        .map(|it| it.trim().to_lowercase())
        .filter(|it| !it.is_empty())
        .take(MAX_VALUES)
        .collect();
    if release_types.is_empty() {
        fields.missing("release type");
    }

    let track = fields.number("track number", ItemKey::TrackNumber, place.track);
    if track.is_none() {
        fields.missing("track number");
    }
    // Most albums have one disc, so nobody misses its number.
    let disc = fields.number("disc number", ItemKey::DiscNumber, place.disc);
    let mut genres = Genre::split(&fields.texts("genre", ItemKey::Genre));
    genres.truncate(MAX_VALUES);
    if genres.is_empty() {
        fields.missing("genre");
    }

    let gain = Gain {
        track: fields.gain("track gain", ItemKey::ReplayGainTrackGain),
        track_peak: fields.gain("track peak", ItemKey::ReplayGainTrackPeak),
        album: fields.gain("album gain", ItemKey::ReplayGainAlbumGain),
        album_peak: fields.gain("album peak", ItemKey::ReplayGainAlbumPeak),
        r128_track: fields.parse("R128 track gain", ItemKey::R128TrackGain),
        r128_album: fields.parse("R128 album gain", ItemKey::R128AlbumGain),
    };
    let musicbrainz = MusicBrainz {
        recording: fields.id("recording ID", ItemKey::MusicBrainzRecordingId),
        release_track: fields.id("release track ID", ItemKey::MusicBrainzTrackId),
        release: fields.id("release ID", ItemKey::MusicBrainzReleaseId),
        release_group: fields.id("release group ID", ItemKey::MusicBrainzReleaseGroupId),
    };
    // Favorites and history refer to this one. The artist's keeps their albums together.
    if musicbrainz.release_track.is_none() {
        fields.missing("MusicBrainz release track ID");
    }
    if album_artist.musicbrainz_ids.is_empty() {
        fields.missing("MusicBrainz album artist ID");
    }

    let mut duration = parsed.properties().duration();
    if duration > MAX_DURATION {
        fields.problems.push(Problem::InvalidValue {
            field: "duration",
            value: format!("{} s", duration.as_secs()),
        });
        duration = Duration::ZERO;
    }

    let picture = front_cover(tag);
    let cover_file = cover.filter(|(_, cover_pixels)| {
        picture.is_none_or(|it| *cover_pixels > pixels(|| imagesize::blob_size(it.data())))
    });

    Ok(Track {
        file: song.clone(),
        format,
        duration,
        title,
        artist,
        album_artist,
        album,
        date,
        original_date,
        release_types,
        track: track.or(place.track).unwrap_or_default(),
        disc: disc.or(place.disc).unwrap_or(1),
        genres,
        gain,
        musicbrainz,
        embedded_picture: picture.is_some(),
        cover_file: cover_file.map(|(path, _)| path.to_owned()),
        embedded_lyrics: LYRICS
            .into_iter()
            .flat_map(|key| tag.get_strings(key))
            .any(|lyrics| !lyrics.trim().is_empty()),
    })
}

/// Reads fields from a tag, and notes what is wrong with them.
struct Fields<'a> {
    tag: &'a Tag,
    problems: &'a mut Vec<Problem>,
}

impl Fields<'_> {
    fn missing(&mut self, field: &'static str) {
        self.problems.push(Problem::MissingTag(field));
    }

    /// All values that are not blank, with damaged text repaired where that is safe.
    fn texts(&mut self, field: &'static str, key: ItemKey) -> Vec<String> {
        let mut values = Vec::new();
        let mut is_too_long = false;
        for (index, value) in self.tag.get_strings(key).enumerate() {
            if index == MAX_VALUES {
                is_too_long = true;
                break;
            }
            let start = text::cut(value, MAX_LENGTH);
            is_too_long |= start.len() < value.len();
            let mut value = start.to_owned();
            match text::check(&value) {
                Text::Fine => {}
                Text::Repaired {
                    text: repaired,
                    encoding,
                } => {
                    self.problems.push(Problem::RepairedText {
                        field,
                        text: value,
                        repaired: repaired.clone(),
                        encoding,
                    });
                    value = repaired;
                }
                Text::Suspicious { guess } => {
                    let text = value.clone();
                    self.problems
                        .push(Problem::SuspiciousText { field, text, guess });
                }
            }
            let value = value.trim();
            if !value.is_empty() {
                values.push(value.to_owned());
            }
        }
        if is_too_long {
            self.problems.push(Problem::TooLong(field));
        }
        values
    }

    fn text(&mut self, field: &'static str, key: ItemKey) -> Option<String> {
        self.texts(field, key).into_iter().next()
    }

    fn credit(&mut self, field: &'static str, [name, sort, artists, id]: [ItemKey; 4]) -> Credit {
        let id_field = if name == ItemKey::AlbumArtist {
            "album artist ID"
        } else {
            "artist ID"
        };
        Credit::new(
            self.texts(field, name),
            self.texts(field, sort),
            self.texts(field, artists),
            self.ids(id_field, id),
        )
    }

    fn parse<T: FromStr>(&mut self, field: &'static str, key: ItemKey) -> Option<T> {
        let value = self.text(field, key)?;
        let parsed = value.parse().ok();
        if parsed.is_none() {
            self.problems.push(Problem::InvalidValue { field, value });
        }
        parsed
    }

    fn number(&mut self, field: &'static str, key: ItemKey, path: Option<u32>) -> Option<u32> {
        let number = self.parse::<u32>(field, key);
        if let (Some(tag), Some(path)) = (number, path)
            && tag != path
        {
            self.problems.push(Problem::PathMismatch {
                field,
                tag: tag.to_string(),
                path: path.to_string(),
            });
        }
        number
    }

    /// A number with an optional unit: "-9.85 dB".
    fn gain(&mut self, field: &'static str, key: ItemKey) -> Option<f32> {
        let value = self.text(field, key)?;
        let number = value.trim_end_matches(|c: char| c.is_ascii_alphabetic() || c == ' ');
        let gain = number.parse().ok().filter(|gain: &f32| gain.is_finite());
        if gain.is_none() {
            self.problems.push(Problem::InvalidValue { field, value });
        }
        gain
    }

    fn id(&mut self, field: &'static str, key: ItemKey) -> Option<String> {
        self.ids(field, key).into_iter().next()
    }

    fn ids(&mut self, field: &'static str, key: ItemKey) -> Vec<String> {
        let mut ids = Vec::new();
        for value in self.texts(field, key) {
            // ID3v2.3 has no lists, so taggers join the values with one of these.
            for id in value
                .split(['/', ';', ',', ' '])
                .filter(|id| !id.is_empty())
                .take(MAX_VALUES)
            {
                if id.len() == 36 && id.bytes().all(|b| b.is_ascii_hexdigit() || b == b'-') {
                    ids.push(id.to_ascii_lowercase());
                } else {
                    self.problems.push(Problem::InvalidValue {
                        field,
                        value: id.to_owned(),
                    });
                }
            }
        }
        ids
    }

    fn compare(&mut self, field: &'static str, tag: &str, path: &str) {
        if !alike(tag, path) {
            let (tag, path) = (tag.to_owned(), path.to_owned());
            self.problems
                .push(Problem::PathMismatch { field, tag, path });
        }
    }
}

/// Whether a path could have been made from this tag. File names cannot hold every character, and
/// are often shortened, so one only has to contain the letters and digits of the other.
fn alike(tag: &str, path: &str) -> bool {
    let letters = |text: &str| -> String {
        // Decomposed, accents are separate and drop out.
        text.replace('&', "and")
            .nfkd()
            .filter(|c| c.is_alphanumeric())
            .flat_map(char::to_lowercase)
            .collect()
    };
    let (tag, path) = (letters(tag), letters(path));
    // "†††" and "Crosses" have nothing in common, but "___" can stand for "???".
    if tag.is_empty() || path.is_empty() {
        return tag == path;
    }
    tag.contains(&path) || path.contains(&tag)
}

/// The error with its causes, which is where Lofty keeps the useful part.
pub(super) fn describe(error: &dyn std::error::Error) -> String {
    let mut description = error.to_string();
    let mut source = error.source();
    while let Some(error) = source {
        description = format!("{description}: {error}");
        source = error.source();
    }
    description
}

/// The front cover, or else the first picture there is.
fn front_cover(tag: &Tag) -> Option<&Picture> {
    tag.get_picture_type(PictureType::CoverFront)
        .or_else(|| tag.pictures().first())
}

/// The picture that [`read`] has compared with the cover file.
pub fn embedded_picture(song: &Path) -> Result<Option<Vec<u8>>, String> {
    let tag = read_tag(song, ParseOptions::new())?;
    Ok(tag.and_then(|tag| Some(front_cover(&tag)?.data().to_vec())))
}

pub fn embedded_lyrics(song: &Path) -> Result<Vec<String>, String> {
    let tag = read_tag(song, ParseOptions::new().read_cover_art(false))?;
    Ok(tag.map_or_else(Vec::new, |tag| {
        let texts = LYRICS.into_iter().flat_map(|key| tag.get_strings(key));
        texts.map(repair).collect()
    }))
}

fn read_tag(song: &Path, mut options: ParseOptions) -> Result<Option<Tag>, String> {
    options.read_properties(false);
    let probe = || -> Result<TaggedFile, Box<dyn std::error::Error>> {
        let file = BufReader::new(File::open(song)?);
        Ok(Probe::new(file)
            .guess_file_type()?
            .options(options)
            .read()?)
    };
    let mut file = probe().map_err(|error| describe(&*error))?;
    let kind = file.primary_tag().or_else(|| file.first_tag());
    let kind = kind.map(Tag::tag_type);
    Ok(kind.and_then(|kind| file.remove(kind)))
}

/// The text, with its encoding repaired where that is safe.
fn repair(text: &str) -> String {
    match text::check(text) {
        Text::Repaired { text, .. } => text,
        Text::Fine | Text::Suspicious { .. } => text.to_owned(),
    }
}
