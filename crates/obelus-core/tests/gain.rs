//! Measures one generated sound in every format, and compares the results with what ffmpeg says:
//! `ffmpeg -i FILE -af ebur128=peak=sample -f null -`.

use std::path::{Path, PathBuf};

use obelus_core::gain::{
    GainMode, GainSettings, GainSource, Loudness, Measurement, album_levels, measure_album,
    playback_gain,
};
use obelus_core::library::{Format, Gain};

/// With the loudness and peak according to ffmpeg. The formats differ a little because MP3
/// encoders lower the volume, and that is for the gain to even out.
const SOUNDS: [(&str, Format, f32, f32); 5] = [
    ("chord.flac", Format::Flac, -13.1, -2.6),
    ("chord.mp3", Format::Mp3, -13.6, -2.9),
    ("chord.vorbis.ogg", Format::Vorbis, -13.1, -2.6),
    ("chord.opus", Format::Opus, -13.1, -2.4),
    // The same audio, with a header that tells players to lower it by 6 dB.
    ("chord.quieter.opus", Format::Opus, -19.1, -8.4),
];

fn audio(name: &str) -> String {
    let folder = Path::new(env!("CARGO_MANIFEST_DIR")).join("tests/audio");
    folder.join(name).to_str().unwrap().to_owned()
}

fn measure(name: &str) -> Loudness {
    let measured = measure_album(&[audio(name)]);
    assert_eq!(measured[0].error, None, "{name}");
    measured[0].track.unwrap()
}

fn assert_close(actual: f32, expected: f32, what: &str) {
    assert!(
        (actual - expected).abs() < 0.1,
        "{what}: {actual} instead of {expected}"
    );
}

#[test]
fn agrees_with_ffmpeg() {
    for (name, _, lufs, peak) in SOUNDS {
        let measured = measure(name);
        assert_close(measured.lufs, lufs, name);
        assert_close(20.0 * measured.peak.log10(), peak, name);
    }
}

#[test]
fn every_format_plays_equally_loud() {
    let settings = GainSettings {
        mode: GainMode::Track,
        preamp: 0.0,
        preserve_peaks: false,
    };
    for (name, format, lufs, _) in SOUNDS {
        let song = GainSource {
            format,
            tags: Gain::default(),
            measured: Some(measure_album(&[audio(name)]).remove(0)),
        };
        let gain = playback_gain(album_levels(&[song], false)[0], settings, false);
        assert_close(lufs + gain, -18.0, name);
    }
}

/// ffmpeg reports -15.8 for the mono file, and -12.8 once it is copied to two channels.
#[test]
fn mono_counts_as_played_on_two_speakers() {
    assert_close(measure("chord.mono.opus").lufs, -12.8, "mono");
}

#[test]
fn album_is_measured_as_one_recording() {
    let loud = measure("chord.opus");
    let quiet = measure("chord.quieter.opus");
    let album = measure_album(&[audio("chord.quieter.opus"), audio("chord.opus")]);

    assert_eq!(album[0].track, Some(quiet));
    assert_eq!(album[1].track, Some(loud));
    assert_eq!(album[0].album, album[1].album);
    let together = album[0].album.unwrap();
    assert_eq!(together.peak, loud.peak);
    // The average energy of -13.1 and -19.1 LUFS, which last equally long.
    assert_close(together.lufs, -15.1, "album");
}

#[test]
fn silence_has_the_lowest_loudness() {
    let silence = Loudness {
        lufs: -70.0,
        peak: 0.0,
    };
    for name in ["silence.flac", "silence.mp3", "silence.vorbis.ogg"] {
        assert_eq!(measure(name), silence, "{name}");
    }
}

#[test]
fn unreadable_songs_do_not_spoil_the_album() {
    let folder = tempfile::tempdir().unwrap();
    let broken: PathBuf = folder.path().join("broken.opus");
    std::fs::write(&broken, "not music").unwrap();
    let missing = folder.path().join("missing.flac");

    let measured = measure_album(&[
        broken.to_str().unwrap().to_owned(),
        audio("chord.opus"),
        missing.to_str().unwrap().to_owned(),
    ]);
    let chord = Some(measure("chord.opus"));
    for index in [0, 2] {
        assert_eq!(measured[index].track, None);
        assert_eq!(measured[index].album, chord);
        assert!(measured[index].error.is_some());
    }
    assert_eq!(
        measured[1],
        Measurement {
            track: chord,
            album: chord,
            error: None
        }
    );
    assert_eq!(measure_album(&[]), []);
}

/// Symphonia panics on the header of the first, and needs far too much memory for the second.
#[test]
fn survives_strange_vorbis_headers() {
    let measured = measure_album(&[
        audio("broken.vorbis.ogg"),
        audio("huge-codebook.vorbis.ogg"),
        audio("chord.opus"),
    ]);
    let errors: Vec<_> = measured.iter().map(|it| it.error.as_deref()).collect();
    assert!(errors[0].unwrap().contains("can't cope"), "{errors:?}");
    assert!(errors[1].unwrap().contains("codebooks"), "{errors:?}");
    assert_eq!(measured[2].album, Some(measure("chord.opus")));
}
