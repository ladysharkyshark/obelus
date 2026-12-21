//! ReplayGain: decides how much louder or quieter each song should be played.
//!
//! The levels of a song come from its tags where those can be trusted, and otherwise from
//! [`measure_album`]. The files themselves are never changed.

mod measure;

use crate::library::{Format, Gain};

pub use measure::measure_album;

/// ReplayGain 2.0 brings everything to this loudness.
const TARGET_LUFS: f32 = -18.0;

/// Used while nothing is known about a song. Typical for modern music, so that an unmeasured song
/// doesn't stand out as much too loud.
const UNKNOWN_GAIN: f32 = -8.0;

/// Near-silent songs would otherwise be turned up until only their noise is left.
const MAX_BOOST: f32 = 15.0;

#[derive(Debug, Clone, Copy, PartialEq, uniffi::Record)]
pub struct Loudness {
    /// Integrated loudness after EBU R128. Silence is -70, the quietest that the standard counts.
    pub lufs: f32,
    /// The highest sample, where 1 is full scale.
    pub peak: f32,
}

/// What [`measure_album`] found out about one song.
#[derive(Debug, Clone, Default, PartialEq, uniffi::Record)]
pub struct Measurement {
    pub track: Option<Loudness>,
    /// The same for all songs that were measured together.
    pub album: Option<Loudness>,
    /// Why the song has no loudness of its own.
    pub error: Option<String>,
}

#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct GainSource {
    pub format: Format,
    pub tags: Gain,
    pub measured: Option<Measurement>,
}

#[derive(Debug, Clone, Copy, PartialEq, uniffi::Record)]
pub struct Level {
    /// The change in dB that brings the music to the target loudness.
    pub gain: f32,
    pub peak: f32,
}

#[derive(Debug, Clone, Copy, Default, PartialEq, uniffi::Record)]
pub struct Levels {
    pub track: Option<Level>,
    pub album: Option<Level>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum GainMode {
    Off,
    /// Every song is equally loud.
    Track,
    /// Every album is equally loud, and quiet songs on it stay quiet.
    Album,
    /// Album gain while songs of one album play in a row, track gain otherwise.
    Automatic,
}

#[derive(Debug, Clone, Copy, PartialEq, uniffi::Record)]
pub struct GainSettings {
    pub mode: GainMode,
    /// Added to every gain, in dB.
    pub preamp: f32,
    /// Turn a song down further rather than let the limiter touch its peaks.
    pub preserve_peaks: bool,
}

/// Whether these songs, which must be a whole album, have to go through [`measure_album`].
#[uniffi::export]
pub fn needs_measuring(album: &[GainSource], ignore_tags: bool) -> bool {
    !trust_tags(album, ignore_tags) && album.iter().any(|song| song.measured.is_none())
}

/// The levels of each song, in the same order. The songs must be a whole album.
#[uniffi::export]
pub fn album_levels(album: &[GainSource], ignore_tags: bool) -> Vec<Levels> {
    let trust_tags = trust_tags(album, ignore_tags);
    album
        .iter()
        .map(|song| match &song.measured {
            Some(measured) if !trust_tags => Levels {
                track: measured.track.map(measured_level),
                album: measured.album.map(measured_level),
            },
            _ => tagged_levels(song),
        })
        .collect()
}

/// The change in dB to play a song with. `in_album` says whether the song before or after it in
/// the queue is from the same album.
#[uniffi::export]
pub fn playback_gain(levels: Levels, settings: GainSettings, in_album: bool) -> f32 {
    let Levels { track, album } = levels;
    let level = match settings.mode {
        GainMode::Off => return 0.0,
        GainMode::Album => album.or(track),
        GainMode::Automatic if in_album => album.or(track),
        GainMode::Track | GainMode::Automatic => track.or(album),
    };
    let Level { gain, peak } = level.unwrap_or(Level {
        gain: UNKNOWN_GAIN,
        peak: 1.0,
    });
    let gain = gain.min(MAX_BOOST) + settings.preamp;
    if settings.preserve_peaks && peak > 0.0 {
        gain.min(-20.0 * peak.log10())
    } else {
        gain
    }
}

/// Tags and measurements differ by a dB or two, so an album uses either one or the other.
///
/// Opus tags are never trusted: opusenc copies ReplayGain values into them without converting them
/// to their different reference level, and nothing in the file tells the two apart.
fn trust_tags(album: &[GainSource], ignore_tags: bool) -> bool {
    !ignore_tags
        && album.iter().all(|song| {
            song.format != Format::Opus && song.tags.track.is_some() && song.tags.album.is_some()
        })
}

fn tagged_levels(song: &GainSource) -> Levels {
    let level = |gain, peak: Option<f32>| Level {
        gain,
        peak: peak.unwrap_or(1.0),
    };
    let tags = &song.tags;
    if song.format == Format::Opus {
        // Good enough until the song is measured. Without the 5 dB that a correct tag would need,
        // the worst case is that the song is too quiet, not too loud.
        let r128 = |value| level(f32::from(value) / 256.0, None);
        Levels {
            track: tags.r128_track.map(r128),
            album: tags.r128_album.map(r128),
        }
    } else {
        Levels {
            track: tags.track.map(|gain| level(gain, tags.track_peak)),
            album: tags.album.map(|gain| level(gain, tags.album_peak)),
        }
    }
}

fn measured_level(loudness: Loudness) -> Level {
    Level {
        gain: TARGET_LUFS - loudness.lufs,
        peak: loudness.peak,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const AUTOMATIC: GainSettings = GainSettings {
        mode: GainMode::Automatic,
        preamp: 0.0,
        preserve_peaks: false,
    };

    fn tagged(format: Format) -> GainSource {
        GainSource {
            format,
            tags: Gain {
                track: Some(-9.0),
                track_peak: Some(0.5),
                album: Some(-7.0),
                r128_track: Some(-2560),
                ..Gain::default()
            },
            measured: None,
        }
    }

    fn measured(mut song: GainSource) -> GainSource {
        let loudness = |lufs| Some(Loudness { lufs, peak: 0.25 });
        song.measured = Some(Measurement {
            track: loudness(-12.0),
            album: loudness(-10.0),
            error: None,
        });
        song
    }

    fn gains(levels: Levels) -> (Option<f32>, Option<f32>) {
        (levels.track.map(|l| l.gain), levels.album.map(|l| l.gain))
    }

    #[test]
    fn complete_tags_are_used_unless_ignored() {
        let album = [measured(tagged(Format::Flac)), tagged(Format::Mp3)];
        assert!(!needs_measuring(&album, false));
        for levels in album_levels(&album, false) {
            assert_eq!(gains(levels), (Some(-9.0), Some(-7.0)));
        }

        assert!(needs_measuring(&album, true));
        let levels = album_levels(&album, true);
        assert_eq!(gains(levels[0]), (Some(-6.0), Some(-8.0)));
        // Not measured yet, so the tags have to do.
        assert_eq!(gains(levels[1]), (Some(-9.0), Some(-7.0)));
    }

    #[test]
    fn one_incomplete_song_means_measuring_the_album() {
        let mut incomplete = tagged(Format::Flac);
        incomplete.tags.album = None;
        let album = [tagged(Format::Flac), incomplete];
        assert!(needs_measuring(&album, false));

        let album = album.map(measured);
        assert!(!needs_measuring(&album, false));
        for levels in album_levels(&album, false) {
            assert_eq!(gains(levels), (Some(-6.0), Some(-8.0)));
        }
    }

    #[test]
    fn opus_tags_are_only_a_stopgap() {
        let album = [tagged(Format::Opus)];
        assert!(needs_measuring(&album, false));
        assert_eq!(gains(album_levels(&album, false)[0]), (Some(-10.0), None));

        let album = album.map(measured);
        assert_eq!(
            gains(album_levels(&album, false)[0]),
            (Some(-6.0), Some(-8.0))
        );
    }

    #[test]
    fn unreadable_song_is_not_measured_again() {
        let mut song = tagged(Format::Opus);
        song.measured = Some(Measurement {
            error: Some("damaged".to_owned()),
            ..Measurement::default()
        });
        assert!(!needs_measuring(&[song], false));
    }

    #[test]
    fn modes_choose_between_track_and_album() {
        let levels = album_levels(&[tagged(Format::Flac)], false)[0];
        let gain = |mode, in_album| {
            let settings = GainSettings { mode, ..AUTOMATIC };
            playback_gain(levels, settings, in_album)
        };
        assert_eq!(gain(GainMode::Off, true), 0.0);
        assert_eq!(gain(GainMode::Track, true), -9.0);
        assert_eq!(gain(GainMode::Album, false), -7.0);
        assert_eq!(gain(GainMode::Automatic, false), -9.0);
        assert_eq!(gain(GainMode::Automatic, true), -7.0);
    }

    #[test]
    fn missing_level_falls_back_to_the_other_and_then_to_a_typical_one() {
        let level = Some(Level {
            gain: -3.0,
            peak: 1.0,
        });
        let only_track = Levels {
            track: level,
            album: None,
        };
        let only_album = Levels {
            track: None,
            album: level,
        };
        assert_eq!(playback_gain(only_track, AUTOMATIC, true), -3.0);
        assert_eq!(playback_gain(only_album, AUTOMATIC, false), -3.0);
        assert_eq!(
            playback_gain(Levels::default(), AUTOMATIC, true),
            UNKNOWN_GAIN
        );
    }

    #[test]
    fn boost_is_capped_before_the_preamp() {
        let levels = Levels {
            track: Some(Level {
                gain: 52.0,
                peak: 0.001,
            }),
            album: None,
        };
        let settings = GainSettings {
            preamp: 2.0,
            ..AUTOMATIC
        };
        assert_eq!(playback_gain(levels, settings, false), MAX_BOOST + 2.0);
    }

    #[test]
    fn preserving_peaks_only_ever_lowers_the_gain() {
        let settings = GainSettings {
            preserve_peaks: true,
            ..AUTOMATIC
        };
        let gain = |gain, peak| {
            let track = Some(Level { gain, peak });
            playback_gain(Levels { track, album: None }, settings, false)
        };
        assert!((gain(10.0, 0.5) - 6.0206).abs() < 0.001);
        assert_eq!(gain(-9.0, 0.5), -9.0);
        assert_eq!(gain(3.0, 0.0), 3.0);
    }
}
