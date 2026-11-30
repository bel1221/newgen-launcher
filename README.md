# Newgen Client

The client mod for the **NewGen** Minecraft server ([newgenmc.net](https://newgenmc.net)).

- Minecraft **1.21.11**, **Fabric** (Loader 0.20.1+, Fabric API), Java 21, client side only
- Mod id `newgen_client`, package `net.newgen.client`
- All menus and mod text in **English and Vietnamese**

> **Players:** you don't need anything from this repo. The mod is installed and kept up to date by the **Newgen Launcher**, together with the mod pack it is tested with. This repo is for developers, contributors and server staff.

## Features

Everything lives in one in-game menu (**Right Shift** by default, rebindable). The client registers **127 mods** (128 with Animatium installed) in four categories:

| Category | Mods | Examples |
|---|---|---|
| HUD | 69 | FPS, CPS, coordinates, keystrokes, mouse strokes, armor status, potion effects, ping, TPS, clock, combo, reach display, cooldowns, media player (what's playing on your PC), and restylable vanilla parts (hotbar, health/hunger/XP bars, scoreboard, tab list, boss bar, titles) |
| Visual | 32 | Zoom, FOV, block outline, crosshair, hit color, hitboxes, fog, time and weather changer, particle changer, nametags, glint colorizer (also on potions), menu blur, **Theme**, and **Legacy Animations** (shown only when Animatium is installed) |
| Utility | 20 | Chat tweaks, waypoints, shulker preview, slot locking and binding, drop protection, inventory tweaks, screenshots (with a screenshot manager), pack organizer, sound volumes, unfocused FPS limits, kill sounds |
| Controls | 6 | Freelook, snaplook, toggle sneak/sprint, auto-text hotkeys, **Emotes** |

Around the mods:

- **Mods menu**: search, categories, per-mod settings with reset buttons, colour picker, copy style between mods.
- **HUD editor**: drag to move, scroll to resize, snapping and align tools, multi-select, undo, add a HUD element from the toolbar.
- **Profiles**: save and switch whole setups.
- **Keybinds**: one screen for every Newgen key.
- **Themes**: the Theme mod restyles the Newgen screens.
- **Emotes**: 14 bundled emotes played on the player model, picked from an **emote wheel** that you can rearrange; some have sound.
- **Title screen**: a NewGen title screen with short gameplay clips as its background (H.264, decoded in pure Java by JCodec).

Performance work is left to the bundled optimisation mods below; no FPS benchmarks have been made for the client.

## The mod pack it runs with

The launcher installs these next to the client (official, unmodified jars):

| Mod | Purpose |
|---|---|
| Fabric API | Required by the client |
| Sodium, Sodium Extra, Reese's Sodium Options | Rendering |
| Iris | Shaders |
| Lithium, FerriteCore, Krypton | Game logic, memory and network optimisation |
| MoreCulling | Extra culling |
| Mod Menu, Cloth Config, YetAnotherConfigLib (YACL) | Config libraries and screens |
| Placeholder API | Text placeholders |
| Simple Voice Chat | Proximity voice chat |
| Animatium | Legacy (1.7/1.8-style) animations; the client's Legacy Animations page drives it |
| Newgen-Addons | NewGen's own add-on mod (a separate project) |

The launcher refuses to start the game if a player adds mods of their own.

## Build and test

Requires **JDK 21**. The Gradle wrapper fetches everything else (Fabric Loom, Mojang mappings).

```sh
./gradlew build        # compile, run tests, build the jar
./gradlew test         # JUnit 5 tests only
./gradlew runClient    # start a development client
```

The jar is written to `build/libs/newgen-client-<version>.jar` (the version is in `gradle.properties`).

After `remapJar`, the build re-zips the jar: the title-screen `.mp4` clips are **stored** (they are already compressed), everything else is deflated at the highest level.

Tests live in `src/test/java` (20 test classes: settings JSON, slider maths, emote file parsing and keyframes, title clips, HUD and utility logic). They cover logic that runs without a game; rendering and mixins have to be checked in game.

### Before a release

Mixins can compile and still fail when the game loads. Before shipping a jar:

1. Run a mixin audit launch: start the client with `-Dnewgen.mixinAudit=true`. It loads every mixin target, applies every injector, prints `[newgen] MIXIN AUDIT DONE` and quits. A broken injector fails there instead of on a player's PC.
2. Check that every mixin target string (especially inner classes) uses Mojang names that exist in 1.21.11.
3. Launch the game with the full mod pack and join the server.

## Project layout

| Path | Contents |
|---|---|
| `src/client/java/net/newgen/client/` | All code (Loom split source sets: client-only) |
| `  NewgenClient.java` | Entry point: registers the mods, keybinds and screens |
| `  core/` | `Mod`, `HudMod`, `Setting`, `Mods` (the registry and config file), `Profiles` |
| `  mods/{hud,visual,utility,controls}/` | The mod modules; each folder has a `*Mods.java` that registers its category |
| `  mixin/{hud,visual,visual2,utility,controls}/` | Mixins (78 classes), one mixin config per folder |
| `  gui/` | Mods menu, HUD editor (`HubScreen`), profiles, keybinds, colour picker, title screen, video background |
| `  emotes/` | Emote library, wheel, wheel editor, camera and player |
| `src/client/resources/` | The five `newgen_client.*.mixins.json` configs |
| `src/main/resources/` | `fabric.mod.json`, and `assets/newgen_client/`: `lang/`, `emotes/`, `backgrounds/` (title clips), `font/`, `sounds/`, `textures/` |
| `src/test/java/` | JUnit 5 tests |
| `tools/` | Build-time helpers, not in the jar: `EmoteImport.java` (imports Emotecraft emote files), `ModIcons.java` (draws the mod icons) |

## Contributing

### Adding a mod

1. Write a class in `mods/<category>/` extending `Mod` (or `HudMod` for a HUD element) with its id, name and description, and its `Setting`s.
2. Add one line to that category's register class, for example in `HudMods.java`:
   ```java
   Mods.register(CATEGORY, new MyMod());
   ```
3. If it needs a mixin, put it in `mixin/<category>/` and list it in the matching `newgen_client.<category>.mixins.json`.
4. Add its strings to both language files (below), and run the release checks above.

### Translations

Language files: `src/main/resources/assets/newgen_client/lang/en_us.json` and `vi_vn.json`. **Every string must exist in both.**

- Menu text is looked up by key `newgen_client.<key>`.
- Mod names and descriptions: `newgen_client.mod.<id>.name` and `.description`.
- Setting names and choice values fall back to the English text in code; their Vietnamese goes in `vi_vn.json` under `newgen_client.setting.<name>` and `newgen_client.choice.<value>` (lowercase, words joined by `_`).

Corrections to the Vietnamese are welcome; much of it was machine-assisted.

## Credits and licences

- **Player Animation Library** (MIT, by Zigy and dima_dencep): plays the emotes. Nested in the jar.
- **Bendable Cuboids** (MIT, by KosmX and Zigy): draws elbow, knee and waist bends. Nested in the jar.
- **JCodec** (BSD 2-clause): H.264 decoding for the title-screen clips. Nested in the jar.
- **Inter** font: licence in `assets/newgen_client/font/inter-license.txt`.
- **Emotes**: Emotecraft emote files by their authors (SPEmotes, Lualt, SeroRonin, MineEmotes, VMan_2002, hemiRV, Landro); see [CREDITS.md](src/main/resources/assets/newgen_client/emotes/CREDITS.md). No Emotecraft code is included.
- **Animatium** (by Mixces and lowercasebtw): a separate mod, bundled by the launcher as its official unmodified jar. The client contains none of its code and only sets its public config fields at runtime.

The licence texts of the nested libraries ship in the jar under `META-INF/licenses/`.

**Clean room:** some features are inspired by other clients (Lunar Client, OneClient). They are reimplemented from scratch; no code is copied from Lunar, Polyfrost or Animatium.

**Licence of this mod:** not yet decided. `fabric.mod.json` currently says "All Rights Reserved" and there is no LICENSE file. The Newgen Launcher (branch `rust-launcher`) is GPL-3.0-only.
