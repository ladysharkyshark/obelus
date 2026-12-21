use std::fs::File;
use std::path::Path;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{LazyLock, OnceLock};
use std::thread;

use ebur128::{Channel, EbuR128, Mode};
use symphonia::core::codecs::audio::AudioCodecParameters;
use symphonia::core::codecs::audio::well_known::CODEC_ID_OPUS;
use symphonia::core::codecs::registry::CodecRegistry;
use symphonia::core::errors::Error;
use symphonia::core::formats::TrackType;
use symphonia::core::formats::probe::Hint;
use symphonia::core::io::MediaSourceStream;
use symphonia_adapter_libopus::OpusDecoder;

use super::{Loudness, Measurement};

/// The absolute gate of EBU R128. The meter reports anything below it as minus infinity.
const SILENCE_LUFS: f64 = -70.0;

/// Symphonia's own decoders, and libopus for Opus, which it lacks.
static CODECS: LazyLock<CodecRegistry> = LazyLock::new(|| {
    let mut codecs = CodecRegistry::new();
    symphonia::default::register_enabled_codecs(&mut codecs);
    codecs.register_audio_decoder::<OpusDecoder>();
    codecs
});

/// Decodes all songs of an album, over all its discs, and measures how loud they are.
///
/// Returns one entry for each path, in the same order. Takes seconds, and keeps half of the
/// processor cores busy.
#[uniffi::export]
pub fn measure_album(paths: &[String]) -> Vec<Measurement> {
    let songs: Vec<_> = paths.iter().map(|_| OnceLock::new()).collect();
    let next = AtomicUsize::new(0);
    let cores = thread::available_parallelism().map_or(1, usize::from);
    thread::scope(|scope| {
        for _ in 0..cores.div_ceil(2).min(paths.len()) {
            scope.spawn(|| {
                while let index = next.fetch_add(1, Ordering::Relaxed)
                    && let Some(path) = paths.get(index)
                {
                    let _ = songs[index].set(measure(Path::new(path)));
                }
            });
        }
    });
    let songs: Vec<_> = songs.into_iter().filter_map(OnceLock::into_inner).collect();

    let album = loudness(&songs.iter().flatten().collect::<Vec<_>>());
    songs
        .iter()
        .map(|song| Measurement {
            track: song.as_ref().ok().and_then(|meter| loudness(&[meter])),
            album,
            error: song.as_ref().err().map(Error::to_string),
        })
        .collect()
}

/// The loudness of everything that these meters heard, as if it were one recording.
fn loudness(meters: &[&EbuR128]) -> Option<Loudness> {
    if meters.is_empty() {
        return None;
    }
    let lufs = EbuR128::loudness_global_multiple(meters.iter().copied())
        .expect("every meter measures loudness");
    let peak = meters
        .iter()
        .flat_map(|meter| (0..meter.channels()).map(|channel| meter.sample_peak(channel)))
        .map(|peak| peak.expect("every meter measures peaks"))
        .fold(0.0, f64::max);
    Some(Loudness {
        lufs: lufs.max(SILENCE_LUFS) as f32,
        peak: peak as f32,
    })
}

fn measure(path: &Path) -> Result<EbuR128, Error> {
    let source = MediaSourceStream::new(Box::new(File::open(path)?), Default::default());
    let mut format = symphonia::default::get_probe().probe(
        &Hint::new(),
        source,
        Default::default(),
        Default::default(),
    )?;
    let track = format
        .default_track(TrackType::Audio)
        .ok_or(Error::Unsupported("no audio in the file"))?;
    let track_id = track.id;
    let codec = track
        .codec_params
        .as_ref()
        .and_then(|codec| codec.audio())
        .ok_or(Error::Unsupported("unknown codec"))?;
    let mut decoder = CODECS.make_audio_decoder(codec, &Default::default())?;
    let header_gain = opus_header_gain(codec);

    let mut meter: Option<EbuR128> = None;
    let mut samples = Vec::<f32>::new();
    while let Some(packet) = format.next_packet()? {
        if packet.track_id != track_id {
            continue;
        }
        let audio = match decoder.decode(&packet) {
            Ok(audio) => audio,
            // Players skip damaged packets as well.
            Err(Error::DecodeError(_)) => continue,
            Err(error) => return Err(error),
        };
        if audio.is_empty() {
            continue;
        }
        let meter = match &mut meter {
            Some(meter) => meter,
            None => meter.insert(new_meter(audio.num_planes() as u32, audio.spec().rate())?),
        };
        audio.copy_to_vec_interleaved(&mut samples);
        for sample in &mut samples {
            *sample *= header_gain;
        }
        meter
            .add_frames_f32(&samples)
            .map_err(|_| Error::DecodeError("the number of channels changes"))?;
    }
    meter.ok_or(Error::DecodeError("no sound in the file"))
}

fn new_meter(channels: u32, rate: u32) -> Result<EbuR128, Error> {
    let unsupported = |_| Error::Unsupported("sample rate or number of channels");
    let mut meter =
        EbuR128::new(channels, rate, Mode::I | Mode::SAMPLE_PEAK).map_err(unsupported)?;
    if channels == 1 {
        // Mono is heard from two speakers, which makes it louder.
        meter
            .set_channel(0, Channel::DualMono)
            .map_err(unsupported)?;
    }
    Ok(meter)
}

/// The volume change stored in the header of an Opus file, which every player has to apply. The
/// decoder doesn't see it. See section 5.1 of RFC 7845.
fn opus_header_gain(codec: &AudioCodecParameters) -> f32 {
    match codec.extra_data.as_deref() {
        Some(header) if codec.codec == CODEC_ID_OPUS && header.len() >= 18 => {
            let decibels = f32::from(i16::from_le_bytes([header[16], header[17]])) / 256.0;
            10f32.powf(decibels / 20.0)
        }
        _ => 1.0,
    }
}
