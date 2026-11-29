# Attribution

Newgen Launcher is licensed under the GNU General Public License, version 3 only (see [LICENSE](LICENSE)), because it uses and adapts code from OneLauncher.

## OneLauncher
The launcher core (`oneclient_*` crates, used as dependencies) and parts of the UI code (theme, buttons, inputs, navbar and vignette patterns, adapted in `launcher/src/ui/`) come from [OneLauncher](https://github.com/Polyfrost/OneLauncher):

```
OneLauncher - Open source Rust-based Minecraft Launcher
Copyright (C) 2023~CURRENT  Polyfrost and Contributors
Licensed under the GNU General Public License, version 3.
```

Polyfrost's branding (logos, background art) is **not** used or included.

## Fonts
- Be Vietnam Pro, JetBrains Mono: SIL Open Font License 1.1 (`launcher/assets/fonts/*/OFL.txt`).

## Libraries (in the launcher)
- [Freya](https://github.com/marc2332/freya) (MIT) for the UI, [OpenH264](https://github.com/cisco/openh264) (BSD-2) for background video decoding, and the other crates listed in `launcher/Cargo.lock` under their own licences.

## Client mod content
The `newgen-client` mod bundles Player Animation Library (MIT), Bendable Cuboids 2.0.1+mc.1.21.11 (MIT, by KosmX and Zigy, <https://github.com/PlayerAnimationLibrary/BendableCuboids>; draws the emote bends) and JCodec (BSD), and emote files by their credited authors (see `CREDITS.md` in the mod's resources).

## Bundled mods (unmodified jars in `mods/`)
- **Animatium** 4.4.1+1.21.11 by Mixces and lowercasebtw (contributors Tellinq, MicrocontrollersDev, Wyvest).
  - <https://modrinth.com/mod/vidalia>, source <https://github.com/Legacy-Visuals-Project/Vidalia>.
  - The released jar declares GPL-3.0-with-linking-exception; the current source branch is PolyForm Shield 1.0.0.
  - We ship the official file unchanged and do not copy its code. Newgen Client only sets its public config fields at runtime.
- **YetAnotherConfigLib (YACL)** 3.8.2+1.21.11 by isXander (LGPL-3.0), Animatium's required config library: <https://modrinth.com/mod/yacl>.

### Performance pack (added 2026-11-30, from the mods OneClient 1.21.11 ships)
All are the official Modrinth files, unmodified (each sha512 matches Modrinth's). Licences are as stated on Modrinth or in the jar; where the two differ, both are given.

- **Polydium** 1.4.25+1.21.11 by Polyfrost: **PolyForm Shield 1.0.0** (as stated on Modrinth; the jar has no licence file). <https://modrinth.com/mod/hbSfT032>.
  - Honest note: PolyForm Shield does not allow using the software in a product that competes with the licensor's products, and Newgen Launcher with Newgen Client arguably competes with OneClient. **We have no permission from Polyfrost.** The owner of this project decided to bundle the jar anyway, unmodified, and accepts that risk. It should be removed if Polyfrost objects.
- **OneConfig** 1.9.5 by Polyfrost (required by Polydium): LGPL-3.0 with "Additional Terms Applicable to OneConfig"; shipped as the unmodified Standard Version. It shows Polyfrost-branded UI in game; the launcher itself still uses no Polyfrost branding. <https://modrinth.com/mod/AibBIVmj>.
- **polycompose** 3.0.10 by Polyfrost (UI library for OneConfig): Apache-2.0 on Modrinth, LGPL-3.0 in the jar. <https://modrinth.com/mod/eHe8QhtD>.
- **Fabric Language Kotlin** 1.14.2+kotlin.2.4.21 by FabricMC: Apache-2.0. <https://modrinth.com/mod/Ha28R6CL>.
- **ImmediatelyFast** 1.14.3+1.21.11 by RaphiMC: LGPL-3.0-or-later. <https://modrinth.com/mod/5ZwdcRci>.
- **Gnetum** 4.6.5+1.21.11: LGPL-3.0-only. <https://modrinth.com/mod/7MoE34WK>.
- **Ixeris** 4.6.11+1.21.11: LGPL-3.0-only. <https://modrinth.com/mod/p8RJPJIC>.
- **ModernFix-mVUS** 5.26.3-build.2: LGPL-3.0-only. <https://modrinth.com/mod/TjSm1wrD>.
- **OBE** 1.2.16 (1.21.11): LGPL-3.0-or-later. <https://modrinth.com/mod/AtOSAunf>.
- **ScalableLux** 0.1.6: LGPL-3.0-only. <https://modrinth.com/mod/Ps1zyz6x>.
- **asynclogger** 2.2.3+1.21.11: LGPL-3.0-only. <https://modrinth.com/mod/zvNzKfGF>.
- **FastServerPings** 1.1.4+1.21.11: MIT. <https://modrinth.com/mod/5eVpQJSP>.
- **Language Reload** 1.7.7+1.21.11: MIT. <https://modrinth.com/mod/uLbm7CG6>.
- **Quick Pack** 1.5.2+1.21.11: MIT on Modrinth, GPL-3.0 in the jar. <https://modrinth.com/mod/pSISfJ4O>.
- **WindowsPriorityBoost** 1.0.0: MIT. <https://modrinth.com/mod/7ZoK90Xo>.
- **OptiPainting** 1.1.0+1.21.10: LGPL-3.0-or-later. <https://modrinth.com/mod/CrZpD5qF>.
- **Sodium Extra** 0.9.5+mc1.21.11 (replaces 0.9.4): LGPL-3.0-only. <https://modrinth.com/mod/PtjYWJkn>.
- **Simple Voice Chat** 1.21.11-2.6.24 by henkelmax (replaces 2.6.22): All Rights Reserved, as for the version shipped before. <https://modrinth.com/mod/9eGKb6K1>.

## Mods downloaded from Modrinth, not shipped (`config.json` → `downloadedMods`)
Their licences don't allow us to redistribute them, so the launcher downloads each pinned file straight from `cdn.modrinth.com` on the player's PC and checks its sha512 (`launcher/src/downloads.rs`). We never host these files.
- **EntityCulling** 1.12.2 (1.21.11) by tr7zw: tr7zw Protective License (no redistribution grant). <https://modrinth.com/mod/NNAgCjsB>.
- **fzzy_config** 0.7.7+1.21.11 by Fzzyhmstrs: Timefall Development Licence (Modified) 1.3, which forbids distribution and allows modpacks only through a download manifest. <https://modrinth.com/mod/hYykXjDp>.
- **Particle Core** 0.3.2+1.21.11: MIT. It could be shipped, but it can't load without fzzy_config, so it is downloaded with it and dropped whenever fzzy_config is missing. <https://modrinth.com/mod/RSeLon5O>.
