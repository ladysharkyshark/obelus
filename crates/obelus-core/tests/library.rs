//! Scans generated libraries. The audio is a fifth of a second of silence in each format.

use std::fs;
use std::path::{Path, PathBuf};
use std::time::Duration;

use lofty::TextEncoding;
use lofty::config::WriteOptions;
use lofty::id3::v2::{
    ExtendedTextFrame, Frame, FrameId, Id3v2Tag, TextInformationFrame, UniqueFileIdentifierFrame,
};
use lofty::ogg::tag::VorbisComments;
use lofty::picture::{MimeType, Picture, PictureType};
use lofty::tag::{ItemKey, Tag, TagExt, TagType};
use obelus_core::library::{
    Format, Library, Problem, StoredField, Track, embedded_lyrics, embedded_picture, find_albums,
    read_text, scan, stored_tags,
};
use tempfile::TempDir;

const FLAC: &[u8] = include_bytes!("audio/silence.flac");
const MP3: &[u8] = include_bytes!("audio/silence.mp3");
const OPUS: &[u8] = include_bytes!("audio/silence.opus");
const VORBIS: &[u8] = include_bytes!("audio/silence.vorbis.ogg");
const ID: &str = "0383dadf-2a4e-4d10-a46a-e9e041da8eb3";
const OTHER_ID: &str = "b10bbbfc-cf9e-42e0-be17-e2c3e1d2600d";

struct Files(TempDir);

impl Files {
    fn new() -> Self {
        Self(TempDir::new().unwrap())
    }

    fn add(&self, path: &str, content: &[u8]) -> PathBuf {
        let path = self.0.path().join(path);
        fs::create_dir_all(path.parent().unwrap()).unwrap();
        fs::write(&path, content).unwrap();
        path
    }

    fn add_vorbis(&self, path: &str, audio: &[u8], tags: &[(&str, &str)]) -> PathBuf {
        let path = self.add(path, audio);
        let mut comments = VorbisComments::new();
        for (key, value) in tags {
            comments.push((*key).to_owned(), (*value).to_owned());
        }
        comments
            .save_to_path(&path, WriteOptions::default())
            .unwrap();
        path
    }

    fn scan(&self) -> Library {
        scan(self.0.path(), |_, _| {}).unwrap()
    }
}

fn problems(library: &Library) -> Vec<&Problem> {
    library.issues.iter().map(|issue| &issue.problem).collect()
}

fn only_track(library: &Library) -> &Track {
    assert_eq!(library.tracks.len(), 1, "{:?}", library.issues);
    &library.tracks[0]
}

fn has(library: &Library, expected: Problem) {
    assert!(
        problems(library).contains(&&expected),
        "{expected:?} not in {:#?}",
        library.issues
    );
}

#[test]
fn reads_opus_in_ogg() {
    let files = Files::new();
    let song = files.add_vorbis(
        "†††/(2014) †††/Disc 2/03 - †his Is a †rick.ogg",
        OPUS,
        &[
            ("TITLE", "†his Is a †rick"),
            ("ARTIST", "Crosses feat. 宇多田ヒカル"),
            ("ARTISTS", "Crosses"),
            ("ARTISTS", "宇多田ヒカル"),
            ("MUSICBRAINZ_ARTISTID", ID),
            ("MUSICBRAINZ_ARTISTID", OTHER_ID),
            ("ALBUMARTIST", "†††"),
            ("ALBUMARTISTSORT", "Crosses"),
            ("MUSICBRAINZ_ALBUMARTISTID", ID),
            ("ALBUM", "†††"),
            ("DATE", "2014-02-11"),
            ("ORIGINALDATE", "2014-02-10"),
            ("TRACKNUMBER", "3"),
            ("DISCNUMBER", "2/2"),
            ("GENRE", "Alternative Rock, Electronic"),
            ("R128_TRACK_GAIN", "-2522"),
            ("MUSICBRAINZ_TRACKID", ID),
            ("MUSICBRAINZ_RELEASETRACKID", OTHER_ID),
            ("MUSICBRAINZ_ALBUMID", ID),
            ("MUSICBRAINZ_RELEASEGROUPID", ID),
            ("RELEASETYPE", "Album"),
            ("RELEASETYPE", "live"),
            ("lyrics", "[00:01.00]La"),
        ],
    );
    let lyrics = files.add(
        "†††/(2014) †††/Disc 2/03 - †his Is a †rick.lrc",
        b"[00:01.00]La",
    );
    let cover = files.add("†††/(2014) †††/cover.avif", b"");
    files.add("†††/(2014) †††/Disc 2/cover.jpg", b"");
    files.add(".nomedia", b"");
    files.add("†††/(2014) †††/.nomedia", b"");

    let library = files.scan();
    assert_eq!(library.issues, []);
    let track = only_track(&library);
    assert_eq!(track.file.path, song);
    assert_eq!(track.format, Format::Opus);
    assert!(
        (150..300).contains(&track.duration.as_millis()),
        "{:?}",
        track.duration
    );
    assert_eq!(track.title, "†his Is a †rick");
    assert_eq!(track.artist.names, ["Crosses feat. 宇多田ヒカル"]);
    assert_eq!(track.artist.artists, ["Crosses", "宇多田ヒカル"]);
    assert_eq!(track.artist.musicbrainz_ids, [ID, OTHER_ID]);
    assert_eq!(track.album_artist.names, ["†††"]);
    assert_eq!(track.album_artist.sort_names, ["Crosses"]);
    assert_eq!(track.album, "†††");
    assert_eq!((track.disc, track.track), (2, 3));
    assert_eq!(track.date, "2014-02-11");
    assert_eq!(track.original_date.as_deref(), Some("2014-02-10"));
    assert_eq!(track.release_types, ["album", "live"]);
    let genres: Vec<_> = track.genres.iter().map(|genre| &genre.name[..]).collect();
    assert_eq!(genres, ["Alternative Rock", "Electronic"]);
    assert_eq!(
        (track.gain.r128_track, track.gain.r128_album),
        (Some(-2522), None)
    );
    assert_eq!(track.musicbrainz.recording.as_deref(), Some(ID));
    assert_eq!(track.musicbrainz.release_track.as_deref(), Some(OTHER_ID));
    assert!(track.embedded_lyrics && !track.embedded_picture);
    assert_eq!(track.file.lyrics, Some(lyrics));
    let (albums, _) = find_albums(files.0.path()).unwrap();
    assert_eq!(albums.len(), 1);
    assert_eq!(albums[0].covers.len(), 1);
    assert_eq!(albums[0].covers[0].path, cover);
    assert_eq!(track.cover_file, Some(cover));
}

#[test]
fn reads_flac_and_mp3_alike() {
    let files = Files::new();
    for (name, audio, kind) in [
        ("01 - Пачка сигарет.flac", FLAC, TagType::VorbisComments),
        ("02 - Пачка сигарет.mp3", MP3, TagType::Id3v2),
    ] {
        let path = files.add(&format!("Кино/(1989) Звезда по имени Солнце/{name}"), audio);
        let mut tag = Tag::new(kind);
        for (key, value) in [
            (ItemKey::TrackTitle, "Пачка сигарет"),
            (ItemKey::TrackArtist, "Кино"),
            (ItemKey::AlbumArtist, "Кино"),
            (ItemKey::AlbumTitle, "Звезда по имени Солнце"),
            (ItemKey::RecordingDate, "1989-08-29"),
            (ItemKey::TrackNumber, &name[1..2]),
            (ItemKey::DiscNumber, "1"),
            (ItemKey::Genre, "Post-Punk"),
            (ItemKey::ReplayGainTrackGain, "-9.85 dB"),
            (ItemKey::ReplayGainTrackPeak, "0.988"),
            (ItemKey::ReplayGainAlbumGain, "+1.50 dB"),
            (ItemKey::MusicBrainzReleaseType, "single; remix"),
            (ItemKey::MusicBrainzRecordingId, ID),
            (ItemKey::MusicBrainzTrackId, ID),
            (ItemKey::MusicBrainzReleaseId, ID),
            (ItemKey::MusicBrainzReleaseGroupId, ID),
            (ItemKey::MusicBrainzArtistId, ID),
            (ItemKey::MusicBrainzReleaseArtistId, ID),
        ] {
            assert!(tag.insert_text(key, value.to_owned()), "{key:?}");
        }
        tag.push_picture(
            Picture::unchecked(vec![0; 64])
                .pic_type(PictureType::CoverFront)
                .mime_type(MimeType::Png)
                .build(),
        );
        tag.save_to_path(&path, WriteOptions::default()).unwrap();
    }
    files.add("Кино/(1989) Звезда по имени Солнце/Cover.JPG", b"");

    let library = files.scan();
    assert_eq!(library.issues, []);
    assert_eq!(library.tracks.len(), 2);
    let [flac, mp3] = &library.tracks[..] else {
        unreachable!()
    };
    assert_eq!((flac.format, mp3.format), (Format::Flac, Format::Mp3));
    for track in [flac, mp3] {
        assert_eq!(track.title, "Пачка сигарет");
        assert_eq!(track.album_artist.names, ["Кино"]);
        assert_eq!(track.album_artist.musicbrainz_ids, [ID]);
        assert_eq!(track.musicbrainz.recording.as_deref(), Some(ID));
        assert_eq!(track.date, "1989-08-29");
        assert_eq!(track.release_types, ["single", "remix"]);
        assert_eq!(track.gain.track, Some(-9.85));
        assert_eq!(track.gain.track_peak, Some(0.988));
        assert_eq!(track.gain.album, Some(1.5));
        assert!(track.embedded_picture);
    }
}

/// The parts of a PNG file that tell its size.
fn png(side: u32) -> Vec<u8> {
    let side = side.to_be_bytes();
    [b"\x89PNG\r\n\x1a\n\0\0\0\rIHDR", &side[..], &side[..]].concat()
}

#[test]
fn prefers_the_cover_with_the_most_pixels() {
    let files = Files::new();
    let folder = "Artist/(2001) Album";
    let song = files.add(&format!("{folder}/01 - Song.flac"), FLAC);
    let cover_file = || only_track(&files.scan()).cover_file.clone();
    assert_eq!(cover_file(), None);

    let mut tag = Tag::new(TagType::VorbisComments);
    let picture = Picture::unchecked(png(600)).pic_type(PictureType::CoverFront);
    tag.push_picture(picture.mime_type(MimeType::Png).build());
    tag.save_to_path(&song, WriteOptions::default()).unwrap();
    assert_eq!(cover_file(), None);
    let jpg = files.add(&format!("{folder}/cover.jpg"), b"damaged");
    assert_eq!(cover_file(), None);
    fs::write(&jpg, png(600)).unwrap();
    assert_eq!(cover_file(), None);
    // Its format counts, not its name.
    fs::write(&jpg, png(601)).unwrap();
    assert_eq!(cover_file(), Some(jpg.clone()));
    // The real thing, 640 pixels wide and high.
    let avif = files.add(
        &format!("{folder}/cover.avif"),
        include_bytes!("images/640.avif"),
    );
    assert_eq!(cover_file(), Some(avif));
    fs::write(&jpg, png(1000)).unwrap();
    assert_eq!(cover_file(), Some(jpg));
}

#[test]
fn path_fills_in_missing_tags() {
    let files = Files::new();
    let path = "椎名林檎/(2000) 勝訴ストリップ/Disc 2/07 - 本能";
    files.add(&format!("{path}.flac"), FLAC);
    files.add(&format!("{path}.mp3"), MP3);
    files.add(&format!("{path}.opus"), OPUS);

    let library = files.scan();
    assert_eq!(library.tracks.len(), 3);
    for track in &library.tracks {
        assert_eq!(track.title, "本能");
        assert_eq!(track.album, "勝訴ストリップ");
        assert_eq!(track.album_artist.names, ["椎名林檎"]);
        assert_eq!(track.artist.names, ["椎名林檎"]);
        assert_eq!(track.date, "2000");
        assert_eq!((track.disc, track.track), (2, 7));
    }
    has(&library, Problem::MissingTag("title"));
    has(&library, Problem::MissingTag("album artist"));
    has(&library, Problem::DuplicateTrack { disc: 2, track: 7 });
    has(&library, Problem::NoArtwork);
}

#[test]
fn accepts_any_file_and_disc_name() {
    let files = Files::new();
    files.add("Artist/(2001) Album/CD1/01. First.ogg", OPUS);
    files.add("Artist/(2001) Album/Digital Media 02/Second.ogg", OPUS);
    let tags = [("TRACKNUMBER", "7"), ("DISCNUMBER", "3")];
    files.add_vorbis("Artist/(2001) Album/Bonus/Third.ogg", OPUS, &tags);
    files.add("Artist/Undated/Song.ogg", OPUS);

    let library = files.scan();
    let mut found: Vec<_> = library
        .tracks
        .iter()
        .map(|t| (&t.album[..], &t.date[..], t.disc, t.track, &t.title[..]))
        .collect();
    found.sort_unstable();
    assert_eq!(
        found,
        [
            ("Album", "2001", 1, 1, "First"),
            ("Album", "2001", 2, 0, "Second"),
            ("Album", "2001", 3, 7, "Third"),
            ("Undated", "", 1, 0, "Song"),
        ]
    );
    assert_eq!(find_albums(files.0.path()).unwrap().0.len(), 2);
}

#[test]
fn tags_win_over_the_path() {
    let files = Files::new();
    let path = "AC_DC/(1980) Back in Black/02 - Shoot to Thrill.ogg";
    files.add_vorbis(
        path,
        VORBIS,
        &[
            ("ALBUMARTIST", "AC/DC"),
            ("ALBUM", "Back In Black"),
            ("TITLE", "Hells Bells"),
            ("TRACKNUMBER", "1"),
            ("DATE", "2003"),
            ("ORIGINALDATE", "1980-07-25"),
        ],
    );
    let library = files.scan();
    let track = only_track(&library);
    assert_eq!(track.format, Format::Vorbis);
    assert_eq!(track.album_artist.names, ["AC/DC"]);
    assert_eq!((track.title.as_str(), track.track), ("Hells Bells", 1));
    // Replaced characters and a different edition's year are no reason to complain.
    let mismatches: Vec<_> = problems(&library)
        .into_iter()
        .filter_map(|problem| match problem {
            Problem::PathMismatch { field, .. } => Some(*field),
            _ => None,
        })
        .collect();
    assert_eq!(mismatches, ["title", "track number"]);
}

#[test]
fn repeated_artist_tags_are_one_artist() {
    let files = Files::new();
    let id = ("MUSICBRAINZ_ALBUMARTISTID", ID);
    for (album, tags) in [
        ("Once", &[("ALBUMARTIST", "A Band"), id][..]),
        (
            "Two tags",
            &[("ALBUMARTIST", "A Band"), ("ALBUM ARTIST", "A Band"), id],
        ),
        (
            "Two values",
            &[("ALBUMARTIST", "A Band"), ("ALBUMARTIST", "A Band"), id, id],
        ),
        ("One text", &[("ALBUMARTIST", "A Band; A Band"), id]),
    ] {
        let mut tags = tags.to_vec();
        tags.extend([("ARTIST", "A Band"), ("ARTIST", "A Band")]);
        files.add_vorbis(&format!("A Band/(2001) {album}/01 - Song.ogg"), OPUS, &tags);
    }
    let library = files.scan();
    assert_eq!(library.tracks.len(), 4);
    for track in &library.tracks {
        assert_eq!(track.album_artist.display_name(), "A Band");
        assert_eq!(track.album_artist.key(), ID);
        assert_eq!(track.artist.display_name(), "A Band");
        assert_eq!(track.artist.people().len(), 1);
    }
}

#[test]
fn similar_paths_are_no_mismatch() {
    for (title, name) in [
        ("Hunter (feat. Someone)", "01. Hunter"),
        ("99 Problems", "99 Problems"),
        ("Déjà Vu / Why?", "01 - Deja Vu _ Why_"),
        ("Rock & Roll", "01 - Rock and Roll"),
        ("???", "01 - ___"),
    ] {
        let files = Files::new();
        let path = format!("Artist/(2001) Album/{name}.ogg");
        files.add_vorbis(&path, OPUS, &[("TITLE", title), ("TRACKNUMBER", "1")]);
        let library = files.scan();
        let title_mismatch =
            |p: &&Problem| matches!(p, Problem::PathMismatch { field: "title", .. });
        assert_eq!(problems(&library).into_iter().find(title_mismatch), None);
        assert_eq!(only_track(&library).title, title);
    }
}

#[test]
fn lists_what_it_skips() {
    let files = Files::new();
    files.add("Loose.mp3", MP3);
    files.add("Artist/No album.flac", FLAC);
    files.add("Artist/(2001) Album/.trashed-1700000000-05 - Song.mp3", MP3);
    files.add("Artist/(2001) Album/01 - Song.m4a", b"");
    files.add("Artist/(2001) Album/02 - Empty.ogg", b"");
    files.add("Artist/(2001) Album/03 - Text.mp3", b"This is not music.");
    files.add("Artist/(2001) Album/04 - Cut off.flac", &FLAC[..20]);
    files.add("Artist/(2001) Album/notes.txt", b"");

    let library = files.scan();
    assert_eq!(library.tracks, []);
    let skipped = |problem: fn(&Problem) -> bool| -> Vec<_> {
        library
            .issues
            .iter()
            .filter(|issue| problem(&issue.problem))
            .map(|issue| issue.path.file_name().unwrap().to_str().unwrap())
            .collect()
    };
    assert_eq!(
        skipped(|p| *p == Problem::OutsideAlbum),
        ["No album.flac", "Loose.mp3"]
    );
    assert_eq!(
        skipped(|p| *p == Problem::UnsupportedFormat),
        ["01 - Song.m4a"]
    );
    assert_eq!(
        skipped(|p| matches!(p, Problem::Unreadable(_))),
        ["02 - Empty.ogg", "03 - Text.mp3", "04 - Cut off.flac"]
    );
    assert_eq!(library.issues.len(), 6);

    assert!(scan(Path::new("/does/not/exist"), |_, _| {}).is_err());
}

#[test]
fn trusts_content_over_extension() {
    let files = Files::new();
    files.add("Artist/(2001) Album/01 - Song.mp3", FLAC);
    let library = files.scan();
    assert_eq!(only_track(&library).format, Format::Flac);
    has(&library, Problem::WrongExtension(Format::Flac));
}

#[test]
fn repairs_mislabeled_id3_text() {
    let files = Files::new();
    let path = files.add("†††/(2014) †††/01 - Song.mp3", MP3);
    // Lofty writes Latin-1 frames byte for byte, so this stores 86 86 86 and E2 80 A0.
    let mut tag = Id3v2Tag::new();
    for (id, value) in [
        ("TPE2", "\u{86}\u{86}\u{86}"),
        ("TALB", "â\u{80}\u{a0}â\u{80}\u{a0}â\u{80}\u{a0}"),
    ] {
        let id = FrameId::new(id).unwrap();
        tag.insert(Frame::Text(TextInformationFrame::new(
            id,
            TextEncoding::Latin1,
            value,
        )));
    }
    tag.insert(Frame::UserText(ExtendedTextFrame::new(
        TextEncoding::Latin1,
        "MusicBrainz Artist Id",
        format!("{ID}/{OTHER_ID}"),
    )));
    tag.insert(Frame::UniqueFileIdentifier(UniqueFileIdentifierFrame::new(
        "http://musicbrainz.org",
        b"not an id".as_slice(),
    )));
    tag.save_to_path(&path, WriteOptions::default()).unwrap();
    let bytes = fs::read(&path).unwrap();
    assert!(bytes.windows(4).any(|b| b == [0, 0x86, 0x86, 0x86]));

    let library = files.scan();
    let track = only_track(&library);
    assert_eq!(track.album_artist.names, ["†††"]);
    assert_eq!(track.album, "†††");
    assert_eq!(track.artist.musicbrainz_ids, [ID, OTHER_ID]);
    assert_eq!(track.musicbrainz.recording, None);
    let repaired = |p: &&&Problem| matches!(p, Problem::RepairedText { .. });
    assert_eq!(problems(&library).iter().filter(repaired).count(), 2);
    has(
        &library,
        Problem::InvalidValue {
            field: "recording ID",
            value: "not".to_owned(),
        },
    );
}

#[test]
fn reports_undecodable_text() {
    let files = Files::new();
    let path = files.add_vorbis(
        "Björk/(1997) Homogenic/01 - Hunter.flac",
        FLAC,
        &[("ALBUMARTIST", "Bjork")],
    );
    // Turn the tag into Latin-1, which Vorbis comments do not allow.
    let mut bytes = fs::read(&path).unwrap();
    let at = bytes.windows(5).position(|b| b == b"Bjork").unwrap();
    bytes[at + 2] = 0xf6;
    fs::write(&path, bytes).unwrap();

    let library = files.scan();
    assert_eq!(only_track(&library).album_artist.names, ["Björk"]);
    assert!(
        problems(&library)
            .iter()
            .any(|p| matches!(p, Problem::DamagedTags(_)))
    );
}

/// Texts over 2 MB can't be read from Android's database any more, and long lists fill the memory.
#[test]
fn shortens_endless_tags() {
    let files = Files::new();
    let title = "†".repeat(5000);
    let numbers: Vec<_> = (0..500).map(|n| n.to_string()).collect();
    let ids = "x ".repeat(5000);
    let mut tags = vec![("TITLE", &title[..]), ("MUSICBRAINZ_ARTISTID", &ids)];
    tags.extend(numbers.iter().map(|n| ("ARTISTS", &n[..])));
    let song = files.add_vorbis("A/(2001) B/01 - C.opus", OPUS, &tags);

    let library = files.scan();
    let track = only_track(&library);
    assert_eq!(track.title, "†".repeat(1000));
    assert_eq!(track.artist.artists.len(), 50);
    for field in ["title", "artist", "artist ID"] {
        has(&library, Problem::TooLong(field));
    }
    assert!(library.issues.len() < 100, "{}", library.issues.len());

    let stored = stored_tags(&song).unwrap();
    assert_eq!(stored[0].fields[0].value, title);
    let long = "x".repeat(50_000);
    let song = files.add_vorbis("long.opus", OPUS, &[("LYRICS", &long)]);
    let stored = stored_tags(&song).unwrap();
    assert_eq!(stored[0].fields[0].value.chars().count(), 20_001);
}

#[test]
fn ignores_impossible_durations() {
    // One sample per second, in the header, and very many of them, on the last page.
    let mut audio = VORBIS.to_vec();
    audio[40..44].copy_from_slice(&1_u32.to_le_bytes());
    let last = audio.windows(4).rposition(|w| w == b"OggS").unwrap();
    audio[last + 6..last + 14].copy_from_slice(&18_000_000_000_000_000_u64.to_le_bytes());
    let files = Files::new();
    files.add("A/(2001) B/01 - C.ogg", &audio);

    let library = files.scan();
    assert_eq!(only_track(&library).duration, Duration::ZERO);
    let unbelievable = |problem: &&Problem| matches!(problem, Problem::InvalidValue { field, .. } if *field == "duration");
    assert!(problems(&library).iter().any(unbelievable));
}

/// Unpacking them could take any amount of memory, so the library for tags is built without that.
#[test]
fn leaves_compressed_frames_alone() {
    let size = |n: usize| [21, 14, 7, 0].map(|shift| (n >> shift & 127) as u8);
    let compressed = b"x\x01\x01\x07\x00\xf8\xffx\x00hello\x09v\x02\x8d"; // "x\0hello"
    let mut frames = b"TIT2\0\0\0\x02\0\0\x03C".to_vec();
    frames.extend(b"PRIV");
    frames.extend(size(compressed.len() + 4));
    frames.extend([0, 0b1001]); // Compressed, and with its size before it.
    frames.extend(size(7));
    frames.extend(compressed);
    let mut song = b"ID3\x04\0\0".to_vec();
    song.extend(size(frames.len()));
    song.extend(frames);
    song.extend(MP3);
    let files = Files::new();
    files.add("A/(2001) B/01 - Song.mp3", &song);

    let library = files.scan();
    // From the path, because Lofty then gives up on the whole tag.
    assert_eq!(only_track(&library).title, "Song");
    let unreadable = |problem: &&Problem| matches!(problem, Problem::UnreadableTags(_));
    assert!(problems(&library).iter().any(unreadable));
}

#[test]
fn compares_the_tracks_of_an_album() {
    let files = Files::new();
    for (track, artist) in [("01", "Artist"), ("02", "Artist feat. Guest")] {
        files.add_vorbis(
            &format!("Artist/(2001) Album/{track} - Song.ogg"),
            OPUS,
            &[("ALBUMARTIST", artist), ("ALBUM", "Album")],
        );
    }
    has(
        &files.scan(),
        Problem::InconsistentAlbum {
            field: "album artist",
            values: vec!["Artist".to_owned(), "Artist feat. Guest".to_owned()],
        },
    );
}

#[test]
fn never_changes_the_library() {
    let files = Files::new();
    let path = files.add("Artist/(2001) Album/01 - Song.mp3", MP3);
    let mut permissions = fs::metadata(&path).unwrap().permissions();
    permissions.set_readonly(true);
    fs::set_permissions(&path, permissions).unwrap();
    let before = fs::metadata(&path).unwrap().modified().unwrap();
    assert_eq!(files.scan().tracks.len(), 1);
    assert_eq!(fs::read(&path).unwrap(), MP3);
    assert_eq!(fs::metadata(&path).unwrap().modified().unwrap(), before);
    assert_eq!(fs::read_dir(path.parent().unwrap()).unwrap().count(), 1);
}

#[test]
fn fingerprints_notice_every_change() {
    let files = Files::new();
    let fingerprints = || -> Vec<_> {
        let (albums, _) = find_albums(files.0.path()).unwrap();
        albums.iter().map(|album| album.fingerprint).collect()
    };
    files.add("Artist/(2001) A/01 - Song.mp3", MP3);
    files.add("Artist/(2002) B/01 - Song.mp3", MP3);
    let mut before = fingerprints();
    assert_eq!(before, fingerprints());

    let mut changes_only_a = |what: &str| {
        let after = fingerprints();
        assert_ne!(before[0], after[0], "{what}");
        assert_eq!(before[1], after[1], "{what}");
        before = after;
    };
    files.add("Artist/(2001) A/cover.avif", b"");
    changes_only_a("new cover");
    files.add("Artist/(2001) A/cover.avif", b"larger");
    changes_only_a("changed cover");
    files.add("Artist/(2001) A/01 - Song.lrc", b"");
    changes_only_a("new lyrics");
    let song = files.add("Artist/(2001) A/02 - Song.mp3", MP3);
    changes_only_a("new song");
    files.add_vorbis("Artist/(2001) A/02 - Song.mp3", FLAC, &[("TITLE", "New")]);
    changes_only_a("changed song");
    fs::remove_file(song).unwrap();
    changes_only_a("removed song");
}

#[test]
fn extracts_pictures_and_lyrics() {
    let files = Files::new();
    let song = files.add_vorbis("song.ogg", OPUS, &[("lyrics", "[00:01.00]†")]);
    assert_eq!(embedded_picture(&song), Ok(None));
    assert_eq!(embedded_lyrics(&song).unwrap(), ["[00:01.00]†"]);

    let mut tag = Tag::new(TagType::VorbisComments);
    for (kind, data) in [
        (PictureType::CoverBack, b"back"),
        (PictureType::CoverFront, b"frnt"),
    ] {
        let picture = Picture::unchecked(data.to_vec())
            .pic_type(kind)
            .mime_type(MimeType::Jpeg)
            .build();
        tag.push_picture(picture);
    }
    tag.save_to_path(&song, WriteOptions::default()).unwrap();
    assert_eq!(embedded_picture(&song), Ok(Some(b"frnt".to_vec())));
    assert!(embedded_picture(&files.add("not-audio.mp3", b"text")).is_err());
}

#[test]
fn stored_tags_are_untouched() {
    let files = Files::new();
    let comments = [
        ("Artist", "A Band"),
        ("ARTIST", "A Band\u{a0}"),
        ("ALBUMARTIST", " A Band"),
        ("TRACKNUMBER", "1/12"),
        ("MADE_UP", "霧"),
    ];
    let vorbis: &[(&str, &str, Vec<&str>)] = &[
        ("Artist", "A Band", vec![]),
        ("ARTIST", "A Band\u{a0}", vec!["U+00A0"]),
        ("ALBUMARTIST", " A Band", vec!["U+0020"]),
        ("TRACKNUMBER", "1/12", vec![]),
        ("MADE_UP", "霧", vec![]),
    ];
    for (name, audio) in [("a.opus", OPUS), ("b.ogg", VORBIS), ("c.flac", FLAC)] {
        let song = files.add_vorbis(name, audio, &comments);
        let tags = stored_tags(&song).unwrap();
        assert_eq!(tags.len(), 1);
        assert_eq!(tags[0].kind, "Vorbis comments");
        assert_eq!(shown(&tags[0].fields), vorbis, "{name}");
    }

    let song = files.add("d.mp3", MP3);
    let mut tag = Id3v2Tag::new();
    tag.insert(Frame::Text(TextInformationFrame::new(
        FrameId::new("TPE1").unwrap(),
        TextEncoding::UTF8,
        "One\0Two",
    )));
    tag.insert(Frame::UserText(ExtendedTextFrame::new(
        TextEncoding::UTF8,
        "MusicBrainz Artist Id",
        ID,
    )));
    tag.save_to_path(&song, WriteOptions::default()).unwrap();
    let mut other = Tag::new(TagType::Ape);
    other.insert_text(ItemKey::TrackArtist, "Three".to_owned());
    other.save_to_path(&song, WriteOptions::default()).unwrap();
    let tags = stored_tags(&song).unwrap();
    let kinds: Vec<_> = tags.iter().map(|tag| &tag.kind[..]).collect();
    assert_eq!(kinds, ["ID3v2.4", "APE"]);
    let id3: &[(&str, &str, Vec<&str>)] = &[
        ("TPE1", "One", vec![]),
        ("TPE1", "Two", vec![]),
        ("TXXX:MusicBrainz Artist Id", ID, vec![]),
    ];
    assert_eq!(shown(&tags[0].fields), id3);
    assert_eq!(tags[1].fields[0].value, "Three");

    assert_eq!(stored_tags(&files.add("e.mp3", MP3)), Ok(vec![]));
    assert!(stored_tags(&files.add("f.mp3", b"nothing")).is_err());
}

fn shown(fields: &[StoredField]) -> Vec<(&str, &str, Vec<&str>)> {
    let fields = fields.iter();
    fields
        .map(|it| {
            let invisible = it.invisible.iter().map(String::as_str).collect();
            (&it.name[..], &it.value[..], invisible)
        })
        .collect()
}

#[test]
fn reads_text_files_in_any_encoding() {
    let files = Files::new();
    let utf16: Vec<u8> = "\u{feff}宇多田"
        .encode_utf16()
        .flat_map(u16::to_le_bytes)
        .collect();
    for (bytes, expected) in [
        ("†††".as_bytes(), "†††"),
        (&utf16, "宇多田"),
        (b"d\xe9j\xe0 vu", "déjà vu"),
    ] {
        let file = files.add("a.lrc", bytes);
        assert_eq!(read_text(&file, 1000).unwrap(), expected);
    }
}

/// Reissues have a newer date than the album.
#[test]
fn reads_the_original_date_of_reissues() {
    let files = Files::new();
    for (name, tags) in [
        ("01 - Date", &[("ORIGINALDATE", "1980-07-25")][..]),
        ("02 - Year", &[("ORIGINALYEAR", "1980")]),
        // Picard writes both, in any order.
        (
            "03 - Both",
            &[("ORIGINALYEAR", "1980"), ("ORIGINALDATE", "1980-07-25")],
        ),
    ] {
        let tags = [&[("DATE", "2003-02-18")], tags].concat();
        files.add_vorbis(&format!("AC_DC/Back in Black/{name}.ogg"), OPUS, &tags);
        files.add_vorbis(&format!("AC_DC/Back in Black/{name}.flac"), FLAC, &tags);
    }
    for (name, is_old_version) in [("04 - ID3v2.4", false), ("05 - ID3v2.3", true)] {
        let path = files.add(&format!("AC_DC/Back in Black/{name}.mp3"), MP3);
        let mut tag = Tag::new(TagType::Id3v2);
        tag.insert_text(ItemKey::RecordingDate, "2003-02-18".to_owned());
        tag.insert_text(ItemKey::OriginalReleaseDate, "1980-07-25".to_owned());
        let options = WriteOptions::default().use_id3v23(is_old_version);
        tag.save_to_path(&path, options).unwrap();
    }

    let library = files.scan();
    let dates: Vec<_> = library
        .tracks
        .iter()
        .map(|track| (track.track, track.original_date.as_deref().unwrap_or("")))
        .collect();
    let day = "1980-07-25";
    assert_eq!(
        dates,
        [
            (1, day),
            (1, day),
            (2, "1980"),
            (2, "1980"),
            (3, day),
            (3, day),
            (4, day),
            // It only has a field for the year.
            (5, "1980"),
        ]
    );
    assert!(library.tracks.iter().all(|t| t.date == "2003-02-18"));
}

/// Picard puts several values into one frame.
#[test]
fn reads_every_release_type_of_an_mp3() {
    let files = Files::new();
    let path = files.add("Artist/Song/01 - Song.mp3", MP3);
    let mut tag = Id3v2Tag::new();
    tag.insert(Frame::UserText(ExtendedTextFrame::new(
        TextEncoding::UTF8,
        "MusicBrainz Album Type",
        "single\0remix",
    )));
    tag.save_to_path(&path, WriteOptions::default()).unwrap();
    assert_eq!(only_track(&files.scan()).release_types, ["single", "remix"]);
}
