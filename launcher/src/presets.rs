//! First-run settings for OneConfig, Polydium and Mod Menu, written into the game's `config`
//! folder before each launch. Only settings files are touched, never the mods themselves (the
//! OneConfig and Polydium jars stay the unmodified versions; see ATTRIBUTION.md).
//!
//! The rule: a value is changed once, and only while it still has the mod's default. A value the
//! player changed is never touched, and once we have set a value we never set it again, so a
//! player who turns something back on keeps it. `config/newgen-presets.json` remembers which
//! values were handled. A file that isn't valid JSON is left alone (and logged).

use std::collections::BTreeSet;
use std::path::Path;

use serde_json::{Value, json};

const MARKER: &str = "newgen-presets.json";
const KEYBIND: &str = "org.polyfrost.oneconfig.api.ui.v1.keybind.OneConfigKeybind";
const CTRL: u8 = 2;
const CTRL_SHIFT: u8 = 3;

pub struct Preset {
    /// File in `config/`
    pub file: &'static str,
    pub key: &'static str,
    /// The mod's own default: only this value (or the key being absent) is replaced
    pub default: Value,
    pub ours: Value,
}

fn bind(key: &str, mods: u8) -> Value {
    let mut v = json!({ "class": KEYBIND, "keyCodes": [format!("key.keyboard.{key}")] });
    if mods != 0 {
        v["mods"] = json!(mods);
    }
    v
}

/// OneConfig 1.9.5 reads an empty `keyCodes` list as "not bound" (`OneConfigKeybind.isBound`),
/// and its keybind refresh skips registering an unbound key.
fn unbound() -> Value {
    json!({ "class": KEYBIND, "keyCodes": [] })
}

/// Every value we set, with OneConfig 1.9.5's defaults (read from its `OneConfigConfig` and a
/// freshly written `oneconfig.json`).
pub fn presets() -> Vec<Preset> {
    let mut list = Vec::new();
    let mut set = |file, key, default: Value, ours: Value| list.push(Preset { file, key, default, ours });
    // OneConfig's menu (Right Shift is our Mods menu key) and its minimal menu
    set("oneconfig.json", "oneConfigKeybind", bind("right.shift", 0), unbound());
    set("oneconfig.json", "minimalMenuKeybind", bind("backslash", 0), unbound());
    // Its search and HUD-editor keys: registered with OneConfig's key manager at start-up, and
    // the HUD editor is only reachable from the menu we unbind. Ctrl+Z/Y/H/... would otherwise
    // compete with our own HUD editor's keys.
    for (key, code, mods) in [
        ("searchKeybind", "f", CTRL),
        ("hudDuplicateKeybind", "d", CTRL),
        ("hudSettingsKeybind", "e", CTRL),
        ("hudVisibilityKeybind", "h", CTRL),
        ("hudResetKeybind", "r", CTRL),
        ("hudCopyKeybind", "c", CTRL),
        ("hudCutKeybind", "x", CTRL),
        ("hudPasteKeybind", "v", CTRL),
        ("hudDeleteKeybind", "delete", 0),
        ("hudSelectAllKeybind", "a", CTRL),
        ("hudLockKeybind", "l", CTRL),
        ("hudUndoKeybind", "z", CTRL),
        ("hudRedoKeybind", "z", CTRL_SHIFT),
        ("hudRedoAltKeybind", "y", CTRL),
        ("hudShortcutsKeybind", "f1", 0),
        ("hudShortcutsAltKeybind", "slash", CTRL),
    ] {
        set("oneconfig.json", key, bind(code, mods), unbound());
    }
    // Popup cards, hints and the editor tour
    set("oneconfig.json", "profileSwitchToast", json!(true), json!(false));
    set("oneconfig.json", "showFirstLaunchMessage", json!(true), json!(false));
    set("oneconfig.json", "showKeybindHints", json!(true), json!(false));
    set("oneconfig.json", "hudEditorTourSeen", json!(false), json!(true));
    // UI sounds, ambience and music ducking
    for key in [
        "enableUISounds",
        "enableUIClickSounds",
        "enableUIMenuSounds",
        "enableUISliderSounds",
        "enableHudEditorSounds",
        "enableUIAmbience",
        "enableUIMusicDucking",
    ] {
        set("oneconfig.json", key, json!(true), json!(false));
    }
    // Mod Menu: hide the three Polyfrost entries from the mod list (Mod Menu's own setting;
    // the player can show them again in Mod Menu's options)
    set("modmenu.json", "hidden_mods", json!([]), json!(["oneconfig", "polycompose", "polydium"]));
    // Mod Menu: hide the config button of every bundled or downloaded mod whose settings screen
    // OneConfig takes over (its always-on compat mixins on Cloth's ConfigBuilderImpl, YACL's
    // YetAnotherConfigLibImpl and tr7zw's AbstractConfigScreen), so its UI never opens from there.
    // Found by scanning the jars for those libraries (2026-11-30); Mod Menu's own setting.
    set("modmenu.json", "hidden_configs", json!([]), json!(HIDDEN_CONFIGS));
    list
}

/// Mods whose Mod Menu settings button would open OneConfig's UI:
/// animatium (YACL), moreculling (Cloth), voicechat (Cloth), cloth-config (Cloth's own demo
/// screen), entityculling (tr7zw's AbstractConfigScreen), and OneConfig's own (oneconfig,
/// polydium).
pub const HIDDEN_CONFIGS: [&str; 7] = ["animatium", "cloth-config", "entityculling", "moreculling", "oneconfig", "polydium", "voicechat"];


fn read_marker(config: &Path) -> BTreeSet<String> {
    std::fs::read(config.join(MARKER))
        .ok()
        .and_then(|b| serde_json::from_slice::<Value>(&b).ok())
        .and_then(|v| v.get("handled").cloned())
        .and_then(|v| serde_json::from_value(v).ok())
        .unwrap_or_default()
}

fn write_atomic(file: &Path, bytes: &[u8]) -> std::io::Result<()> {
    let tmp = file.with_extension("newgen.tmp");
    std::fs::write(&tmp, bytes)?;
    std::fs::rename(&tmp, file).inspect_err(|_| drop(std::fs::remove_file(&tmp)))
}

/// Pretty JSON indented like the original (tabs for OneConfig, two spaces for Mod Menu).
fn render(value: &Value, tabs: bool) -> Vec<u8> {
    use serde::Serialize;
    let indent: &[u8] = if tabs { b"\t" } else { b"  " };
    let mut out = Vec::new();
    let mut ser = serde_json::Serializer::with_formatter(&mut out, serde_json::ser::PrettyFormatter::with_indent(indent));
    let _ = value.serialize(&mut ser);
    out
}

/// Applies [`presets`] to the files in `config`. Returns one line per file it changed or
/// skipped, for the log. Never fails the launch.
pub fn apply_to(config: &Path, presets: &[Preset]) -> Vec<String> {
    let mut notes = Vec::new();
    let mut handled = read_marker(config);
    let before = handled.len();
    let files: BTreeSet<&str> = presets.iter().map(|p| p.file).collect();
    for file in files {
        let path = config.join(file);
        let (mut root, tabs) = match std::fs::read_to_string(&path) {
            Ok(text) => match serde_json::from_str::<Value>(text.trim_start_matches('\u{feff}')) {
                Ok(Value::Object(map)) => (Value::Object(map), text.contains("\n\t")),
                _ => {
                    notes.push(format!("{file}: not a JSON object, left unchanged"));
                    continue;
                }
            },
            Err(err) if err.kind() == std::io::ErrorKind::NotFound => (json!({}), file != "modmenu.json"),
            Err(err) => {
                notes.push(format!("{file}: unreadable ({err}), left unchanged"));
                continue;
            }
        };
        let mut changed = Vec::new();
        for p in presets.iter().filter(|p| p.file == file) {
            let id = format!("{file}#{}", p.key);
            if handled.contains(&id) {
                continue;
            }
            match root.get(p.key) {
                None => {}
                Some(v) if *v == p.default => {}
                Some(_) => {
                    handled.insert(id); // the player's own choice: never ours to change
                    continue;
                }
            }
            root[p.key] = p.ours.clone();
            changed.push(p.key);
            handled.insert(id);
        }
        if changed.is_empty() {
            continue;
        }
        let _ = std::fs::create_dir_all(config);
        match write_atomic(&path, &render(&root, tabs)) {
            Ok(()) => notes.push(format!("{file}: set {}", changed.join(", "))),
            Err(err) => {
                notes.push(format!("{file}: could not write ({err})"));
                for key in changed {
                    handled.remove(&format!("{file}#{key}")); // try again next launch
                }
            }
        }
    }
    if handled.len() != before {
        let marker = json!({ "about": "Settings the Newgen Launcher set once; it never changes them again.", "handled": handled });
        let _ = write_atomic(&config.join(MARKER), &render(&marker, false));
    }
    notes
}

/// Polydium: pre-selects the Vulkan backend (its own `polydium/graphics-api` file, which it
/// falls back from to OpenGL when Vulkan fails) and marks its first-run "Use Vulkan?" prompt
/// as answered (`polydium/vulkan-prompt`, the marker Polydium writes itself). Only when the
/// player hasn't chosen yet: an existing file is never changed.
pub fn polydium_to(game_dir: &Path) -> Vec<String> {
    let dir = game_dir.join("polydium");
    let mut notes = Vec::new();
    for (name, content) in [("graphics-api", "vulkan"), ("vulkan-prompt", "")] {
        let file = dir.join(name);
        if file.exists() {
            continue;
        }
        let written = std::fs::create_dir_all(&dir).and_then(|()| std::fs::write(&file, content));
        notes.push(match written {
            Ok(()) => format!("polydium/{name}: created"),
            Err(err) => format!("polydium/{name}: could not write ({err})"),
        });
    }
    notes
}

const OUR_MODS_KEY: &str = "key_key.newgen_client.open_mods";

/// Gives our Mods menu its Right Shift back, once: OneConfig's keybind-conflict handling can
/// unbind ours while its own menu key sits on Right Shift. Only when our key is unbound
/// (`key.keyboard.unknown`), OneConfig's menu key is unbound now (so nothing competes for
/// Right Shift), and we haven't done this before. A key the player picked is never changed.
pub fn restore_mods_key(game_dir: &Path) -> Option<String> {
    let config = game_dir.join("config");
    let id = format!("options.txt#{OUR_MODS_KEY}");
    let mut handled = read_marker(&config);
    if handled.contains(&id) {
        return None;
    }
    let oneconfig_unbound = std::fs::read_to_string(config.join("oneconfig.json"))
        .ok()
        .and_then(|t| serde_json::from_str::<Value>(&t).ok())
        .is_some_and(|v| v.get("oneConfigKeybind").and_then(|k| k.get("keyCodes")) == Some(&json!([])));
    let options = game_dir.join("options.txt");
    let text = std::fs::read_to_string(&options).ok()?;
    let unbound_line = format!("{OUR_MODS_KEY}:key.keyboard.unknown");
    if !oneconfig_unbound || !text.lines().any(|l| l.trim_end() == unbound_line) {
        return None;
    }
    let fixed: String = text
        .split_inclusive('\n')
        .map(|l| if l.trim_end() == unbound_line { l.replacen("key.keyboard.unknown", "key.keyboard.right.shift", 1) } else { l.to_string() })
        .collect();
    if let Err(err) = write_atomic(&options, fixed.as_bytes()) {
        return Some(format!("options.txt: could not restore the Mods key ({err})"));
    }
    handled.insert(id);
    let marker = json!({ "about": "Settings the Newgen Launcher set once; it never changes them again.", "handled": handled });
    let _ = write_atomic(&config.join(MARKER), &render(&marker, false));
    Some("options.txt: Mods menu key set back to Right Shift".into())
}

/// All steps for the real game folder.
pub fn apply(game_dir: &Path) {
    let mut notes = apply_to(&game_dir.join("config"), &presets());
    notes.extend(polydium_to(game_dir));
    notes.extend(restore_mods_key(game_dir));
    for note in notes {
        tracing::info!("presets: {note}");
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;

    fn tmp(tag: &str) -> std::path::PathBuf {
        let dir = std::env::temp_dir().join(format!("newgen-presets-{tag}-{}", uuid::Uuid::new_v4()));
        fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn read(file: &Path) -> Value {
        serde_json::from_str(&fs::read_to_string(file).unwrap()).unwrap()
    }

    #[test]
    fn missing_file_is_created_with_our_values() {
        let dir = tmp("missing");
        apply_to(&dir, &presets());
        let oc = read(&dir.join("oneconfig.json"));
        assert_eq!(oc["oneConfigKeybind"], unbound());
        assert_eq!(oc["profileSwitchToast"], json!(false));
        assert_eq!(oc["hudUndoKeybind"]["keyCodes"], json!([]));
        assert_eq!(read(&dir.join("modmenu.json"))["hidden_mods"], json!(["oneconfig", "polycompose", "polydium"]));
        assert_eq!(read(&dir.join("modmenu.json"))["hidden_configs"], json!(HIDDEN_CONFIGS));
        fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn hidden_configs_respect_a_players_list() {
        let dir = tmp("hidden-configs");
        fs::write(dir.join("modmenu.json"), "{\n  \"hidden_mods\": [],\n  \"hidden_configs\": [\"iris\"]\n}").unwrap();
        apply_to(&dir, &presets());
        let mm = read(&dir.join("modmenu.json"));
        assert_eq!(mm["hidden_configs"], json!(["iris"])); // the player's own list stays
        assert_eq!(mm["hidden_mods"], json!(["oneconfig", "polycompose", "polydium"]));
        assert!(fs::read_to_string(dir.join("modmenu.json")).unwrap().contains("\n  \"hidden_mods\""), "two-space indent kept");
        fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn defaults_change_other_fields_and_format_stay() {
        let dir = tmp("default");
        let original = "{\n\t\"uiSoundVolume\": 100.0,\n\t\"oneConfigKeybind\": {\n\t\t\"class\": \"org.polyfrost.oneconfig.api.ui.v1.keybind.OneConfigKeybind\",\n\t\t\"keyCodes\": [\n\t\t\t\"key.keyboard.right.shift\"\n\t\t]\n\t},\n\t\"profileSwitchToast\": true\n}";
        fs::write(dir.join("oneconfig.json"), original).unwrap();
        apply_to(&dir, &presets());
        let text = fs::read_to_string(dir.join("oneconfig.json")).unwrap();
        assert!(text.starts_with("{\n\t\"uiSoundVolume\": 100.0,\n\t\"oneConfigKeybind\""), "{text}"); // order, tabs kept
        let oc: Value = serde_json::from_str(&text).unwrap();
        assert_eq!(oc["oneConfigKeybind"], unbound());
        assert_eq!(oc["profileSwitchToast"], json!(false));
        assert_eq!(oc["uiSoundVolume"], json!(100.0));
        fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn a_players_own_choice_is_never_touched() {
        let dir = tmp("custom");
        let custom = json!({
            "oneConfigKeybind": { "class": KEYBIND, "keyCodes": ["key.keyboard.o"] },
            "profileSwitchToast": false,
            "enableUISounds": false
        });
        fs::write(dir.join("oneconfig.json"), serde_json::to_string(&custom).unwrap()).unwrap();
        fs::write(dir.join("modmenu.json"), r#"{"hidden_mods":["sodium"]}"#).unwrap();
        apply_to(&dir, &presets());
        let oc = read(&dir.join("oneconfig.json"));
        assert_eq!(oc["oneConfigKeybind"]["keyCodes"], json!(["key.keyboard.o"]));
        assert_eq!(read(&dir.join("modmenu.json"))["hidden_mods"], json!(["sodium"]));
        // Set once only: a player who turns the toast back on keeps it
        let mut oc = oc;
        oc["profileSwitchToast"] = json!(true);
        oc["hudUndoKeybind"] = bind("z", CTRL); // re-bound by the player after we unbound it
        fs::write(dir.join("oneconfig.json"), serde_json::to_string(&oc).unwrap()).unwrap();
        apply_to(&dir, &presets());
        let oc = read(&dir.join("oneconfig.json"));
        assert_eq!(oc["profileSwitchToast"], json!(true));
        assert_eq!(oc["hudUndoKeybind"], bind("z", CTRL));
        fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn malformed_json_is_left_alone() {
        let dir = tmp("bad");
        fs::write(dir.join("oneconfig.json"), "{ not json").unwrap();
        let notes = apply_to(&dir, &presets());
        assert_eq!(fs::read_to_string(dir.join("oneconfig.json")).unwrap(), "{ not json");
        assert!(notes.iter().any(|n| n.starts_with("oneconfig.json: not a JSON object")));
        // Nothing recorded for it, so a fixed file is still handled later
        fs::write(dir.join("oneconfig.json"), "{}").unwrap();
        apply_to(&dir, &presets());
        assert_eq!(read(&dir.join("oneconfig.json"))["oneConfigKeybind"], unbound());
        fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn our_mods_key_comes_back_once_and_only_after_oneconfig_lets_go() {
        let game = tmp("modskey");
        let options = game.join("options.txt");
        fs::write(&options, "fov:0.5\nkey_key.newgen_client.open_mods:key.keyboard.unknown\nlang:en_us\n").unwrap();
        // OneConfig still holds Right Shift: leave ours alone
        fs::create_dir_all(game.join("config")).unwrap();
        fs::write(game.join("config").join("oneconfig.json"), serde_json::to_string(&json!({"oneConfigKeybind": bind("right.shift", 0)})).unwrap()).unwrap();
        assert!(restore_mods_key(&game).is_none());
        // After the presets unbind OneConfig's key, ours is restored, other lines kept
        apply_to(&game.join("config"), &presets());
        assert!(restore_mods_key(&game).is_some());
        assert_eq!(fs::read_to_string(&options).unwrap(), "fov:0.5\nkey_key.newgen_client.open_mods:key.keyboard.right.shift\nlang:en_us\n");
        // Once only: a player who unbinds it again keeps that
        fs::write(&options, "key_key.newgen_client.open_mods:key.keyboard.unknown\n").unwrap();
        assert!(restore_mods_key(&game).is_none());
        assert_eq!(fs::read_to_string(&options).unwrap(), "key_key.newgen_client.open_mods:key.keyboard.unknown\n");
        fs::remove_dir_all(&game).unwrap();
    }

    #[test]
    fn a_players_own_mods_key_is_never_changed() {
        let game = tmp("modskey-own");
        fs::write(game.join("options.txt"), "key_key.newgen_client.open_mods:key.keyboard.m\n").unwrap();
        apply_to(&game.join("config"), &presets());
        assert!(restore_mods_key(&game).is_none());
        assert_eq!(fs::read_to_string(game.join("options.txt")).unwrap(), "key_key.newgen_client.open_mods:key.keyboard.m\n");
        fs::remove_dir_all(&game).unwrap();
    }

    #[test]
    fn polydium_vulkan_is_preselected_once() {
        let dir = tmp("polydium");
        polydium_to(&dir);
        assert_eq!(fs::read_to_string(dir.join("polydium").join("graphics-api")).unwrap(), "vulkan");
        assert!(dir.join("polydium").join("vulkan-prompt").exists());
        fs::write(dir.join("polydium").join("graphics-api"), "opengl").unwrap(); // the player's choice
        assert!(polydium_to(&dir).is_empty());
        assert_eq!(fs::read_to_string(dir.join("polydium").join("graphics-api")).unwrap(), "opengl");
        fs::remove_dir_all(&dir).unwrap();
    }
}
