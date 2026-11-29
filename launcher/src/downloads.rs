//! Mods the launcher downloads from Modrinth on Play instead of shipping them, because their
//! licences don't allow rehosting (README "Mods"). The list is pinned in `config.json` →
//! `downloadedMods` (file name, `cdn.modrinth.com` address, sha512), so a file is only ever
//! accepted with exactly the bytes we tested.
//!
//! On Play: [`remove_dropped`] runs before the added-mod check (so a jar the launcher downloaded
//! earlier and the list no longer names is removed, not blamed on the player); the listed names
//! count as allowed in that check ([`allowed_names`]); then [`sync`] downloads what is missing or
//! has the wrong hash. A download that still fails after retries never blocks Play: the game
//! starts without that mod (and without any listed mod that `requires` it).

use std::collections::{BTreeMap, BTreeSet};
use std::future::Future;
use std::path::Path;
use std::time::Duration;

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

fn write_record(record_file: &Path, record: &BTreeMap<String, String>) {
    if let Some(parent) = record_file.parent() {
        let _ = std::fs::create_dir_all(parent);
    }
    if let Err(err) = std::fs::write(record_file, serde_json::to_vec_pretty(record).unwrap_or_default()) {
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

/// The real download: one GET, no total timeout (a stalled server still fails on the idle read
/// timeout).
pub async fn fetch(client: reqwest::Client, url: String) -> Result<Vec<u8>, String> {
    let response = client.get(&url).send().await.map_err(|e| e.to_string())?;
    if !response.status().is_success() {
        return Err(format!("HTTP {}", response.status()));
    }
    Ok(response.bytes().await.map_err(|e| e.to_string())?.to_vec())
}

pub fn http_client() -> Result<reqwest::Client, String> {
    reqwest::Client::builder()
        .connect_timeout(Duration::from_secs(15))
        .read_timeout(Duration::from_secs(30))
        .user_agent(concat!("NewgenLauncher/", env!("CARGO_PKG_VERSION")))
        .build()
        .map_err(|e| e.to_string())
}

/// Puts every listed mod in `mods_dir` with its pinned hash: present and matching files are kept,
/// anything else is downloaded (up to [`ATTEMPTS`] times, `retry_delay` × attempt apart) and
/// checked before it replaces the old file. Never fails: returns `(file, reason)` for every mod
/// the game will start without; such a file is removed so no wrong copy is left under its name.
pub async fn sync<F, Fut>(
    mods_dir: &Path,
    list: &[DownloadedMod],
    record_file: &Path,
    retry_delay: Duration,
    mut get: F,
    mut on_progress: impl FnMut(Progress),
) -> Vec<(String, String)>
where
    F: FnMut(String) -> Fut,
    Fut: Future<Output = Result<Vec<u8>, String>>,
{
    let mut skipped = Vec::new();
    for entry in list.iter().filter(|e| !is_valid(e)) {
        skipped.push((entry.file.clone(), "invalid entry in config.json".to_string()));
    }
    let valid: Vec<&DownloadedMod> = list.iter().filter(|e| is_valid(e)).collect();
    if valid.is_empty() {
        return skipped;
    }
    if let Err(err) = tokio::fs::create_dir_all(mods_dir).await {
        skipped.extend(valid.iter().map(|e| (e.file.clone(), err.to_string())));
        return skipped;
    }

    let total = valid.len() as u64;
    let mut present = BTreeSet::new();
    for (i, entry) in valid.iter().enumerate() {
        let dest = mods_dir.join(&entry.file);
        if tokio::fs::read(&dest).await.is_ok_and(|data| hash_matches(&data, &entry.sha512)) {
            present.insert(entry.file.clone());
            continue;
        }
        let mut last_err = String::new();
        for attempt in 1..=ATTEMPTS {
            on_progress(Progress {
                task: crate::i18n::trf(crate::i18n::S::DownloadingMod, &[&entry.file, &(i + 1), &total]),
                current: i as u64,
                total,
            });
            match get(entry.url.clone()).await {
                Ok(data) if hash_matches(&data, &entry.sha512) => {
                    // Via a temporary name, so a half-written jar never sits under the real one
                    let part = mods_dir.join(format!("{}.part", entry.file));
                    let written = match tokio::fs::write(&part, &data).await {
                        Ok(()) => tokio::fs::rename(&part, &dest).await,
                        Err(err) => Err(err),
                    };
                    match written {
                        Ok(()) => {
                            present.insert(entry.file.clone());
                            break;
                        }
                        Err(err) => {
                            let _ = tokio::fs::remove_file(&part).await;
                            last_err = err.to_string();
                        }
                    }
                }
                Ok(_) => last_err = "sha512 does not match".into(),
                Err(err) => last_err = err,
            }
            if attempt < ATTEMPTS && !retry_delay.is_zero() {
                tokio::time::sleep(retry_delay * attempt).await;
            }
        }
        if !present.contains(&entry.file) {
            skipped.push((entry.file.clone(), last_err));
        }
    }

    let owned: Vec<DownloadedMod> = valid.iter().map(|e| (*e).clone()).collect();
    for name in prune_unmet(&owned, &mut present) {
        skipped.push((name, "a mod it requires could not be downloaded".into()));
    }
    // Start without the rest: nothing that failed the hash check stays under a listed name
    for entry in &valid {
        if !present.contains(&entry.file) {
            let _ = tokio::fs::remove_file(mods_dir.join(&entry.file)).await;
        }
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
    on_progress(Progress { task: crate::i18n::tr(crate::i18n::S::FilesUpToDate).into(), current: total, total });
    skipped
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
        let skipped = block_on(sync(&mods, &list, &record, Duration::ZERO, |url| {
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
        }, |_| {}));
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
        let skipped = block_on(sync(&mods, &list, &record, Duration::ZERO, |_| {
            calls.set(calls.get() + 1);
            async { Err::<Vec<u8>, _>("offline".to_string()) }
        }, |_| {}));
        assert_eq!(calls.get(), ATTEMPTS as usize);
        let skipped: Vec<_> = skipped.into_iter().map(|(n, _)| n).collect();
        assert_eq!(skipped, ["fzzy_config.jar", "particle_core.jar"]);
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
        assert!(block_on(sync(&mods, &old, &record, Duration::ZERO, |_| async { Err("no".to_string()) }, |_| {})).is_empty());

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

    #[test]
    fn shipped_list_is_valid() {
        let list = &crate::config::config().downloaded_mods;
        assert!(!list.is_empty());
        for e in list {
            assert!(is_valid(e), "{e:?}");
            for r in &e.requires {
                assert!(list.iter().any(|o| &o.file == r), "{} requires unknown {r}", e.file);
            }
        }
    }
}
