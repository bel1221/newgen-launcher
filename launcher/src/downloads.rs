//! Mods the launcher downloads from Modrinth on Play instead of shipping them, because their
//! licences don't allow rehosting (README "Mods"). The list is pinned in `config.json` →
//! `downloadedMods` (file name, `cdn.modrinth.com` address, sha512), so a file is only ever
//! accepted with exactly the bytes we tested.
//!
//! On Play: [`remove_dropped`] runs before the added-mod check (so a jar the launcher downloaded
//! earlier and the list no longer names is removed, not blamed on the player); the listed names
//! count as allowed in that check ([`allowed_names`]); then [`sync`] downloads what is missing or
//! has the wrong hash, [`PARALLEL`] at a time. A download of an optional mod that still fails
//! after retries never blocks Play: the game starts without that mod (and without any listed mod
//! that `requires` it). A `required` mod that fails stops Play (home.rs, [`blocking`]).

use std::collections::{BTreeMap, BTreeSet};
use std::future::Future;
use std::path::Path;
use std::sync::{Arc, Mutex};
use std::sync::atomic::{AtomicU64, Ordering};
use std::time::Duration;

use futures_util::StreamExt;

use serde::Deserialize;
use sha2::{Digest, Sha512};

use crate::sync::Progress;

/// Attempts per file before the game starts without it.
pub const ATTEMPTS: u32 = 3;

#[derive(Debug, Clone, PartialEq, Eq, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DownloadedMod {
    /// File name in the game's `mods` folder; a plain name, never a path.
    pub file: String,
    /// `https://cdn.modrinth.com/...`; any other host is refused.
    pub url: String,
    /// Hex sha512 of the exact file (Modrinth's `modrinth.index.json` value).
    pub sha512: String,
    /// Other entries' `file` names this mod can't load without (Particle Core needs
    /// fzzy_config). If one of them is missing after the downloads, this one is removed too,
    /// so the game never starts with a mod whose dependency failed to download.
    #[serde(default)]
    pub requires: Vec<String>,
    /// The game can't run as tested without it (Fabric API, Sodium, a library other mods load
    /// on): if it can't be downloaded, Play stops with [`crate::i18n::S::RequiredDownloadFailed`]
    /// instead of starting a broken game. Optional mods (false) never block Play.
    #[serde(default)]
    pub required: bool,
    /// Size in bytes (Modrinth's value): the progress bar's MB and the time budget. 0 = unknown.
    #[serde(default)]
    pub size: u64,
}

pub fn sha512_hex(data: &[u8]) -> String {
    Sha512::digest(data).iter().map(|b| format!("{b:02x}")).collect()
}

/// Whether `data` is the file the list pins (hex compared without regard to case).
pub fn hash_matches(data: &[u8], expected: &str) -> bool {
    let expected = expected.trim();
    expected.len() == 128 && sha512_hex(data).eq_ignore_ascii_case(expected)
}

/// A bare `.jar` file name: no folders, no `..`, nothing that could point outside `mods`.
fn plain_jar_name(name: &str) -> bool {
    !name.is_empty()
        && !name.contains(['/', '\\', ':'])
        && Path::new(name).file_name().is_some_and(|n| n == name)
        && name.to_ascii_lowercase().ends_with(".jar")
}

fn modrinth_cdn(url: &str) -> bool {
    url::Url::parse(url).is_ok_and(|u| u.scheme() == "https" && u.host_str() == Some("cdn.modrinth.com"))
}

/// An entry the launcher will act on. Anything else in the list is ignored (and logged once by
/// [`sync`]).
pub fn is_valid(entry: &DownloadedMod) -> bool {
    let hash = entry.sha512.trim();
    plain_jar_name(&entry.file)
        && modrinth_cdn(&entry.url)
        && hash.len() == 128
        && hash.chars().all(|c| c.is_ascii_hexdigit())
}

/// The file names that don't count as "added mods" (case kept exactly, as the bundled check does).
pub fn allowed_names(list: &[DownloadedMod]) -> BTreeSet<String> {
    list.iter().filter(|e| is_valid(e)).map(|e| e.file.clone()).collect()
}

/// A short name for the status line: the file name up to its first `-` ("entityculling").
pub fn display_name(file: &str) -> &str {
    let stem = file.strip_suffix(".jar").unwrap_or(file);
    stem.split('-').next().filter(|s| !s.is_empty()).unwrap_or(stem)
}

/// `{ file: sha512 }` of what the launcher downloaded and left in `mods` last time.
fn read_record(record_file: &Path) -> BTreeMap<String, String> {
    std::fs::read(record_file).ok().and_then(|bytes| serde_json::from_slice(&bytes).ok()).unwrap_or_default()
}

/// Removes jars this launcher downloaded earlier that the list no longer names, if they still
/// hold the bytes it downloaded (a different file under that name is left alone, and the
/// added-mod check then reports it). Also clears `.part` files a crashed download left. Runs
/// before [`crate::mods::install_mods`]. Fails only when a file can't be removed (the game is
/// probably running and holds it open).
pub fn remove_dropped(mods_dir: &Path, list: &[DownloadedMod], record_file: &Path) -> Result<(), String> {
    let locked = |err: std::io::Error| format!("{} ({err})", crate::i18n::tr(crate::i18n::S::ModsLocked));
    let allowed = allowed_names(list);
    for name in &allowed {
        let _ = std::fs::remove_file(mods_dir.join(format!("{name}.part")));
    }
    let record = read_record(record_file);
    let mut kept = BTreeMap::new();
    for (name, hash) in record.iter() {
        if allowed.contains(name) {
            kept.insert(name.clone(), hash.clone());
            continue;
        }
        // file_name: the record can never point outside mods
        let Some(base) = Path::new(name).file_name() else { continue };
        let file = mods_dir.join(base);
        if !file.is_file() {
            continue; // already gone
        }
        // Unreadable: held open by the game; don't let it fall through to "added"
        let data = std::fs::read(&file).map_err(locked)?;
        if hash_matches(&data, hash) {
            std::fs::remove_file(&file).map_err(locked)?; // still the jar we downloaded
        }
    }
    if kept.len() != record.len() {
        write_record(record_file, &kept);
    }
    Ok(())
}

/// Atomic: a crash mid-write never leaves a half-written record (it would forget what is ours).
fn write_record(record_file: &Path, record: &BTreeMap<String, String>) {
    if let Some(parent) = record_file.parent() {
        let _ = std::fs::create_dir_all(parent);
    }
    let tmp = record_file.with_extension("json.tmp");
    let written = std::fs::write(&tmp, serde_json::to_vec_pretty(record).unwrap_or_default())
        .and_then(|()| std::fs::rename(&tmp, record_file));
    if let Err(err) = written {
        let _ = std::fs::remove_file(&tmp);
        tracing::warn!("could not write {}: {err}", record_file.display());
    }
}

/// Entries whose `requires` names a file that isn't present, repeated until stable (a chain of
/// requirements falls together). Returns the names removed from `present`, in list order.
pub fn prune_unmet(list: &[DownloadedMod], present: &mut BTreeSet<String>) -> Vec<String> {
    let mut removed = Vec::new();
    loop {
        let unmet: Vec<String> = list
            .iter()
            .filter(|e| present.contains(&e.file) && e.requires.iter().any(|r| !present.contains(r)))
            .map(|e| e.file.clone())
            .collect();
        if unmet.is_empty() {
            return removed;
        }
        for name in unmet {
            present.remove(&name);
            removed.push(name);
        }
    }
}

/// Largest file accepted (the pinned jars are 0.02–25 MB).
pub const MAX_BYTES: u64 = 64 * 1024 * 1024;
/// Downloads running at once.
pub const PARALLEL: usize = 3;
/// Fixed part of every time limit (DNS, connect, TLS, a slow start).
pub const BASE_TIME: Duration = Duration::from_secs(60);
/// Slowest connection the whole list must still fit on (256 KiB/s, ~2 Mbit/s): the total budget
/// is [`BASE_TIME`] + the list's bytes at this rate (~130 MB → ~9.5 min).
pub const MIN_RATE: u64 = 256 * 1024;
/// One request may share the line with the other [`PARALLEL`] ones, so it gets a slower rate.
pub const MIN_RATE_PER_REQUEST: u64 = 64 * 1024;

/// Ceiling for all downloads on one Play; after it optional mods are skipped and a missing
/// required one stops Play.
pub fn total_budget(list: &[DownloadedMod]) -> Duration {
    BASE_TIME + Duration::from_secs(list.iter().map(|e| e.size).sum::<u64>() / MIN_RATE)
}

/// Ceiling for one attempt at one file.
pub fn request_budget(entry: &DownloadedMod) -> Duration {
    BASE_TIME + Duration::from_secs(entry.size / MIN_RATE_PER_REQUEST)
}

/// The skips that must stop Play: a required mod the game would start without.
pub fn blocking<'a>(list: &[DownloadedMod], skipped: &'a [Skipped]) -> Vec<&'a Skipped> {
    skipped.iter().filter(|s| list.iter().any(|e| e.required && e.file == s.file)).collect()
}

/// The real download: one GET, streamed with a size cap; adds every byte received to `received`
/// (the progress bar).
pub async fn fetch(client: reqwest::Client, url: String, received: Arc<AtomicU64>) -> Result<Vec<u8>, String> {
    let mut response = client.get(&url).send().await.map_err(|e| e.to_string())?;
    if !response.status().is_success() {
        return Err(format!("HTTP {}", response.status()));
    }
    if response.content_length().is_some_and(|len| len > MAX_BYTES) {
        return Err("file too large".into());
    }
    let mut data = Vec::new();
    while let Some(chunk) = response.chunk().await.map_err(|e| e.to_string())? {
        if data.len() as u64 + chunk.len() as u64 > MAX_BYTES {
            return Err("file too large".into());
        }
        data.extend_from_slice(&chunk);
        received.fetch_add(chunk.len() as u64, Ordering::Relaxed);
    }
    Ok(data)
}

/// Redirects are followed only to https on cdn.modrinth.com (at most 5).
fn redirect_allowed(url: &url::Url, hops: usize) -> bool {
    hops < 5 && modrinth_cdn(url.as_str())
}

pub fn http_client() -> Result<reqwest::Client, String> {
    reqwest::Client::builder()
        .connect_timeout(Duration::from_secs(15))
        // A stalled transfer ends here; the whole attempt is capped by request_budget in sync
        .read_timeout(Duration::from_secs(30))
        .redirect(reqwest::redirect::Policy::custom(|attempt| {
            if redirect_allowed(attempt.url(), attempt.previous().len()) {
                attempt.follow()
            } else {
                attempt.error("redirect away from cdn.modrinth.com refused")
            }
        }))
        .user_agent(concat!("NewgenLauncher/", env!("CARGO_PKG_VERSION")))
        .build()
        .map_err(|e| e.to_string())
}

/// Why the game starts without a listed mod (EN/VI text via [`SkipReason::text`]).
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SkipReason {
    /// The config.json entry is not a plain jar name, a cdn.modrinth.com address and a sha512
    Invalid,
    /// Every attempt failed (offline, HTTP error, too large)
    Failed,
    /// Downloaded, but the sha512 did not match
    Corrupt,
    /// A mod it `requires` is missing
    RequiresMissing,
    /// The download time budget ran out
    OutOfTime,
}

impl SkipReason {
    pub fn text(self) -> crate::i18n::S {
        use crate::i18n::S;
        match self {
            Self::Invalid => S::SkipInvalid,
            Self::Failed => S::SkipFailed,
            Self::Corrupt => S::SkipCorrupt,
            Self::RequiresMissing => S::SkipRequires,
            Self::OutOfTime => S::SkipOutOfTime,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Skipped {
    pub file: String,
    pub reason: SkipReason,
    /// The underlying error, for the log only (English, from the HTTP or file system layer)
    pub detail: String,
}

/// Removes every listed file that is not in `present` (a wrong copy, or a mod whose requirement
/// is missing). Fails when one is still there afterwards: a jar we couldn't verify must never
/// reach the game, so Play stops with the "close Minecraft" message.
fn remove_unverified(mods_dir: &Path, valid: &[&DownloadedMod], present: &BTreeSet<String>) -> Result<(), String> {
    for entry in valid.iter().filter(|e| !present.contains(&e.file)) {
        let file = mods_dir.join(&entry.file);
        if std::fs::symlink_metadata(&file).is_err() {
            continue; // nothing there
        }
        let removed = if file.is_dir() { std::fs::remove_dir_all(&file) } else { std::fs::remove_file(&file) };
        if std::fs::symlink_metadata(&file).is_ok() {
            let why = removed.err().map(|e| e.to_string()).unwrap_or_default();
            return Err(crate::i18n::trf(crate::i18n::S::ModCopyStuck, &[&entry.file, &why]));
        }
    }
    Ok(())
}

/// Puts every listed mod in `mods_dir` with its pinned hash: present and matching files are kept,
/// the others are downloaded, [`PARALLEL`] at a time (up to [`ATTEMPTS`] tries each, `retry_delay`
/// × attempt apart, each within [`request_budget`], all before `deadline`), and checked before they
/// replace the old file. Progress is reported as MB received of the MB missing. A download failure
/// never fails this: it returns a [`Skipped`] for every mod the game would start without (the
/// caller stops Play when one of them is `required`, see [`blocking`]) and removes whatever sits
/// under that name. It fails only when such a file can't be removed.
pub async fn sync<F, Fut>(
    mods_dir: &Path,
    list: &[DownloadedMod],
    record_file: &Path,
    retry_delay: Duration,
    deadline: tokio::time::Instant,
    get: F,
    on_progress: impl FnMut(Progress),
) -> Result<Vec<Skipped>, String>
where
    F: Fn(String, Arc<AtomicU64>) -> Fut,
    Fut: Future<Output = Result<Vec<u8>, String>>,
{
    use crate::i18n::{S, tr, trf};
    let skip = |file: &str, reason, detail: String| Skipped { file: file.to_string(), reason, detail };
    let mut skipped: Vec<Skipped> =
        list.iter().filter(|e| !is_valid(e)).map(|e| skip(&e.file, SkipReason::Invalid, String::new())).collect();
    let valid: Vec<&DownloadedMod> = list.iter().filter(|e| is_valid(e)).collect();
    if valid.is_empty() {
        return Ok(skipped);
    }
    if let Err(err) = tokio::fs::create_dir_all(mods_dir).await {
        skipped.extend(valid.iter().map(|e| skip(&e.file, SkipReason::Failed, err.to_string())));
        return Ok(skipped); // no mods folder: nothing unverified can be in it
    }

    // What is already right stays (one read + sha512 per file, ~130 MB on a full pack)
    let mut present = BTreeSet::new();
    let mut missing: Vec<&DownloadedMod> = Vec::new();
    for entry in &valid {
        let dest = mods_dir.join(&entry.file);
        if tokio::fs::read(&dest).await.is_ok_and(|data| hash_matches(&data, &entry.sha512)) {
            present.insert(entry.file.clone());
        } else {
            missing.push(entry);
        }
    }

    // Progress: bytes of finished files + what the running attempts have received so far
    let total_bytes: u64 = missing.iter().map(|e| e.size).sum();
    let total_files = missing.len() as u64;
    let done_bytes = AtomicU64::new(0);
    let done_files = AtomicU64::new(0);
    let running: Mutex<BTreeMap<String, Arc<AtomicU64>>> = Mutex::new(BTreeMap::new());
    let on_progress = Mutex::new(on_progress);
    let report = || {
        let received: u64 = running.lock().unwrap().values().map(|c| c.load(Ordering::Relaxed)).sum();
        let (done, files) = (done_bytes.load(Ordering::Relaxed), done_files.load(Ordering::Relaxed));
        let bytes = (done + received).min(total_bytes);
        let mb = |b: u64| format!("{:.1}", b as f64 / 1_000_000.0);
        let (current, total) = if total_bytes > 0 { (bytes, total_bytes) } else { (files, total_files) };
        let task = trf(S::DownloadingMods, &[&mb(bytes), &mb(total_bytes), &files, &total_files]);
        (on_progress.lock().unwrap())(Progress { task, current, total });
    };
    let (get, running, done_bytes, done_files, report) = (&get, &running, &done_bytes, &done_files, &report);

    let missing_ref = &missing;
    let one = move |index: usize| async move {
        let entry: &DownloadedMod = missing_ref[index];
        let dest = mods_dir.join(&entry.file);
        let (mut reason, mut detail) = (SkipReason::Failed, String::new());
        for attempt in 1..=ATTEMPTS {
            let now = tokio::time::Instant::now();
            if now >= deadline {
                (reason, detail) = (SkipReason::OutOfTime, String::new());
                break;
            }
            let received = Arc::new(AtomicU64::new(0));
            running.lock().unwrap().insert(entry.file.clone(), received.clone());
            report();
            let limit = (deadline - now).min(request_budget(entry));
            let result = tokio::time::timeout(limit, get(entry.url.clone(), received)).await;
            running.lock().unwrap().remove(&entry.file);
            match result {
                Err(_) if tokio::time::Instant::now() >= deadline => {
                    (reason, detail) = (SkipReason::OutOfTime, String::new());
                    break;
                }
                Err(_) => (reason, detail) = (SkipReason::Failed, "timed out".into()),
                Ok(Ok(data)) if hash_matches(&data, &entry.sha512) => {
                    // Via a temporary name, so a half-written jar never sits under the real one
                    let part = mods_dir.join(format!("{}.part", entry.file));
                    let written = match tokio::fs::write(&part, &data).await {
                        Ok(()) => tokio::fs::rename(&part, &dest).await,
                        Err(err) => Err(err),
                    };
                    match written {
                        Ok(()) => {
                            done_bytes.fetch_add(entry.size, Ordering::Relaxed);
                            done_files.fetch_add(1, Ordering::Relaxed);
                            report();
                            return (index, None);
                        }
                        Err(err) => {
                            let _ = tokio::fs::remove_file(&part).await;
                            (reason, detail) = (SkipReason::Failed, err.to_string());
                        }
                    }
                }
                Ok(Ok(_)) => (reason, detail) = (SkipReason::Corrupt, "sha512 does not match".into()),
                Ok(Err(err)) => (reason, detail) = (SkipReason::Failed, err),
            }
            if attempt < ATTEMPTS && !retry_delay.is_zero() {
                let wait = (retry_delay * attempt).min(deadline.saturating_duration_since(tokio::time::Instant::now()));
                tokio::time::sleep(wait).await;
            }
        }
        (index, Some((reason, detail)))
    };
    let mut results: Vec<(usize, Option<(SkipReason, String)>)> =
        futures_util::stream::iter((0..missing.len()).map(one)).buffer_unordered(PARALLEL).collect().await;
    results.sort_by_key(|(index, _)| *index); // skips in list order, whatever finished first
    for (index, failure) in results {
        match failure {
            None => drop(present.insert(missing[index].file.clone())),
            Some((reason, detail)) => skipped.push(skip(&missing[index].file, reason, detail)),
        }
    }

    let owned: Vec<DownloadedMod> = valid.iter().map(|e| (*e).clone()).collect();
    for name in prune_unmet(&owned, &mut present) {
        skipped.push(skip(&name, SkipReason::RequiresMissing, String::new()));
    }

    // Remember what is ours, so remove_dropped can clear it once the list drops it. Keep old
    // entries the list dropped but remove_dropped couldn't clear yet.
    let mut record: BTreeMap<String, String> =
        read_record(record_file).into_iter().filter(|(name, _)| !owned.iter().any(|e| &e.file == name)).collect();
    for entry in &valid {
        if present.contains(&entry.file) {
            record.insert(entry.file.clone(), entry.sha512.trim().to_ascii_lowercase());
        }
    }
    write_record(record_file, &record);

    // Start without the rest: nothing unverified stays under a listed name
    remove_unverified(mods_dir, &valid, &present)?;
    let total = valid.len() as u64;
    (on_progress.into_inner().unwrap())(Progress { task: tr(S::FilesUpToDate).into(), current: total, total });
    Ok(skipped)
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::cell::Cell;
    use std::fs;

    fn entry(file: &str, content: &[u8]) -> DownloadedMod {
        DownloadedMod {
            file: file.into(),
            url: format!("https://cdn.modrinth.com/data/x/versions/y/{file}"),
            sha512: sha512_hex(content),
            requires: Vec::new(),
            required: false,
            size: content.len() as u64,
        }
    }

    fn tmp(tag: &str) -> std::path::PathBuf {
        std::env::temp_dir().join(format!("newgen-dl-{tag}-{}", uuid::Uuid::new_v4()))
    }

    fn names(dir: &Path) -> Vec<String> {
        let mut n: Vec<_> = fs::read_dir(dir).unwrap().map(|e| e.unwrap().file_name().to_string_lossy().into_owned()).collect();
        n.sort();
        n
    }

    #[test]
    fn sha512_known_value_and_hash_check() {
        assert_eq!(
            sha512_hex(b"abc"),
            "ddaf35a193617abacc417349ae20413112e6fa4e89a97ea20a9eeee64b55d39a2192992a274fc1a836ba3c23a3feebbd454d4423643ce80e2a9ac94fa54ca49f"
        );
        let good = sha512_hex(b"jar");
        assert!(hash_matches(b"jar", &good));
        assert!(hash_matches(b"jar", &good.to_ascii_uppercase()));
        assert!(hash_matches(b"jar", &format!(" {good}\n")));
        assert!(!hash_matches(b"jar!", &good));
        assert!(!hash_matches(b"jar", &good[..64])); // a truncated hash never matches
        assert!(!hash_matches(b"", ""));
    }

    #[test]
    fn only_plain_names_and_the_modrinth_cdn_are_allowed() {
        let ok = entry("a.jar", b"A");
        assert!(is_valid(&ok));
        let bad = |f: &dyn Fn(&mut DownloadedMod)| {
            let mut e = ok.clone();
            f(&mut e);
            is_valid(&e)
        };
        assert!(!bad(&|e| e.file = "../a.jar".into()));
        assert!(!bad(&|e| e.file = "sub/a.jar".into()));
        assert!(!bad(&|e| e.file = r"sub\a.jar".into()));
        assert!(!bad(&|e| e.file = "C:a.jar".into()));
        assert!(!bad(&|e| e.file = "a.zip".into()));
        assert!(!bad(&|e| e.file = String::new()));
        assert!(!bad(&|e| e.url = "http://cdn.modrinth.com/a.jar".into()));
        assert!(!bad(&|e| e.url = "https://example.com/a.jar".into()));
        assert!(!bad(&|e| e.url = "https://cdn.modrinth.com.evil.net/a.jar".into()));
        assert!(!bad(&|e| e.sha512 = "zz".repeat(64)));
        assert!(!bad(&|e| e.sha512 = "ab".into()));

        let mut evil = ok.clone();
        evil.file = "../evil.jar".into();
        let allowed = allowed_names(&[ok.clone(), entry("b.jar", b"B"), evil]);
        assert_eq!(allowed.into_iter().collect::<Vec<_>>(), ["a.jar", "b.jar"]);
    }

    #[test]
    fn listed_names_are_not_added_mods() {
        let root = tmp("allowed");
        let (bundled, mods, record) = (root.join("bundled"), root.join("mods"), root.join("r.json"));
        fs::create_dir_all(&bundled).unwrap();
        fs::create_dir_all(&mods).unwrap();
        fs::write(bundled.join("a.jar"), "A").unwrap();
        fs::write(mods.join("dl.jar"), "D").unwrap();
        fs::write(mods.join("cheat.jar"), "X").unwrap();
        let allowed = allowed_names(&[entry("dl.jar", b"D")]);
        assert_eq!(crate::mods::added_mods(&bundled, &mods, &allowed), ["cheat.jar"]);
        assert_eq!(crate::mods::added_mods(&bundled, &mods, &BTreeSet::new()), ["cheat.jar", "dl.jar"]);
        fs::remove_file(mods.join("cheat.jar")).unwrap();
        assert!(crate::mods::install_mods(&bundled, &mods, &record, &allowed).is_ok());
        assert_eq!(names(&mods), ["a.jar", "dl.jar"]); // the downloaded jar is kept
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn requirements_fall_together() {
        let mut core = entry("particle_core.jar", b"P");
        core.requires = vec!["fzzy_config.jar".into()];
        let mut addon = entry("addon.jar", b"X");
        addon.requires = vec!["particle_core.jar".into()];
        let list = [entry("fzzy_config.jar", b"F"), core, addon, entry("entityculling.jar", b"E")];
        let mut present: BTreeSet<String> = ["particle_core.jar", "addon.jar", "entityculling.jar"].map(String::from).into();
        assert_eq!(prune_unmet(&list, &mut present), ["particle_core.jar", "addon.jar"]);
        assert_eq!(present.into_iter().collect::<Vec<_>>(), ["entityculling.jar"]);
        let mut all: BTreeSet<String> = list.iter().map(|e| e.file.clone()).collect();
        assert!(prune_unmet(&list, &mut all).is_empty());
    }

    fn later() -> tokio::time::Instant {
        tokio::time::Instant::now() + Duration::from_secs(60)
    }

    fn block_on<T>(f: impl Future<Output = T>) -> T {
        tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap().block_on(f)
    }

    #[test]
    fn downloads_missing_and_wrong_files_and_retries() {
        let root = tmp("sync");
        let (mods, record) = (root.join("mods"), root.join("r.json"));
        fs::create_dir_all(&mods).unwrap();
        let list = [entry("a.jar", b"A"), entry("b.jar", b"B")];
        fs::write(mods.join("a.jar"), "A").unwrap(); // already right: not fetched
        fs::write(mods.join("b.jar"), "tampered").unwrap(); // wrong hash: replaced
        let calls = Cell::new(0);
        let skipped = block_on(sync(&mods, &list, &record, Duration::ZERO, later(), |url, _| {
            calls.set(calls.get() + 1);
            let n = calls.get();
            async move {
                assert!(url.ends_with("/b.jar"));
                match n {
                    1 => Err("offline".to_string()),
                    2 => Ok(b"corrupt".to_vec()),
                    _ => Ok(b"B".to_vec()),
                }
            }
        }, |_| {})).unwrap();
        assert!(skipped.is_empty(), "{skipped:?}");
        assert_eq!(calls.get(), 3);
        assert_eq!(fs::read_to_string(mods.join("b.jar")).unwrap(), "B");
        assert_eq!(names(&mods), ["a.jar", "b.jar"]);
        let rec: BTreeMap<String, String> = serde_json::from_slice(&fs::read(&record).unwrap()).unwrap();
        assert_eq!(rec.keys().collect::<Vec<_>>(), ["a.jar", "b.jar"]);
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn offline_starts_without_them_and_never_fails() {
        let root = tmp("offline");
        let (mods, record) = (root.join("mods"), root.join("r.json"));
        fs::create_dir_all(&mods).unwrap();
        let mut core = entry("particle_core.jar", b"P");
        core.requires = vec!["fzzy_config.jar".into()];
        let list = [entry("fzzy_config.jar", b"F"), core];
        fs::write(mods.join("particle_core.jar"), "P").unwrap(); // present, but its library won't come
        fs::write(mods.join("fzzy_config.jar"), "old").unwrap(); // wrong copy: must not stay
        let calls = Cell::new(0);
        let skipped = block_on(sync(&mods, &list, &record, Duration::ZERO, later(), |_, _| {
            calls.set(calls.get() + 1);
            async { Err::<Vec<u8>, _>("offline".to_string()) }
        }, |_| {})).unwrap();
        assert_eq!(calls.get(), ATTEMPTS as usize);
        let skipped: Vec<_> = skipped.into_iter().map(|s| (s.file, s.reason)).collect();
        assert_eq!(skipped, [
            ("fzzy_config.jar".to_string(), SkipReason::Failed),
            ("particle_core.jar".to_string(), SkipReason::RequiresMissing),
        ]);
        assert!(names(&mods).is_empty());
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn dropped_entries_are_removed_but_not_foreign_files() {
        let root = tmp("dropped");
        let (bundled, mods, record) = (root.join("bundled"), root.join("mods"), root.join("r.json"));
        fs::create_dir_all(&bundled).unwrap();
        fs::create_dir_all(&mods).unwrap();
        fs::write(bundled.join("a.jar"), "A").unwrap();
        let old = [entry("old.jar", b"O"), entry("keep.jar", b"K"), entry("swapped.jar", b"S")];
        fs::write(mods.join("old.jar"), "O").unwrap();
        fs::write(mods.join("keep.jar"), "K").unwrap();
        fs::write(mods.join("swapped.jar"), "S").unwrap();
        assert!(block_on(sync(&mods, &old, &record, Duration::ZERO, later(), |_, _| async { Err("no".to_string()) }, |_| {})).unwrap().is_empty());

        // The next launcher drops old.jar and swapped.jar; the player replaced swapped.jar meanwhile
        fs::write(mods.join("swapped.jar"), "player's own").unwrap();
        fs::write(mods.join("keep.jar.part"), "half").unwrap();
        let new = [entry("keep.jar", b"K")];
        remove_dropped(&mods, &new, &record).unwrap();
        assert_eq!(names(&mods), ["keep.jar", "swapped.jar"]);
        let allowed = allowed_names(&new);
        // The foreign file under a dropped name is the player's: reported, never deleted
        assert!(matches!(crate::mods::install_mods(&bundled, &mods, &root.join("i.json"), &allowed),
            Err(crate::mods::ModsError::Added(n)) if n == ["swapped.jar"]));
        let rec: BTreeMap<String, String> = serde_json::from_slice(&fs::read(&record).unwrap()).unwrap();
        assert_eq!(rec.keys().collect::<Vec<_>>(), ["keep.jar"]);
        fs::remove_dir_all(&root).unwrap();
    }

    // A wrong copy under a listed name that can't be removed must stop Play, not reach the game
    #[cfg(windows)]
    #[test]
    fn a_wrong_copy_that_cannot_be_removed_aborts() {
        use std::os::windows::fs::OpenOptionsExt;
        let root = tmp("stuck");
        let (mods, record) = (root.join("mods"), root.join("r.json"));
        fs::create_dir_all(&mods).unwrap();
        let list = [entry("a.jar", b"A")];
        fs::write(mods.join("a.jar"), "renamed cheat").unwrap();
        // Like Java holding a jar: read sharing only, no delete sharing
        let hold = fs::OpenOptions::new().read(true).share_mode(1).open(mods.join("a.jar")).unwrap();
        let offline = |_: String, _: Arc<AtomicU64>| async { Err::<Vec<u8>, _>("offline".to_string()) };
        let result = block_on(sync(&mods, &list, &record, Duration::ZERO, later(), offline, |_| {}));
        assert!(matches!(&result, Err(msg) if msg.contains("a.jar")), "{result:?}");
        drop(hold);
        let skipped = block_on(sync(&mods, &list, &record, Duration::ZERO, later(), offline, |_| {})).unwrap();
        assert_eq!(skipped.len(), 1);
        assert!(names(&mods).is_empty());
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn the_time_budget_ends_a_hung_download() {
        let root = tmp("budget");
        let (mods, record) = (root.join("mods"), root.join("r.json"));
        let list = [entry("a.jar", b"A"), entry("b.jar", b"B")];
        let calls = Cell::new(0);
        let started = std::time::Instant::now();
        let deadline = tokio::time::Instant::now() + Duration::from_millis(200);
        let skipped = block_on(sync(&mods, &list, &record, Duration::from_secs(5), deadline, |_, _| {
            calls.set(calls.get() + 1);
            std::future::pending::<Result<Vec<u8>, String>>()
        }, |_| {}))
        .unwrap();
        assert!(started.elapsed() < Duration::from_secs(3));
        assert_eq!(calls.get(), 2); // both start at once (PARALLEL), neither gets past the budget
        assert_eq!(skipped.iter().map(|s| s.reason).collect::<Vec<_>>(), [SkipReason::OutOfTime, SkipReason::OutOfTime]);
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn downloads_run_in_parallel_with_byte_progress() {
        let root = tmp("parallel");
        let (mods, record) = (root.join("mods"), root.join("r.json"));
        let contents: Vec<Vec<u8>> = (0..7u8).map(|i| vec![i; 1000 + i as usize]).collect();
        let list: Vec<_> = contents.iter().enumerate().map(|(i, c)| entry(&format!("m{i}.jar"), c)).collect();
        fs::create_dir_all(&mods).unwrap();
        fs::write(mods.join("m0.jar"), &contents[0]).unwrap(); // already there: not counted
        let (now, most) = (Cell::new(0), Cell::new(0));
        let progress = std::cell::RefCell::new(Vec::new());
        let skipped = block_on(sync(&mods, &list, &record, Duration::ZERO, later(), |url, received| {
            let i: usize = url.rsplit('/').next().unwrap()[1..2].parse().unwrap();
            let data = contents[i].clone();
            let (now, most) = (&now, &most);
            async move {
                now.set(now.get() + 1);
                most.set(most.get().max(now.get()));
                tokio::time::sleep(Duration::from_millis(20)).await;
                received.fetch_add(data.len() as u64, Ordering::Relaxed);
                now.set(now.get() - 1);
                Ok(data)
            }
        }, |p| progress.borrow_mut().push((p.current, p.total)))).unwrap();
        assert!(skipped.is_empty(), "{skipped:?}");
        assert_eq!(most.get(), PARALLEL);
        assert_eq!(names(&mods).len(), 7);
        let progress = progress.into_inner();
        let missing: u64 = contents[1..].iter().map(|c| c.len() as u64).sum();
        // Bytes of the 6 missing files, never above the total, ending complete
        assert!(progress[..progress.len() - 1].iter().all(|&(cur, tot)| tot == missing && cur <= tot), "{progress:?}");
        assert_eq!(progress[progress.len() - 2], (missing, missing));
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn only_a_failed_required_mod_blocks_play() {
        let root = tmp("required");
        let (mods, record) = (root.join("mods"), root.join("r.json"));
        let mut core = entry("fabric-api.jar", b"F");
        core.required = true;
        let list = [core, entry("optional.jar", b"O")];
        let offline = |_: String, _: Arc<AtomicU64>| async { Err::<Vec<u8>, _>("offline".to_string()) };
        let skipped = block_on(sync(&mods, &list, &record, Duration::ZERO, later(), offline, |_| {})).unwrap();
        assert_eq!(skipped.len(), 2);
        let stops: Vec<_> = blocking(&list, &skipped).into_iter().map(|s| s.file.as_str()).collect();
        assert_eq!(stops, ["fabric-api.jar"]);
        // Only the optional one missing: Play goes on
        fs::write(mods.join("fabric-api.jar"), "F").unwrap();
        let skipped = block_on(sync(&mods, &list, &record, Duration::ZERO, later(), offline, |_| {})).unwrap();
        assert_eq!(skipped.len(), 1);
        assert!(blocking(&list, &skipped).is_empty());
        fs::remove_dir_all(&root).unwrap();
        assert!(!crate::i18n::Lang::Vi.text(crate::i18n::S::RequiredDownloadFailed).is_empty());
    }

    // 0.2 shipped sodium.jar in mods\ and recorded it as bundled; 0.3 downloads it instead. An
    // existing player keeps the file (no download, not blamed as added), and it moves records.
    #[test]
    fn a_jar_that_was_bundled_becomes_a_download_without_refetching() {
        let root = tmp("migrate");
        let (old_bundled, bundled, mods) = (root.join("old"), root.join("new"), root.join("mods"));
        let (installed, record) = (root.join("installed.json"), root.join("downloaded.json"));
        for d in [&old_bundled, &bundled, &mods] {
            fs::create_dir_all(d).unwrap();
        }
        fs::write(old_bundled.join("client.jar"), "C").unwrap();
        fs::write(old_bundled.join("sodium.jar"), "S").unwrap();
        fs::write(bundled.join("client.jar"), "C").unwrap();
        assert!(crate::mods::install_mods(&old_bundled, &mods, &installed, &BTreeSet::new()).is_ok());
        let list = [entry("sodium.jar", b"S")];
        remove_dropped(&mods, &list, &record).unwrap();
        assert!(crate::mods::install_mods(&bundled, &mods, &installed, &allowed_names(&list)).is_ok());
        assert_eq!(names(&mods), ["client.jar", "sodium.jar"]);
        let skipped = block_on(sync(&mods, &list, &record, Duration::ZERO, later(), |_, _| -> std::future::Ready<Result<Vec<u8>, String>> { panic!("already there: must not download") }, |_| {}))
        .unwrap();
        assert!(skipped.is_empty());
        assert_eq!(read_record(&record).keys().collect::<Vec<_>>(), ["sodium.jar"]);
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn time_budgets_scale_with_size() {
        let mut big = entry("big.jar", b"B");
        big.size = 25 * 1024 * 1024;
        assert_eq!(request_budget(&big), BASE_TIME + Duration::from_secs(400));
        assert_eq!(total_budget(&[big.clone()]), BASE_TIME + Duration::from_secs(100));
        assert_eq!(total_budget(&[]), BASE_TIME);
        // The shipped pack fits a ~2 Mbit/s line, and the budget stays under a quarter hour
        let pack = total_budget(&crate::config::config().downloaded_mods);
        assert!(pack > Duration::from_secs(300) && pack < Duration::from_secs(900), "{pack:?}");
    }

    #[test]
    fn short_names_for_the_status_line() {
        assert_eq!(display_name("entityculling-fabric-1.12.2-mc1.21.11.jar"), "entityculling");
        assert_eq!(display_name("fzzy_config-0.7.7+1.21.11.jar"), "fzzy_config");
        assert_eq!(display_name("plain.jar"), "plain");
        assert_eq!(display_name("-odd.jar"), "-odd");
    }

    #[test]
    fn redirects_stay_on_the_modrinth_cdn() {
        let url = |s: &str| url::Url::parse(s).unwrap();
        assert!(redirect_allowed(&url("https://cdn.modrinth.com/data/x/a.jar"), 0));
        assert!(!redirect_allowed(&url("https://cdn.modrinth.com/data/x/a.jar"), 5));
        assert!(!redirect_allowed(&url("http://cdn.modrinth.com/data/x/a.jar"), 0));
        assert!(!redirect_allowed(&url("https://evil.example/a.jar"), 0));
    }

    #[test]
    fn record_is_written_whole() {
        let root = tmp("record");
        let record = root.join("sub").join("r.json");
        let mut map = BTreeMap::new();
        map.insert("a.jar".to_string(), "x".to_string());
        write_record(&record, &map);
        map.insert("b.jar".to_string(), "y".to_string());
        write_record(&record, &map); // replaces the existing file
        assert_eq!(read_record(&record), map);
        assert_eq!(names(&root.join("sub")), ["r.json"]); // no .tmp left
        fs::remove_dir_all(&root).unwrap();
    }

    #[test]
    fn every_skip_reason_has_both_languages() {
        for r in [SkipReason::Invalid, SkipReason::Failed, SkipReason::Corrupt, SkipReason::RequiresMissing, SkipReason::OutOfTime] {
            assert!(!crate::i18n::Lang::En.text(r.text()).is_empty());
            assert!(!crate::i18n::Lang::Vi.text(r.text()).is_empty());
        }
    }

    #[test]
    fn shipped_list_is_valid() {
        let list = &crate::config::config().downloaded_mods;
        assert!(!list.is_empty());
        for name in ["fabric-api-", "sodium-fabric-", "fabric-language-kotlin-"] {
            assert!(list.iter().any(|e| e.file.starts_with(name) && e.required), "{name} must be required");
        }
        for e in list {
            assert!(is_valid(e), "{e:?}");
            assert!(e.size > 0 && e.size <= MAX_BYTES, "{} size", e.file);
            // A required mod can't wait on an optional one that may be pruned
            for r in &e.requires {
                assert!(!e.required || list.iter().any(|o| &o.file == r && o.required), "{} requires optional {r}", e.file);
            }
            for r in &e.requires {
                assert!(list.iter().any(|o| &o.file == r), "{} requires unknown {r}", e.file);
            }
        }
    }
}
