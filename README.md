# InfiniPlay

Standalone Android emulator frontend that runs Libretro cores inside the app. Version 0.7.3 targets ARM64 Android 8.0+ and OpenGL ES 3.0. RetroArch is not required.

- Jaguar cartridges (Virtual Jaguar), 3DO (Opera), Saturn (Beetle Saturn), and CHIP-8/Super-CHIP/XO-CHIP (JAXE) are bundled in 0.5.0; [firmware and validation limits](docs/systems.md#version-050-batch) apply.
- Vectrex cartridges use bundled VecX with an analog joystick, four numbered buttons and a tall display. Select `.vec` ROMs; supply your own 8,192-byte `vecx.bin` when prompted. Vectrex playback was confirmed by the user on 2026-12-04.
- Thirty-one compiled-in cores cover [vintage systems and cartridge handhelds](docs/systems.md), including Atari 2600/5200/7800/Lynx, SG-1000/Master System/Game Gear, NES/FDS, GB/GBC, PC Engine/CD, Mega Drive/CD/32X, SNES, Neo Geo AES/MVS, Virtual Boy, GBA, Neo Geo Pocket/Color and WonderSwan/Color, plus N64, PlayStation, PSP, DS and 3DS. [Later console engines](docs/modern-engines.md) add Dreamcast, GameCube, PlayStation 2 and original Xbox. [Dreamcast VMU](docs/vmu.md) includes a live controller LCD, standalone mini-games with per-game persistent saves, and checkpoint return.
- Automatic light-gun detection for known NES, Master System, Genesis and SNES games, with per-game manual overrides and tap/drag aiming. See [touch light guns](docs/lightguns.md).
- SC-3000 .sc programs through PicoDrive, with hardware and on-screen keyboard input. FCEUmm can connect the Famicom Family BASIC keyboard expansion.
- Optional Master System paddle control and Genesis Plus GX Mega Mouse, with a touch slider, touchscreen gestures and Android mouse input. See [paddle and mouse controls](docs/paddle-mouse.md).
- USB/Bluetooth Android HID gamepads and joysticks, up to four player assignments, touch D-pads, sticks and buttons.
- [Touch controls](docs/touch-controls.md) use responsive logical clusters, extracted SVG artwork, and reference-derived bezel/label layers. Each D-pad has 4-way/8-way gating and a visual sector editor with controller settings and optional game overrides. Switch between Normal and Fluid Controls during play. Fluid uses a floating directional origin and button swipes for latching and autofire. Analog Simulation is a separate option for digital D-pads.
- Game displays fit the complete reserved play area, using the full width in portrait and full height in landscape while preserving aspect ratio. Long-press each game screen to choose Pixel scaling, Smooth shading, LCD or CRT; settings persist independently per game and screen, including the two DS/3DS displays. InfiniFX renders into the full-resolution reserved play area; LCD composes over pixel scaling and CRT over smooth scaling, with console-specific panel grids and editable subpixel/background/monochrome colors. DS/3DS keep their stacked proportions, scaled hinge gap and touch mapping; DS defaults to a 64-pixel gap. A compact translucent pause/settings button overlays the play area, while touch controls remain customizable. DS bundles DeSmuME; 3DS bundles Citra and requires OpenGL ES 3.2 and decrypted content.
- Embedded InfiniSelect browsing, immediate file/View/Share launch, Recents and Favorites links. A shared region policy detects cartridge/CD headers, applies native region options and selects matching Sega CD, Saturn and PlayStation BIOS requirements. Per-game overrides cover ambiguous regional hardware. Missing required firmware interrupts launch and resumes the same game after selection; see [media regions](docs/media-regions.md).
- FDS and multi-CD games share on-screen hardware-themed Eject/Open, Insert and previous/next media controls. No disk menu. Import M3U sets, including their CUE/BIN companions.
- Per-game/core save memory, automatic resume snapshots and a manual save-state slot. N64 offers a per-game Bob deinterlacing toggle for interlaced titles. Source media remains unchanged.

Tap Open to browse Virtual root, or Recents/Favorites for their system folders. File selection launches immediately. A modal loading indicator blocks repeat selections while content is prepared and the emulator starts. Ambiguous formats ask for their system once. Long-press a file for Open in emulator or add/remove favorites. InfiniFolder writes links under `Internal storage/infini/play/{recents,favorites}/<system>/` through InfiniSelect; InfiniPlay requests no shared-storage permissions. Without Folder, links remain app-private. Setup is in the hamburger menu; the breadcrumb bar has a list/icon toggle. `.fds` automatically selects the FDS profile. FDS requires your own 8,192-byte `disksys.rom`; InfiniSelect opens when it is missing. For CD sets select the `.m3u` file. References must be relative and inside its directory. InfiniFolder can provide sibling access when a generic SAF provider only grants the selected manifest.

## Build independently

Install JDK 17+, Android SDK platform 36, Python 3, GNU Make, Clang and Git. Desktop builds also need NDK 27+ and CMake 3.22.1; specify your installed NDK with the Android Gradle toolchain configuration if necessary. The wrapper downloads Gradle/AGP/Kotlin and dependencies. See [later-engine prerequisites](docs/modern-engines.md#standalone-builds) for Xbox native dependencies and its Android 10/Vulkan requirement. Large core source builds need several GiB of free disk space; `PLAY_NATIVE_JOBS` controls compiler parallelism (default 2). No sibling application source or build artifacts are used.

```sh
git clone --recurse-submodules https://github.com/infiniforge/infiniplay.git
cd infiniplay
export ANDROID_HOME=/path/to/android-sdk
./build.sh --max-workers=2 --console=plain
```

Output: `InfiniPlay-debug.apk`. Termux builds use `clang`, `cmake`, `ninja`, `patchelf`, `aapt2`, Python 3 and the packaged C++ runtime; desktop builds use the NDK. Native libraries are aligned for 16 KiB pages. The first build needs network access. Submodule and lock-file commits must match. The build initializes the pinned core dependencies, omitting unused large-project frontend/test dependencies. PSP/3DS use isolated upstream CMake builds; their outputs are packaged through the same app build. Missing tracked Citra and Snes9x build inputs are supplied from pinned Git blobs in app-owned source views, preserving vendor working trees; see [dependency integration](docs/dependency-integration.md#missing-tracked-citra-build-inputs).

Regenerate the icon with `python3 scripts/build-app-icons.py` (requires `rsvg-convert`). It uses the suite's checked-in SVG outline/infinity-overlay method. `artwork/play.svg` has a transparent base background.

[Roadmap](docs/ROADMAP.md) · [Documentation](docs/README.md) · [Architecture](docs/architecture.md) · [Validation and limitations](docs/validation.md) · [Acknowledgments](docs/acknowledgments.md) · [Third-party notices](docs/third-party.md)

GPL-3.0-or-later; component licenses and source pins are included. No commercial games or proprietary console firmware are distributed.

See [stereoscopic output](docs/stereo.md) for the flat-default mode slider, pinned InfiniFX pipeline and generated eye-signal adapters.

See [touch light guns](docs/lightguns.md) for tap/drag aiming, per-game peripherals, core cursors and generated integration adapters.

Master System [Yamaha YM2413 FM audio](docs/master-system-fm.md) offers per-game Auto/On/Off selection in the pause menu, applied on the next launch.

Numbered ISO/MP3 sets can create a confirmed, estimated private CUE when the original descriptor is missing; see [format limits](docs/media-import.md#numbered-isomp3-sets-without-descriptors-0512).

Archive imports choose the first playable ROM/disc in stable filename order,
keep referenced CD tracks together, and browse archive directories/entries through
InfiniSelect. Folder owns decompression and negotiates positional entry access; reference-backed CD data tracks read on demand through InfiniSelect random-access handles without extraction. NRG CDs normalize to BIN/CUE; encoded CUE audio
retains its original files and uses Sound's positional PCM views. See [media import and limits](docs/media-import.md).

Use the debug bug button in the library or loading screen, or **Offload debug
information** after errors or in the pause menu. Reports include CD layouts, firmware hashes, memory/disk
information and core messages; see [diagnostics](docs/debugging.md).

CD sessions use [best-effort audio](docs/cd-loading.md). Play reads the timing needed for the disc layout, starts decoding when audio is requested, and continues silently if an independent track is unavailable or cannot play.

Debug builds share [standard screenshot/log export actions](docs/debug-actions.md).

Favorites can save complete offline media under `infini/play/media/favorites/`, including disc companions. Supported monolithic Mode-1/CDDA BIN sets offer ISO + FLAC/MP3 + CUE ZIP export, retaining originals. [Browser and offline favorites](docs/browser.md).

The in-game setup menu includes a persistent **Frame rate counter** toggle. It reports fresh core video frames per second separately from emulation speed (100% is normal speed). Speed follows generated audio time; cores without audio show an interval estimate marked `~`. **Screen spacing** is available only for DS and 3DS.

Mega-Chip adds a separate Cadmium-backed color/PCM profile. CHIP-8-family
sessions use automatic timer-aware speed regulation by default, with an
independent per-ROM manual IPS override in the pause menu; see
[defaults, controls and current validation](docs/chip8-family.md).
