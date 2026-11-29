//! Where things live.
//!
//! - Launcher folder `%APPDATA%\Newgen Launcher`: settings, the record of installed mods, and
//!   OneLauncher's shared game files (`metadata\`: Minecraft versions, libraries, assets, Java).
//! - Game folder `%APPDATA%\.<folderName>`: the Minecraft game directory (mods, config, saves),
//!   the same folder the Electron launcher used.
//! - Videos and bundled mods sit next to the launcher's .exe (`videos\`, `mods\`); a debug build
//!   run from the repository uses the repository's own folders instead.
//!
//! Test folders (README "Test folders"): two opt-in environment variables keep a test run away
//! from the player's real folders. An unset or empty variable means the normal folders.
//! - `NEWGEN_DATA_ROOT=<dir>`: the launcher folder becomes `<dir>\Newgen Launcher` and the game
//!   folder `<dir>\.<folderName>`. OneLauncher's files (`metadata\`, Java, `auth.json`, logs,
//!   caches) follow, because `game::init` hands it `launcher_dir()`; nothing goes to `%APPDATA%`.
//! - `NEWGEN_BUNDLED_MODS=<dir>`: the bundled mods are read from `<dir>`.

use std::ffi::OsString;
use std::path::{Path, PathBuf};
use std::sync::OnceLock;

use crate::config::config;

pub const LAUNCHER_FOLDER: &str = "Newgen Launcher";
pub const DATA_ROOT_VAR: &str = "NEWGEN_DATA_ROOT";
pub const BUNDLED_MODS_VAR: &str = "NEWGEN_BUNDLED_MODS";

/// A folder override from an environment variable's value: `None` when unset or empty.
fn override_dir(value: Option<OsString>) -> Option<PathBuf> {
    value.filter(|v| !v.is_empty()).map(PathBuf::from)
}

/// Where the launcher and game folders sit: `NEWGEN_DATA_ROOT`, else roaming AppData.
fn roaming() -> PathBuf {
    if let Some(root) = override_dir(std::env::var_os(DATA_ROOT_VAR)) {
        return root;
    }
    directories::BaseDirs::new()
        .map(|dirs| dirs.data_dir().to_path_buf())
        .unwrap_or_else(|| PathBuf::from("."))
}

pub fn launcher_dir() -> &'static Path {
    static DIR: OnceLock<PathBuf> = OnceLock::new();
    DIR.get_or_init(|| roaming().join(LAUNCHER_FOLDER))
}

pub fn game_dir() -> &'static Path {
    static DIR: OnceLock<PathBuf> = OnceLock::new();
    DIR.get_or_init(|| roaming().join(format!(".{}", config().folder_name)))
}

pub fn settings_file() -> PathBuf {
    launcher_dir().join("settings.json")
}

pub fn installed_mods_record() -> PathBuf {
    launcher_dir().join("installed-mods.json")
}

/// What `downloads.rs` put in the game's mods folder (file name → sha512).
pub fn downloaded_mods_record() -> PathBuf {
    launcher_dir().join("downloaded-mods.json")
}

fn exe_dir() -> Option<PathBuf> {
    std::env::current_exe().ok()?.parent().map(Path::to_path_buf)
}

/// The first of `candidates` that is a folder, else the first candidate.
fn first_dir(candidates: Vec<PathBuf>) -> PathBuf {
    candidates
        .iter()
        .find(|dir| dir.is_dir())
        .cloned()
        .unwrap_or_else(|| candidates[0].clone())
}

fn repo_root() -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR")).join("..")
}

/// Background videos (README "Background video").
pub fn videos_dir() -> PathBuf {
    let mut candidates: Vec<PathBuf> = exe_dir().map(|dir| dir.join("videos")).into_iter().collect();
    if cfg!(debug_assertions) || candidates.iter().all(|dir| !dir.is_dir()) {
        candidates.push(Path::new(env!("CARGO_MANIFEST_DIR")).join("videos"));
    }
    first_dir(candidates)
}

/// The mods shipped with the launcher (README "Mods"); `NEWGEN_BUNDLED_MODS` overrides it.
pub fn bundled_mods_dir() -> PathBuf {
    if let Some(dir) = override_dir(std::env::var_os(BUNDLED_MODS_VAR)) {
        return dir;
    }
    let mut candidates: Vec<PathBuf> = exe_dir().map(|dir| dir.join("mods")).into_iter().collect();
    if cfg!(debug_assertions) || candidates.iter().all(|dir| !dir.is_dir()) {
        candidates.push(repo_root().join("mods"));
    }
    first_dir(candidates)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn an_unset_or_empty_variable_is_no_override() {
        assert_eq!(override_dir(None), None);
        assert_eq!(override_dir(Some(OsString::new())), None);
        assert_eq!(override_dir(Some(OsString::from(r"C:\qa-root"))), Some(PathBuf::from(r"C:\qa-root")));
    }
}
