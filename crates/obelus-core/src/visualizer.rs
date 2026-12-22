//! Listens to the music for the visualizers.
//!
//! Turns samples into a [`Frame`] a hundred times per second of music. All visualizers draw from
//! the same frames. Everything is measured relative to how loud the music has recently been, so
//! quiet songs move as much as loud ones.

use std::collections::VecDeque;
use std::f32::consts::TAU;
use std::sync::{Arc, Mutex};

use realfft::num_complex::Complex;
use realfft::{RealFftPlanner, RealToComplex};

pub const FRAMES_PER_SECOND: u32 = 100;
const DT: f32 = 1.0 / FRAMES_PER_SECOND as f32;

/// How many samples a frame looks at. The moment it describes is in the middle.
const WINDOW: usize = 2048;

/// The spectrum is summed up in this many bands, evenly spaced in pitch.
const BANDS: usize = 64;
const LOWEST: f32 = 38.0;
const HIGHEST: f32 = 13_500.0;

const WAVE_POINTS: usize = 512;
/// Averaging pairs of samples keeps noise from making the line look thick.
const WAVE_STEP: usize = 2;

const RING_POINTS: usize = 64;
/// How long sound takes from the middle of [`Frame::rings`] to its end.
const RING_SECONDS: f32 = 1.2;

const BEATS: usize = 4;
const LONG_AGO: f32 = 9.0;

/// Sound is never treated as louder than this, relative to full scale. Otherwise the noise in a
/// silent passage would look like music.
const QUIETEST: f32 = 0.02;

/// The clocks start over with a new song after this many seconds. Shaders calculate with 32 bits,
/// so motion would get coarser and coarser if they never did.
const LONGEST_CLOCK: f32 = 1800.0;

#[derive(Debug, Clone, Copy, PartialEq, uniffi::Record)]
pub struct Beat {
    /// In seconds.
    pub age: f32,
    /// From 0 to 1.
    pub strength: f32,
}

/// What the music is like at one moment. Everything without a unit is from 0 to 1.
#[derive(Debug, Clone, PartialEq, uniffi::Record)]
pub struct Frame {
    /// Counted in samples per channel since the last [`Analyzer::restart`].
    pub sample: u64,
    pub bass: f32,
    pub mids: f32,
    pub highs: f32,
    pub loudness: f32,
    /// In seconds.
    pub clock: f32,
    /// Also in seconds, but runs faster while the music is loud.
    pub energy_clock: f32,
    /// The latest ones, newest first. Always four, of which some may be long over.
    pub beats: Vec<Beat>,
    /// The sound wave as 512 little-endian floats from -1 to 1. It crosses zero on the way up in
    /// the middle, which makes a steady tone stand still.
    pub wave: Vec<u8>,
    /// The spectrum running outward from a point, as 64 little-endian floats. The first is the
    /// bass right now, the last are higher sounds of a second ago.
    pub rings: Vec<u8>,
}

#[derive(uniffi::Object)]
pub struct Analyzer(Mutex<State>);

#[uniffi::export]
impl Analyzer {
    #[uniffi::constructor]
    pub fn new(sample_rate: u32, channels: u32) -> Self {
        Self(Mutex::new(State::new(sample_rate, channels)))
    }

    /// Takes the next samples, as interleaved little-endian floats, and returns the frames that
    /// became complete. A frame needs the samples that follow it, so it comes about 20 ms late.
    pub fn push(&self, samples: Vec<u8>) -> Vec<Frame> {
        self.state().push(&samples)
    }

    /// Continues with samples from another place, such as the next song.
    pub fn restart(&self) {
        self.state().restart();
    }
}

impl Analyzer {
    fn state(&self) -> std::sync::MutexGuard<'_, State> {
        self.0
            .lock()
            .unwrap_or_else(|poisoned| poisoned.into_inner())
    }
}

struct State {
    sample_rate: f32,
    channels: usize,

    /// Mixed down to one channel. The next frame looks at the first [`WINDOW`] of them, once they
    /// are there.
    samples: Vec<f32>,
    /// How many frames there have been since the restart.
    frames: u64,

    fft: Arc<dyn RealToComplex<f32>>,
    hann: Vec<f32>,
    windowed: Vec<f32>,
    bins: Vec<Complex<f32>>,
    scratch: Vec<Complex<f32>>,
    magnitudes: Vec<f32>,

    /// The loudest it has recently been.
    reference: f32,
    regions: [Region; 3],
    loudness: f32,
    /// Smoothed bands, newest first.
    spectra: VecDeque<[f32; BANDS]>,
    beats: BeatDetector,
    clock: f32,
    energy_clock: f32,
}

impl State {
    fn new(sample_rate: u32, channels: u32) -> Self {
        let fft = RealFftPlanner::new().plan_fft_forward(WINDOW);
        let mut state = Self {
            sample_rate: sample_rate.max(1) as f32,
            channels: channels.max(1) as usize,
            samples: Vec::new(),
            frames: 0,
            hann: (0..WINDOW)
                .map(|i| 0.5 - 0.5 * (TAU * i as f32 / WINDOW as f32).cos())
                .collect(),
            windowed: fft.make_input_vec(),
            bins: fft.make_output_vec(),
            scratch: fft.make_scratch_vec(),
            magnitudes: vec![0.0; WINDOW / 2 + 1],
            fft,
            reference: QUIETEST,
            regions: [
                Region::new(0.0..160.0, 32.0, 7.0),
                Region::new(260.0..2400.0, 18.0, 5.0),
                Region::new(3500.0..f32::INFINITY, 40.0, 10.0),
            ],
            loudness: 0.0,
            spectra: VecDeque::from(vec![[0.0; BANDS]; (RING_SECONDS / DT) as usize + 1]),
            beats: BeatDetector::default(),
            clock: 0.0,
            energy_clock: 0.0,
        };
        state.restart();
        state
    }

    fn restart(&mut self) {
        // Silence before the start, so that the first frame is about the very first sample.
        self.samples.clear();
        self.samples.resize(WINDOW / 2, 0.0);
        self.frames = 0;
        if self.clock > LONGEST_CLOCK {
            self.clock = 0.0;
            self.energy_clock = 0.0;
        }
    }

    fn push(&mut self, bytes: &[u8]) -> Vec<Frame> {
        let (samples, _) = bytes.as_chunks::<4>();
        self.samples
            .extend(samples.chunks_exact(self.channels).map(|frame| {
                let sum: f32 = frame.iter().map(|&sample| f32::from_le_bytes(sample)).sum();
                sum / self.channels as f32
            }));

        let mut found = Vec::new();
        let mut start = 0;
        while start + WINDOW <= self.samples.len() {
            found.push(self.analyze(start));
            // From the start every time, because the rate may not be divisible.
            let current = self.sample_of(self.frames);
            self.frames += 1;
            start += (self.sample_of(self.frames) - current) as usize;
        }
        self.samples.drain(..start.min(self.samples.len()));
        found
    }

    fn sample_of(&self, frame: u64) -> u64 {
        frame * self.sample_rate as u64 / u64::from(FRAMES_PER_SECOND)
    }

    fn analyze(&mut self, start: usize) -> Frame {
        let window = &self.samples[start..start + WINDOW];
        let rms = (window.iter().map(|s| s * s).sum::<f32>() / WINDOW as f32).sqrt();
        self.reference = (self.reference * (-DT / 12.0).exp()).max(rms).max(QUIETEST);
        let relative = rms / self.reference;
        // Lets everything fade away in near silence, where there is only noise to measure.
        let audible = (rms * 25.0).min(1.0);

        for ((out, sample), weight) in self.windowed.iter_mut().zip(window).zip(&self.hann) {
            *out = sample * weight;
        }
        self.fft
            .process_with_scratch(&mut self.windowed, &mut self.bins, &mut self.scratch)
            .expect("the buffers were made for this FFT");
        for (magnitude, bin) in self.magnitudes.iter_mut().zip(&self.bins) {
            *magnitude = bin.norm() / WINDOW as f32 * 4.0;
        }

        let bands = self.bands(audible);
        let previous = self.spectra[0];
        self.spectra.pop_back();
        self.spectra.push_front(std::array::from_fn(|i| {
            ease(previous[i], bands[i], 38.0, 9.0)
        }));

        let presence = (relative * 2.2).min(1.0);
        for region in &mut self.regions {
            region.update(&bands, presence);
        }
        self.loudness = ease(self.loudness, relative, 14.0, 4.0);

        let bin_width = self.sample_rate / WINDOW as f32;
        let low_bins = (130.0 / bin_width).ceil() as usize;
        let low = self.magnitudes[1..low_bins.max(2)].iter().sum::<f32>() / self.reference;
        self.beats.update(low, relative);

        let [bass, mids, highs] = self.regions.each_ref().map(|region| region.value);
        self.clock += DT;
        self.energy_clock += DT * (0.35 + 1.5 * self.loudness * (0.5 + mids));

        Frame {
            sample: self.sample_of(self.frames),
            bass,
            mids,
            highs,
            loudness: self.loudness,
            clock: self.clock,
            energy_clock: self.energy_clock,
            beats: self.beats.latest.to_vec(),
            wave: self.wave(start),
            rings: self.rings(),
        }
    }

    /// How strong each band is, from 0 to 1.
    fn bands(&self, audible: f32) -> [f32; BANDS] {
        let bin_width = self.sample_rate / WINDOW as f32;
        let magnitude = |bin: usize| self.magnitudes.get(bin).copied().unwrap_or(0.0);
        std::array::from_fn(|band| {
            let from = band_edge(band) / bin_width;
            let to = band_edge(band + 1) / bin_width;
            let strongest = if to - from < 1.5 {
                // Low bands are narrower than what the FFT can tell apart.
                let middle = (from + to) / 2.0;
                let bin = middle as usize;
                magnitude(bin) + (magnitude(bin + 1) - magnitude(bin)) * middle.fract()
            } else {
                (from.round() as usize..=to as usize)
                    .map(magnitude)
                    .fold(0.0, f32::max)
            };
            // Music gets quieter toward higher notes, which this makes up for.
            let slope = 3.2 * (band_center(band) / 100.0).log2();
            let db = 20.0 * (strongest / self.reference + 1e-6).log10() + slope;
            ((db + 32.0) / 40.0).clamp(0.0, 1.0).powf(1.5) * audible
        })
    }

    fn wave(&self, start: usize) -> Vec<u8> {
        const HALF: usize = WAVE_POINTS / 2 * WAVE_STEP;
        let window = &self.samples[start..start + WINDOW];
        // The steepest way up through zero, out of those that leave enough on both sides.
        let middle = (HALF + 1..WINDOW - HALF - 1)
            .filter(|&i| window[i - 1] <= 0.0 && window[i] > 0.0)
            .max_by(|&a, &b| {
                let rise = |i: usize| window[(i + 12).min(WINDOW - 1)] - window[i - 1];
                rise(a).total_cmp(&rise(b))
            })
            .unwrap_or(WINDOW / 2);
        let scale = 0.42 / self.reference;
        (0..WAVE_POINTS)
            .flat_map(|point| {
                let i = middle - HALF + point * WAVE_STEP;
                let smooth = (window[i - 1] + 2.0 * window[i] + window[i + 1]) / 4.0;
                (smooth * scale).tanh().to_le_bytes()
            })
            .collect()
    }

    fn rings(&self) -> Vec<u8> {
        (0..RING_POINTS)
            .flat_map(|point| {
                let distance = point as f32 / (RING_POINTS - 1) as f32;
                let spectrum = self.spectra[(distance * RING_SECONDS / DT) as usize];
                // Half of the spectrum, because the highest sounds would hardly show.
                let band = (0.04 + 0.47 * distance) * (BANDS - 1) as f32;
                let (low, high) = (spectrum[band as usize], spectrum[band as usize + 1]);
                (low + (high - low) * band.fract()).to_le_bytes()
            })
            .collect()
    }
}

/// A part of the spectrum, measured against its own recent range. That way bass, mids and highs
/// all move visibly, however the music is mixed.
struct Region {
    frequencies: std::ops::Range<f32>,
    attack: f32,
    release: f32,
    low: f32,
    high: f32,
    value: f32,
}

impl Region {
    fn new(frequencies: std::ops::Range<f32>, attack: f32, release: f32) -> Self {
        Self {
            frequencies,
            attack,
            release,
            low: 0.0,
            high: 0.4,
            value: 0.0,
        }
    }

    fn update(&mut self, bands: &[f32; BANDS], presence: f32) {
        let mut sum = 0.0;
        let mut count = 0.0;
        for (band, strength) in bands.iter().enumerate() {
            if self.frequencies.contains(&band_center(band)) {
                sum += strength;
                count += 1.0;
            }
        }
        let average = sum / count;
        self.low = average.min(self.low + DT * 0.06);
        self.high = average.max(self.high - DT * 0.05).max(self.low + 0.22);
        let position = ((average - self.low) / (self.high - self.low)).clamp(0.0, 1.0);
        self.value = ease(self.value, position * presence, self.attack, self.release);
    }
}

/// Finds sudden rises of the lowest frequencies.
struct BeatDetector {
    latest: [Beat; BEATS],
    followed: f32,
    usual_rise: f32,
}

impl Default for BeatDetector {
    fn default() -> Self {
        Self {
            latest: [Beat {
                age: LONG_AGO,
                strength: 0.0,
            }; BEATS],
            followed: 0.0,
            usual_rise: 0.0,
        }
    }
}

impl BeatDetector {
    fn update(&mut self, low: f32, relative_loudness: f32) {
        for beat in &mut self.latest {
            beat.age = (beat.age + DT).min(LONG_AGO);
        }
        let rise = (low - self.followed).max(0.0);
        self.followed = ease(self.followed, low, 25.0, 25.0);
        if rise > 0.3 && rise > self.usual_rise * 2.2 && self.latest[0].age > 0.24 {
            let strength =
                (0.45 + rise * 0.35).min(1.0) * (relative_loudness * 1.6).clamp(0.35, 1.0);
            self.latest.rotate_right(1);
            self.latest[0] = Beat { age: 0.0, strength };
        }
        self.usual_rise = ease(self.usual_rise, rise, 2.5, 2.5);
    }
}

fn band_edge(band: usize) -> f32 {
    LOWEST * (HIGHEST / LOWEST).powf(band as f32 / BANDS as f32)
}

fn band_center(band: usize) -> f32 {
    (band_edge(band) + band_edge(band + 1)) / 2.0
}

/// Moves toward a value, with separate speeds for going up and down.
fn ease(from: f32, to: f32, up: f32, down: f32) -> f32 {
    let speed = if to > from { up } else { down };
    from + (to - from) * (1.0 - (-DT * speed).exp())
}

#[cfg(test)]
mod tests {
    use super::*;

    const RATE: u32 = 48_000;

    fn seconds(length: f32, sound: impl Fn(f32) -> f32) -> Vec<u8> {
        (0..(length * RATE as f32) as usize)
            .flat_map(|i| sound(i as f32 / RATE as f32).to_le_bytes())
            .collect()
    }

    fn analyze(sound: Vec<u8>) -> Vec<Frame> {
        Analyzer::new(RATE, 1).push(sound)
    }

    fn floats(bytes: &[u8]) -> Vec<f32> {
        bytes
            .as_chunks()
            .0
            .iter()
            .map(|&b| f32::from_le_bytes(b))
            .collect()
    }

    /// A drum twice per second, starting at 0.25 seconds.
    fn drum(t: f32) -> f32 {
        let since = (t + 0.25) % 0.5;
        if t < 0.25 {
            0.0
        } else {
            0.8 * (TAU * 60.0 * since).sin() * (-since * 14.0).exp()
        }
    }

    #[test]
    fn frames_are_evenly_spaced_and_start_with_the_first_sample() {
        let frames = analyze(seconds(1.0, |_| 0.0));
        let samples: Vec<_> = frames.iter().map(|frame| frame.sample).collect();
        assert_eq!(samples[..3], [0, 480, 960]);
        // The last ones still need the samples that come after them.
        assert_eq!(samples.len() as u64, (u64::from(RATE) - 1024) / 480 + 1);
    }

    #[test]
    fn the_size_of_the_pieces_makes_no_difference() {
        let sound = seconds(1.5, drum);
        let analyzer = Analyzer::new(RATE, 1);
        let pieces: Vec<_> = sound
            .chunks(4 * 577)
            .flat_map(|p| analyzer.push(p.to_vec()))
            .collect();
        assert_eq!(pieces, analyze(sound));
    }

    #[test]
    fn rates_that_do_not_divide_evenly_stay_in_time() {
        let analyzer = Analyzer::new(22_050 + 25, 1);
        let frames = analyzer.push(vec![0; 4 * 22_075 * 4]);
        assert_eq!(frames[300].sample, 22_075 * 3);
    }

    #[test]
    fn channels_are_mixed() {
        let opposite = seconds(0.5, |t| (TAU * 440.0 * t).sin());
        let stereo = opposite
            .as_chunks::<4>()
            .0
            .iter()
            .flat_map(|&s| [s, (-f32::from_le_bytes(s)).to_le_bytes()])
            .flatten()
            .collect();
        let frames = Analyzer::new(RATE, 2).push(stereo);
        assert_eq!(frames.last().unwrap().loudness, 0.0);
    }

    #[test]
    fn silence_is_still() {
        for frame in analyze(seconds(1.0, |_| 0.0)) {
            assert_eq!(
                [frame.bass, frame.mids, frame.highs, frame.loudness],
                [0.0; 4]
            );
            assert!(frame.beats.iter().all(|beat| beat.strength == 0.0));
            assert!(
                floats(&frame.wave)
                    .iter()
                    .chain(&floats(&frame.rings))
                    .all(|&v| v == 0.0)
            );
        }
    }

    #[test]
    fn each_part_of_the_spectrum_moves_by_itself() {
        let tone = |frequency: f32| {
            let frames = analyze(seconds(0.5, |t| 0.5 * (TAU * frequency * t).sin()));
            let frame = &frames[30];
            [frame.bass, frame.mids, frame.highs]
        };
        for (frequency, part) in [(70.0, 0), (800.0, 1), (7000.0, 2)] {
            let levels = tone(frequency);
            for other in 0..3 {
                assert!(
                    other == part || levels[part] > 0.1 && levels[part] > levels[other] * 3.0,
                    "{frequency} Hz: {levels:?}"
                );
            }
        }
    }

    #[test]
    fn beats_are_found_where_they_are() {
        let frames = analyze(seconds(4.2, drum));
        let starts: Vec<_> = frames
            .iter()
            .filter(|frame| frame.beats[0].age == 0.0)
            .map(|frame| frame.sample as f32 / RATE as f32)
            .collect();
        assert_eq!(starts.len(), 8, "{starts:?}");
        for (i, start) in starts.iter().enumerate() {
            let expected = 0.25 + i as f32 * 0.5;
            assert!(
                (start - expected).abs() < 0.03,
                "{start} instead of {expected}"
            );
        }
        assert!(
            frames
                .last()
                .unwrap()
                .beats
                .iter()
                .all(|beat| beat.strength > 0.35)
        );
    }

    #[test]
    fn quiet_music_moves_like_loud_music() {
        let loud = analyze(seconds(3.0, drum));
        let quiet = analyze(seconds(3.0, |t| 0.4 * drum(t)));
        assert_eq!(
            loud.iter().filter(|f| f.beats[0].age == 0.0).count(),
            quiet.iter().filter(|f| f.beats[0].age == 0.0).count(),
        );
    }

    #[test]
    fn the_wave_stands_still_and_rises_in_the_middle() {
        let frames = analyze(seconds(1.0, |t| 0.5 * (TAU * 200.0 * t).sin()));
        let wave = |frame: usize| floats(&frames[frame].wave);
        let (early, late) = (wave(50), wave(61));
        assert_eq!(early.len(), WAVE_POINTS);
        for (a, b) in early.iter().zip(&late) {
            assert!((a - b).abs() < 0.03, "{a} and {b}");
        }
        let middle = WAVE_POINTS / 2;
        assert!(early[middle - 5] < 0.0 && early[middle + 5] > 0.0);
        assert!(early.iter().any(|&v| v > 0.4));
    }

    #[test]
    fn rings_carry_sound_outward() {
        // A short sound of all frequencies after silence.
        let frames = analyze(seconds(1.5, |t| {
            if (0.5..0.6).contains(&t) {
                ((t * 7919.0).sin() * 43_758.547).fract()
            } else {
                0.0
            }
        }));
        let strongest = |frame: usize| {
            let rings = floats(&frames[frame].rings);
            (0..RING_POINTS)
                .max_by(|&a, &b| rings[a].total_cmp(&rings[b]))
                .unwrap()
        };
        assert!(strongest(60) < strongest(80) && strongest(80) < strongest(110));
    }

    #[test]
    fn a_restart_counts_from_the_beginning() {
        let analyzer = Analyzer::new(RATE, 1);
        let before = analyzer.push(seconds(1.0, drum));
        analyzer.restart();
        let after = analyzer.push(seconds(0.5, drum));
        assert_eq!(after[0].sample, 0);
        assert!(after[0].clock > before.last().unwrap().clock);
    }
}
