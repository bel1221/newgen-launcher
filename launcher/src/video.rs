//! Background video (README "Background video"), without a browser.
//!
//! The clips in the videos folder play one after another in file-name order (numbers compared as
//! numbers: bg-2 before bg-10), then round again from the first, forever, with no sound. FADE
//! seconds before a clip ends the next one starts and the ending clip fades out over what it has
//! left, so one clip dissolves into the next and none is cut short. A clip that cannot be read is
//! skipped until the next start.
//!
//! Decoding runs on its own thread: MP4 files are read with the `mp4` crate and their H.264
//! video decoded with OpenH264 (built into the launcher, no system FFmpeg). The thread publishes
//! the picture to show as Skia images; the window only draws them.

use std::collections::VecDeque;
use std::fs::File;
use std::io::BufReader;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use openh264::OpenH264API;
use openh264::decoder::{Decoder, DecoderConfig, Flush};
use openh264::formats::YUVSource;
use skia_safe::{AlphaType, ColorType, Data, Image, ImageInfo, images};

/// Seconds one clip takes to dissolve into the next; 0 = plain cut.
pub const FADE: f64 = 1.5;

/// Frames decoded ahead per clip: single frames of the larger clips take up to ~70 ms to decode
/// (two frames' time) although they average ~17 ms. 6 × 720p RGBA ≈ 22 MB.
const AHEAD: usize = 6;

/// What the window should draw now.
#[derive(Default, Clone)]
pub struct Picture {
    /// The running clip (the newer one while two overlap).
    pub front: Option<Image>,
    /// The ending clip during a dissolve, drawn over `front` at this opacity.
    pub fading: Option<(Image, f32)>,
    /// Bumped whenever the picture changes.
    pub generation: u64,
    /// Signalled on every bump, so the window redraws when a frame is due instead of polling.
    pub changed: Arc<tokio::sync::Notify>,
}

pub type SharedPicture = Arc<Mutex<Picture>>;

/// Every .mp4 in `dir`, in play order. (WebM is not supported by this player.)
pub fn list_videos(dir: &Path) -> Vec<PathBuf> {
    let Ok(entries) = std::fs::read_dir(dir) else { return Vec::new() };
    let mut files: Vec<PathBuf> = entries
        .flatten()
        .map(|e| e.path())
        .filter(|p| p.is_file() && p.extension().is_some_and(|e| e.eq_ignore_ascii_case("mp4")))
        .collect();
    files.sort_by(|a, b| natural_cmp(&a.file_name().unwrap_or_default().to_string_lossy(), &b.file_name().unwrap_or_default().to_string_lossy()));
    files
}

/// File-name order with runs of digits compared as numbers, letters without case.
pub fn natural_cmp(a: &str, b: &str) -> std::cmp::Ordering {
    use std::cmp::Ordering;
    let (mut a, mut b) = (a.chars().peekable(), b.chars().peekable());
    loop {
        match (a.peek().copied(), b.peek().copied()) {
            (None, None) => return Ordering::Equal,
            (None, Some(_)) => return Ordering::Less,
            (Some(_), None) => return Ordering::Greater,
            (Some(x), Some(y)) if x.is_ascii_digit() && y.is_ascii_digit() => {
                let take = |it: &mut std::iter::Peekable<std::str::Chars>| {
                    let mut digits = String::new();
                    while let Some(c) = it.peek().copied().filter(char::is_ascii_digit) {
                        digits.push(c);
                        it.next();
                    }
                    digits
                };
                let (da, db) = (take(&mut a), take(&mut b));
                let (ta, tb) = (da.trim_start_matches('0'), db.trim_start_matches('0'));
                let order = ta.len().cmp(&tb.len()).then_with(|| ta.cmp(tb)).then_with(|| da.len().cmp(&db.len()));
                if order != Ordering::Equal {
                    return order;
                }
            }
            (Some(x), Some(y)) => {
                let order = x.to_lowercase().cmp(y.to_lowercase());
                if order != Ordering::Equal {
                    return order;
                }
                a.next();
                b.next();
            }
        }
    }
}

struct Clip {
    reader: mp4::Mp4Reader<BufReader<File>>,
    track: u32,
    samples: u32,
    next_sample: u32,
    length_size: usize,
    decoder: Decoder,
    /// SPS and PPS in Annex B form, fed before the first sample.
    header: Option<Vec<u8>>,
    flushed: VecDeque<Image>,
    flushed_done: bool,
    duration: f64,
    frame_time: f64,
    /// Frames handed out so far; frame k is due at k * frame_time.
    shown: i64,
    last: Option<Image>,
    /// The next frames, decoded while waiting for them to be due.
    ahead: VecDeque<Image>,
    ended: bool,
    start: Instant,
    /// How the clip's YUV turns into RGB (from its SPS).
    colour: Colour,
    /// Reused rows of vertically interpolated chroma for `convert`.
    chroma: Vec<i32>,
}

fn annex_b(nal: &[u8], out: &mut Vec<u8>) {
    out.extend_from_slice(&[0, 0, 0, 1]);
    out.extend_from_slice(nal);
}

impl Clip {
    fn open(path: &Path, start: Instant) -> Result<Self, String> {
        let file = File::open(path).map_err(|e| e.to_string())?;
        let size = file.metadata().map_err(|e| e.to_string())?.len();
        let reader = mp4::Mp4Reader::read_header(BufReader::new(file), size).map_err(|e| e.to_string())?;
        let colour;
        let (track, length_size, header, samples, duration) = {
            let track = reader
                .tracks()
                .values()
                .find(|t| matches!(t.media_type(), Ok(mp4::MediaType::H264)))
                .ok_or("no H.264 video in the file")?;
            let mut header = Vec::new();
            let sps = track.sequence_parameter_set().map_err(|e| e.to_string())?;
            colour = Colour::from_sps(sps);
            annex_b(sps, &mut header);
            annex_b(track.picture_parameter_set().map_err(|e| e.to_string())?, &mut header);
            let length_size = track
                .trak
                .mdia
                .minf
                .stbl
                .stsd
                .avc1
                .as_ref()
                .map_or(4, |avc1| usize::from(avc1.avcc.length_size_minus_one & 3) + 1);
            (track.track_id(), length_size, header, track.sample_count(), track.duration().as_secs_f64())
        };
        if samples == 0 || duration <= 0. {
            return Err("empty video".into());
        }
        Ok(Self {
            reader,
            track,
            samples,
            next_sample: 1,
            length_size,
            // No flush after each decode: the crate's default forces a frame out per sample, which
            // with B-frames hands them over in decode order and breaks the decoder after a few
            // frames (dsOutOfMemory); without it frames come out reordered, in display order.
            decoder: Decoder::with_api_config(OpenH264API::from_source(), DecoderConfig::new().flush_after_decode(Flush::NoFlush))
                .map_err(|e| e.to_string())?,
            header: Some(header),
            flushed: VecDeque::new(),
            flushed_done: false,
            duration,
            frame_time: duration / f64::from(samples),
            shown: -1,
            last: None,
            ahead: VecDeque::new(),
            ended: false,
            start,
            colour,
            chroma: Vec::new(),
        })
    }

    fn elapsed(&self, now: Instant) -> f64 {
        now.saturating_duration_since(self.start).as_secs_f64()
    }

    /// The next frame in display order, or None at the end of the clip.
    fn decode_next(&mut self, rgba: &mut Vec<u8>) -> Option<Image> {
        while self.next_sample <= self.samples {
            let sample = self.reader.read_sample(self.track, self.next_sample).ok().flatten();
            self.next_sample += 1;
            let Some(sample) = sample else { continue };
            let mut packet = self.header.take().unwrap_or_default();
            let mut data: &[u8] = &sample.bytes;
            while data.len() > self.length_size {
                let len = data[..self.length_size].iter().fold(0usize, |acc, &b| (acc << 8) | usize::from(b));
                let end = (self.length_size + len).min(data.len());
                annex_b(&data[self.length_size..end], &mut packet);
                data = &data[end..];
            }
            if let Ok(Some(yuv)) = self.decoder.decode(&packet) {
                return convert(&yuv, &self.colour, &mut self.chroma, rgba);
            }
        }
        if !self.flushed_done {
            self.flushed_done = true;
            if let Ok(frames) = self.decoder.flush_remaining() {
                for yuv in &frames {
                    if let Some(image) = convert(yuv, &self.colour, &mut self.chroma, rgba) {
                        self.flushed.push_back(image);
                    }
                }
            }
        }
        self.flushed.pop_front()
    }

    /// The frame due `t` seconds into the clip (frames that are late are skipped).
    fn frame_at(&mut self, t: f64, rgba: &mut Vec<u8>) -> Option<Image> {
        if self.shown < 0 && !self.ended {
            // The first frame takes a while (decoder start, key frame): the clip's clock starts
            // once it is ready, so the frames after it are not all late at once.
            self.last = self.ahead.pop_front().or_else(|| self.decode_next(rgba));
            self.ended = self.last.is_none();
            self.shown = 0;
            self.start = Instant::now();
            return self.last.clone();
        }
        let due = (t / self.frame_time).floor() as i64;
        while self.shown < due && !self.ended {
            match self.ahead.pop_front().or_else(|| self.decode_next(rgba)) {
                Some(image) => {
                    self.last = Some(image);
                    self.shown += 1;
                }
                None => self.ended = true,
            }
        }
        self.last.clone()
    }

    /// Decodes frames ahead until `until` (at least one if none is ready), so a frame is ready
    /// the moment it is due even when some take longer than a frame's time to decode.
    fn prefetch(&mut self, until: Instant, rgba: &mut Vec<u8>) {
        while self.ahead.len() < AHEAD && !self.ended && (self.ahead.is_empty() || Instant::now() < until) {
            let Some(image) = self.decode_next(rgba) else { break };
            self.ahead.push_back(image);
        }
    }
}

fn convert(yuv: &openh264::decoder::DecodedYUV<'_>, colour: &Colour, chroma: &mut Vec<i32>, rgba: &mut Vec<u8>) -> Option<Image> {
    let (w, h) = yuv.dimensions();
    rgba.resize(w * h * 4, 0);
    let (ys, us, vs) = yuv.strides();
    yuv420_to_rgba(&Planes { y: yuv.y(), u: yuv.u(), v: yuv.v(), ys, us, vs, w, h }, *colour, chroma, rgba);
    let info = ImageInfo::new((w as i32, h as i32), ColorType::RGBA8888, AlphaType::Opaque, None);
    images::raster_from_data(&info, Data::new_copy(rgba), w * 4)
}

/// YUV → RGB as a clip's SPS (VUI) says: matrix and range. The bundled clips say BT.709,
/// limited range; a clip that says nothing is taken as BT.709 limited too (HD video).
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
struct Colour {
    full_range: bool,
    /// H.273 MatrixCoefficients: 1 = BT.709, 5/6 = BT.601, 9/10 = BT.2020 (others as BT.709).
    matrix: u8,
}

impl Default for Colour {
    fn default() -> Self {
        Self { full_range: false, matrix: 1 }
    }
}

impl Colour {
    /// From an SPS NAL unit (header byte included).
    fn from_sps(nal: &[u8]) -> Self {
        sps_colour(nal).unwrap_or_default()
    }

    /// Q16 factors: luma, Cr→R, Cb→G, Cr→G, Cb→B, the chroma ones for chroma that comes in ×8.
    fn factors(self) -> [i32; 5] {
        let (kr, kb) = match self.matrix {
            5 | 6 => (0.299, 0.114),
            9 | 10 => (0.2627, 0.0593),
            _ => (0.2126, 0.0722),
        };
        let kg = 1. - kr - kb;
        let (ky, kc) = if self.full_range { (1., 1.) } else { (255. / 219., 255. / 224.) };
        let q = |f: f64| (f * 65536.).round() as i32;
        [
            q(ky),
            q(kc * 2. * (1. - kr) / 8.),
            q(kc * 2. * (1. - kb) * kb / kg / 8.),
            q(kc * 2. * (1. - kr) * kr / kg / 8.),
            q(kc * 2. * (1. - kb) / 8.),
        ]
    }
}

/// Exp-Golomb bit reader over an RBSP.
struct Bits<'a> {
    data: &'a [u8],
    at: usize,
}

impl Bits<'_> {
    fn bit(&mut self) -> Option<u32> {
        let byte = *self.data.get(self.at / 8)?;
        self.at += 1;
        Some(u32::from((byte >> (7 - (self.at - 1) % 8)) & 1))
    }
    fn bits(&mut self, n: u32) -> Option<u32> {
        (0..n).try_fold(0, |acc, _| Some((acc << 1) | self.bit()?))
    }
    fn ue(&mut self) -> Option<u32> {
        let mut zeros = 0;
        while self.bit()? == 0 {
            zeros += 1;
            if zeros > 31 {
                return None;
            }
        }
        Some((1u32 << zeros) - 1 + self.bits(zeros)?)
    }
    fn se(&mut self) -> Option<i32> {
        let v = self.ue()?;
        Some(if v % 2 == 1 { (v / 2 + 1) as i32 } else { -((v / 2) as i32) })
    }
}

/// H.264 7.3.2.1.1 read as far as the VUI's video_signal_type (E.1.1); None if absent.
fn sps_colour(nal: &[u8]) -> Option<Colour> {
    let mut rbsp = Vec::with_capacity(nal.len());
    let mut zeros = 0;
    for &b in nal.get(1..)? {
        if zeros >= 2 && b == 3 {
            zeros = 0; // emulation prevention byte
            continue;
        }
        zeros = if b == 0 { zeros + 1 } else { 0 };
        rbsp.push(b);
    }
    let mut r = Bits { data: &rbsp, at: 0 };
    let profile = r.bits(8)?;
    r.bits(16)?; // constraint flags, level
    r.ue()?; // sps id
    if matches!(profile, 100 | 110 | 122 | 244 | 44 | 83 | 86 | 118 | 128 | 138 | 139 | 134 | 135) {
        let chroma_format = r.ue()?;
        if chroma_format == 3 {
            r.bit()?;
        }
        r.ue()?; // bit depths
        r.ue()?;
        r.bit()?;
        if r.bit()? == 1 {
            for i in 0..if chroma_format == 3 { 12 } else { 8 } {
                if r.bit()? == 1 {
                    let (mut last, mut next) = (8i32, 8i32);
                    for _ in 0..if i < 6 { 16 } else { 64 } {
                        if next != 0 {
                            next = (last + r.se()? + 256) % 256;
                        }
                        if next != 0 {
                            last = next;
                        }
                    }
                }
            }
        }
    }
    r.ue()?; // log2_max_frame_num_minus4
    match r.ue()? {
        0 => {
            r.ue()?;
        }
        1 => {
            r.bit()?;
            r.se()?;
            r.se()?;
            for _ in 0..r.ue()? {
                r.se()?;
            }
        }
        _ => {}
    }
    r.ue()?; // max_num_ref_frames
    r.bit()?;
    r.ue()?; // size in macroblocks
    r.ue()?;
    if r.bit()? == 0 {
        r.bit()?; // mb_adaptive_frame_field
    }
    r.bit()?;
    if r.bit()? == 1 {
        for _ in 0..4 {
            r.ue()?; // cropping
        }
    }
    if r.bit()? == 0 {
        return None; // no VUI
    }
    if r.bit()? == 1 && r.bits(8)? == 255 {
        r.bits(32)?; // sample aspect ratio
    }
    if r.bit()? == 1 {
        r.bit()?; // overscan
    }
    if r.bit()? == 0 {
        return None; // no video_signal_type
    }
    r.bits(3)?;
    let full_range = r.bit()? == 1;
    let matrix = if r.bit()? == 1 {
        r.bits(16)?; // primaries, transfer
        match r.bits(8)? {
            2 => 1, // unspecified
            m => m as u8,
        }
    } else {
        1
    };
    Some(Colour { full_range, matrix })
}

struct Planes<'a> {
    y: &'a [u8],
    u: &'a [u8],
    v: &'a [u8],
    ys: usize,
    us: usize,
    vs: usize,
    w: usize,
    h: usize,
}

/// I420 → RGBA with bilinear chroma at H.264's default siting (chroma on the even luma columns,
/// midway between luma rows); openh264's own `write_rgba8` repeats each chroma sample over 2×2
/// pixels and always uses BT.601. Integer only and no allocation once `chroma` has grown. Each
/// output row only reads the planes, so splitting the rows into bands would stay seam-free.
fn yuv420_to_rgba(p: &Planes<'_>, colour: Colour, chroma: &mut Vec<i32>, rgba: &mut [u8]) {
    chroma.resize(p.w.div_ceil(2) * 2 + p.w * 2, 0);
    // Baseline x86-64 has no 32-bit vector multiply: the same loop built for AVX2 where the CPU
    // has it (as openh264's own converter does) runs about 4× faster.
    #[cfg(target_arch = "x86_64")]
    if std::arch::is_x86_feature_detected!("avx2") {
        #[target_feature(enable = "avx2")]
        fn avx2(p: &Planes<'_>, colour: Colour, chroma: &mut [i32], rgba: &mut [u8]) {
            convert_rows(p, colour, chroma, rgba);
        }
        // SAFETY: AVX2 was detected just above.
        unsafe { avx2(p, colour, chroma, rgba) };
        return;
    }
    convert_rows(p, colour, chroma, rgba);
}

#[inline(always)]
fn convert_rows(p: &Planes<'_>, colour: Colour, chroma: &mut [i32], rgba: &mut [u8]) {
    let [ky, crr, cbg, crg, cbb] = colour.factors();
    let y0 = if colour.full_range { 0 } else { 16 };
    let (w, cw, ch) = (p.w, p.w.div_ceil(2), p.h.div_ceil(2));
    // Per row: chroma interpolated vertically (cw each), then to every pixel (w each).
    let (cu, rest) = chroma.split_at_mut(cw);
    let (cv, rest) = rest.split_at_mut(cw);
    let (hu, hv) = rest.split_at_mut(w);
    for row in 0..p.h {
        // Vertical: row 2k sits at chroma row k − ¼, row 2k+1 at k + ¼ (weights 3:1, so ×4).
        let k = row / 2;
        let other = if row % 2 == 0 { k.saturating_sub(1) } else { (k + 1).min(ch - 1) };
        let (u0, u1) = (&p.u[k * p.us..][..cw], &p.u[other * p.us..][..cw]);
        let (v0, v1) = (&p.v[k * p.vs..][..cw], &p.v[other * p.vs..][..cw]);
        for ((c, &a), &b) in cu.iter_mut().zip(u0).zip(u1) {
            *c = 3 * i32::from(a) + i32::from(b);
        }
        for ((c, &a), &b) in cv.iter_mut().zip(v0).zip(v1) {
            *c = 3 * i32::from(a) + i32::from(b);
        }
        // Horizontal: even columns on a chroma sample, odd ones halfway to the next (×2).
        for (c, h) in [(&*cu, &mut *hu), (&*cv, &mut *hv)] {
            for (i, pair) in h.chunks_mut(2).enumerate() {
                let (a, b) = (c[i], c[(i + 1).min(cw - 1)]);
                pair[0] = 2 * a - 8 * 128;
                if let Some(odd) = pair.get_mut(1) {
                    *odd = a + b - 8 * 128;
                }
            }
        }
        let luma = &p.y[row * p.ys..][..w];
        let out = &mut rgba[row * w * 4..][..w * 4];
        for (((px, &l), &u), &v) in out.chunks_exact_mut(4).zip(luma).zip(&*hu).zip(&*hv) {
            let l = ky * (i32::from(l) - y0) + 32768;
            px[0] = ((l + crr * v) >> 16).clamp(0, 255) as u8;
            px[1] = ((l - cbg * u - crg * v) >> 16).clamp(0, 255) as u8;
            px[2] = ((l + cbb * u) >> 16).clamp(0, 255) as u8;
            px[3] = 255;
        }
    }
}

/// Starts playing `files` on a background thread; the returned picture follows the clips.
pub fn start(files: Vec<PathBuf>) -> SharedPicture {
    let shared: SharedPicture = Arc::default();
    if files.is_empty() {
        return shared; // nothing playable: the plain dark background stays
    }
    let out = shared.clone();
    std::thread::Builder::new()
        .name("background-video".into())
        .spawn(move || run(files, &out))
        .ok();
    shared
}

fn run(files: Vec<PathBuf>, out: &SharedPicture) {
    let mut files: Vec<Option<PathBuf>> = files.into_iter().map(Some).collect();
    let mut at = files.len() - 1;
    let (mut rgba, mut rgba_next) = (Vec::new(), Vec::new());

    let mut open_next = |now: Instant, files: &mut Vec<Option<PathBuf>>| -> Option<Clip> {
        for _ in 0..files.len() {
            at = (at + 1) % files.len();
            let Some(path) = files[at].clone() else { continue };
            match Clip::open(&path, now) {
                Ok(clip) => return Some(clip),
                Err(err) => {
                    tracing::warn!("skipping background video {}: {err}", path.display());
                    files[at] = None; // skipped until the next start
                }
            }
        }
        None
    };

    let Some(mut current) = open_next(Instant::now(), &mut files) else { return };
    let mut next: Option<(Clip, f64)> = None; // the following clip and the length of its fade
    let mut opening: Option<std::thread::JoinHandle<Clip>> = None; // the following clip, starting
    let mut shown: (Option<Image>, Option<Image>, f32) = (None, None, 0.);

    loop {
        let now = Instant::now();
        let t = current.elapsed(now);
        let front = current.frame_at(t, &mut rgba);
        let left = current.duration - t;

        // The ending clip is over: the running clip takes its place (or, without a following
        // clip, the order goes on with a plain cut).
        if current.ended || left <= 0. {
            // The following clip is still decoding its first frame: hold the last frame a moment
            // rather than wait for it here
            if next.is_none() && opening.as_ref().is_some_and(|h| !h.is_finished()) {
                std::thread::sleep(Duration::from_millis(5));
                continue;
            }
            let following = next.take().map(|(clip, _)| clip).or_else(|| opening.take()?.join().ok());
            current = match following {
                Some(clip) => clip,
                None => match open_next(now, &mut files) {
                    Some(clip) => clip,
                    None => return,
                },
            };
            continue;
        }
        // The following clip's first frame is ready: the dissolve starts over what is left.
        if opening.as_ref().is_some_and(std::thread::JoinHandle::is_finished) {
            next = opening.take().and_then(|h| h.join().ok()).map(|clip| (clip, left.max(0.05)));
        }

        let picture = match &mut next {
            Some((clip, fade)) => {
                let incoming = clip.frame_at(clip.elapsed(now), &mut rgba);
                // ease-in-out over what the ending clip has left
                let x = (1. - left / *fade).clamp(0., 1.);
                let eased = x * x * (3. - 2. * x);
                match incoming {
                    Some(incoming) => (Some(incoming), front, (1. - eased) as f32),
                    None => (front, None, 0.),
                }
            }
            None => (front, None, 0.),
        };

        let same = |a: &Option<Image>, b: &Option<Image>| match (a, b) {
            (Some(a), Some(b)) => a.unique_id() == b.unique_id(),
            (None, None) => true,
            _ => false,
        };
        if !same(&picture.0, &shown.0) || !same(&picture.1, &shown.1) || (picture.2 - shown.2).abs() > 0.004 {
            shown = picture.clone();
            if let Ok(mut out) = out.lock() {
                out.front = picture.0;
                out.fading = picture.1.map(|image| (image, picture.2));
                out.generation += 1;
                out.changed.notify_one();
            }
        }
        // The following clip's first frame (decoder start, key frame) can take two frames' time:
        // it is decoded on a thread of its own, so the running clip goes on meanwhile.
        if next.is_none() && opening.is_none() && FADE > 0. && left <= FADE && !current.ended {
            opening = open_next(now, &mut files).map(|mut clip| {
                std::thread::spawn(move || {
                    clip.prefetch(Instant::now(), &mut Vec::new());
                    clip
                })
            });
        }
        // The next frame of either clip is due at `wake`; until then both decode ahead, the two
        // of a dissolve on two threads (a frame of the larger clips averages over half a frame's
        // time to decode). Then sleep until it is due, rather than polling.
        let due = |c: &Clip| c.start + Duration::from_secs_f64((c.shown + 1).max(0) as f64 * c.frame_time);
        let wake = match &next {
            Some((clip, _)) if !clip.ended => due(&current).min(due(clip)),
            _ => due(&current),
        };
        std::thread::scope(|s| {
            if let Some((clip, _)) = &mut next {
                s.spawn(|| clip.prefetch(wake, &mut rgba_next));
            }
            current.prefetch(wake, &mut rgba);
        });
        std::thread::sleep(wake.saturating_duration_since(Instant::now()).min(Duration::from_secs_f64(current.frame_time)));
    }
}

#[cfg(test)]
mod tests {
    use super::{Clip, Instant, Path, natural_cmp};

    /// The bundled clips are High profile with B-frames: every sample must come out as a frame
    /// (with per-decode flushing OpenH264 failed after ~9 frames and the clip cut to the next).
    /// Every bundled clip, so a re-encode that the decoder cannot read fails here, not on a player's PC.
    #[test]
    fn bundled_clip_decodes_every_frame() {
        for path in super::list_videos(Path::new("videos")) {
            let mut clip = Clip::open(&path, Instant::now()).unwrap();
            let mut rgba = Vec::new();
            let mut frames = 0;
            while clip.decode_next(&mut rgba).is_some() {
                frames += 1;
            }
            assert_eq!(frames, clip.samples, "{}", path.display());
        }
    }

    /// The bundled clips' SPS says BT.709 limited range (re-encodes must keep saying something
    /// this player reads); prints each so the report can quote it.
    #[test]
    fn bundled_clips_name_their_colour() {
        for path in super::list_videos(Path::new("videos")) {
            let clip = Clip::open(&path, Instant::now()).unwrap();
            println!("{}: {:?}", path.display(), clip.colour);
            assert_eq!(clip.colour, super::Colour { full_range: false, matrix: 1 }, "{}", path.display());
        }
    }

    #[test]
    fn limited_range_grey_and_bt709_red() {
        let colour = super::Colour::default();
        let (w, h) = (4, 2);
        let mut rgba = vec![0; w * h * 4];
        let mut chroma = Vec::new();
        let planes = |y: &'static [u8], u: &'static [u8], v: &'static [u8]| super::Planes { y, u, v, ys: 4, us: 2, vs: 2, w, h };
        super::yuv420_to_rgba(&planes(&[16, 235, 126, 126, 16, 235, 126, 126], &[128; 2], &[128; 2]), colour, &mut chroma, &mut rgba);
        assert_eq!(&rgba[..12], &[0, 0, 0, 255, 255, 255, 255, 255, 128, 128, 128, 255]);
        // BT.709 limited red (255,0,0) is Y 63, Cb 102, Cr 240.
        super::yuv420_to_rgba(&planes(&[63; 8], &[102; 2], &[240; 2]), colour, &mut chroma, &mut rgba);
        for px in rgba.chunks_exact(4) {
            assert!(px[0] >= 253 && px[1] <= 2 && px[2] <= 2, "{px:?}");
        }
    }

    #[test]
    fn simd_and_plain_conversion_agree_with_odd_sizes() {
        let (w, h) = (37, 9);
        let (cw, ch) = (19, 5);
        let y: Vec<u8> = (0..w * h).map(|i| (i * 37 % 256) as u8).collect();
        let u: Vec<u8> = (0..cw * ch).map(|i| (i * 91 % 256) as u8).collect();
        let v: Vec<u8> = (0..cw * ch).map(|i| (i * 53 % 256) as u8).collect();
        let planes = super::Planes { y: &y, u: &u, v: &v, ys: w, us: cw, vs: cw, w, h };
        let (mut a, mut b) = (vec![0; w * h * 4], vec![0; w * h * 4]);
        super::yuv420_to_rgba(&planes, super::Colour::default(), &mut Vec::new(), &mut a);
        super::convert_rows(&planes, super::Colour::default(), &mut vec![0; cw * 2 + w * 2], &mut b);
        assert_eq!(a, b);
    }

    /// Conversion cost per 720p frame, ours vs openh264's nearest-chroma SIMD path.
    /// `cargo test --release -- --ignored --nocapture convert_cost`
    #[test]
    #[ignore = "timing"]
    fn convert_cost() {
        use openh264::formats::YUVSource;
        let path = super::list_videos(Path::new("videos")).into_iter().next().unwrap();
        // One key frame, decoded with per-call flush so it comes out at once.
        let mut fresh = Clip::open(&path, Instant::now()).unwrap();
        let sample = fresh.reader.read_sample(fresh.track, 1).unwrap().unwrap();
        let mut packet = fresh.header.take().unwrap();
        let mut data: &[u8] = &sample.bytes;
        while data.len() > fresh.length_size {
            let len = data[..fresh.length_size].iter().fold(0usize, |acc, &b| (acc << 8) | usize::from(b));
            let end = (fresh.length_size + len).min(data.len());
            super::annex_b(&data[fresh.length_size..end], &mut packet);
            data = &data[end..];
        }
        let mut decoder = openh264::decoder::Decoder::new().unwrap();
        let yuv = decoder.decode(&packet).unwrap().unwrap();
        let (w, h) = yuv.dimensions();
        let (ys, us, vs) = yuv.strides();
        let planes = super::Planes { y: yuv.y(), u: yuv.u(), v: yuv.v(), ys, us, vs, w, h };
        let mut out = vec![0; w * h * 4];
        let mut chroma = Vec::new();
        let n = 200;
        let t = Instant::now();
        for _ in 0..n {
            yuv.write_rgba8(&mut out);
        }
        let old = t.elapsed() / n;
        let t = Instant::now();
        for _ in 0..n {
            super::yuv420_to_rgba(&planes, fresh.colour, &mut chroma, &mut out);
        }
        let new = t.elapsed() / n;
        println!("{w}x{h} convert: openh264 nearest {old:?}, bilinear {new:?} per frame");
    }

    /// Before/after stills: frame 90 of each clip cover-fit into 1920×1080 (a 1080p monitor in
    /// fullscreen), old pipeline (openh264 nearest chroma, BT.601, bilinear) vs new (bilinear
    /// chroma, the clip's matrix, Catmull-Rom). PNGs go to $NEWGEN_CAPTURE_DIR.
    /// `NEWGEN_CAPTURE_DIR=… cargo test --release -- --ignored capture_stills`
    #[test]
    #[ignore = "writes files"]
    fn capture_stills() {
        use openh264::formats::YUVSource;
        use skia_safe::{AlphaType, ColorType, Data, EncodedImageFormat, FilterMode, ImageInfo, MipmapMode, Paint, Rect, SamplingOptions, images, surfaces};
        let dir = std::path::PathBuf::from(std::env::var("NEWGEN_CAPTURE_DIR").expect("NEWGEN_CAPTURE_DIR"));
        std::fs::create_dir_all(&dir).unwrap();
        for path in super::list_videos(Path::new("videos")) {
            let mut clip = Clip::open(&path, Instant::now()).unwrap();
            let mut frames = 0;
            'samples: while clip.next_sample <= clip.samples {
                let sample = clip.reader.read_sample(clip.track, clip.next_sample).unwrap().unwrap();
                clip.next_sample += 1;
                let mut packet = clip.header.take().unwrap_or_default();
                let mut data: &[u8] = &sample.bytes;
                while data.len() > clip.length_size {
                    let len = data[..clip.length_size].iter().fold(0usize, |acc, &b| (acc << 8) | usize::from(b));
                    let end = (clip.length_size + len).min(data.len());
                    super::annex_b(&data[clip.length_size..end], &mut packet);
                    data = &data[end..];
                }
                let Ok(Some(yuv)) = clip.decoder.decode(&packet) else { continue };
                frames += 1;
                if frames < 90 {
                    continue;
                }
                let (w, h) = yuv.dimensions();
                let info = ImageInfo::new((w as i32, h as i32), ColorType::RGBA8888, AlphaType::Opaque, None);
                let mut old = vec![0; w * h * 4];
                yuv.write_rgba8(&mut old);
                let mut new = vec![0; w * h * 4];
                let (ys, us, vs) = yuv.strides();
                super::yuv420_to_rgba(&super::Planes { y: yuv.y(), u: yuv.u(), v: yuv.v(), ys, us, vs, w, h }, clip.colour, &mut Vec::new(), &mut new);
                let stem = path.file_stem().unwrap().to_string_lossy().to_string();
                for (name, pixels, sampling) in [
                    ("before", &old, SamplingOptions::new(FilterMode::Linear, MipmapMode::None)),
                    ("after", &new, crate::ui::app::cover_sampling(1.5)),
                ] {
                    let image = images::raster_from_data(&info, Data::new_copy(pixels), w * 4).unwrap();
                    let mut surface = surfaces::raster_n32_premul((1920, 1080)).unwrap();
                    surface.canvas().draw_image_rect_with_sampling_options(&image, None, Rect::from_wh(1920., 1080.), sampling, &Paint::default());
                    let png = surface.image_snapshot().encode(None, EncodedImageFormat::PNG, None).unwrap();
                    std::fs::write(dir.join(format!("{stem}-{name}.png")), png.as_bytes()).unwrap();
                }
                break 'samples;
            }
        }
    }

    #[test]
    fn play_order_compares_numbers_as_numbers() {
        let mut names = vec!["bg-10.mp4", "bg-2.mp4", "BG-1.mp4", "bg-02.mp4", "intro.mp4"];
        names.sort_by(|a, b| natural_cmp(a, b));
        assert_eq!(names, ["BG-1.mp4", "bg-2.mp4", "bg-02.mp4", "bg-10.mp4", "intro.mp4"]);
    }
}

