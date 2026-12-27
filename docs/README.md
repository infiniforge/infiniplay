# InfiniPlay documentation

- [Three-state system roadmap](ROADMAP.md)
- [Overview and build](../README.md)
- [Application responsibilities and status](APPLICATION.md)
- [Bundled systems, core data and firmware](systems.md)
- [CHIP-8 speed and InfiniFarm timing](systems.md#infinifarm-chip-8-timing)
- [Architecture, input and rendering](architecture.md)
- [SC-3000 and Famicom keyboard input](keyboard-input.md)
- [Master System paddle and Genesis mouse input](paddle-mouse.md)
- [Browser, launch loading, recents, favorites and incoming files](browser.md)
- [Storage, firmware, multi-disc imports and automatic Libretro snapshots](storage.md)
- [Automatic media regions and matching BIOS prompts](media-regions.md)
- [Validation and remaining device checks](validation.md)
- [Acknowledgments](acknowledgments.md)
- [Third-party source and license notices](third-party.md)
- [Third-party integration and clean vendor checkouts](dependency-integration.md)
- [Repository guidance](../AGENTS.md)
- [Generated ecosystem map](ECOSYSTEM.md)

- [File selection and storage gateway](storage-gateway.md).

See [stereoscopic output](stereo.md) for the flat-default mode slider, pinned InfiniFX pipeline and generated eye-signal adapters.

See [touch light guns](lightguns.md) for tap/drag aiming, per-game peripherals, core cursors and generated integration adapters.

Master System [Yamaha YM2413 FM audio](master-system-fm.md) offers per-game Auto/On/Off selection in the pause menu, applied on the next launch.

- [Archive, per-load listing cache, CloneCD, NRG and positional import](media-import.md).

- [Debug reports and CD loading diagnostics](debugging.md), including per-track provider handle lifetime.

- [CD loading, persistent offline Favorites and optical optimization](cd-loading.md).

- [Shared debug actions](debug-actions.md): supplied button, long-press destination and report export.

Vectrex: VecX software renderer, `.vec` cartridges (or `.bin` with system choice), analog joystick and buttons 1–4. Requires a user-supplied 8,192-byte `vecx.bin` system ROM through the standard firmware prompt. The app-generated VecX source view removes upstream embedded BIOS arrays and reads this file instead; upstream sources remain unchanged. Color overlays and 3D accessories are not integrated. Vectrex playback was confirmed by the user on 2026-12-04.

[Browser and offline Favorites](browser.md) documents complete on-device copies, optional FLAC/MP3 disc export and per-source engine selection.

- [SVG touch controls, Normal and Fluid modes](touch-controls.md)

[Responsive controller clusters and directional sector editor](touch-controls.md#angular-d-pads-and-visual-editor) covers recommended defaults, per-game gates and validation artifacts.

[Reference-derived controller bezels and legends](touch-controls.md#cluster-bezels-and-printed-legends) describes the SVG assets, regeneration, credits and render cache.

- [Dreamcast, GameCube, PS2 and Xbox engines](modern-engines.md): build prerequisites, streaming and validation limits.

- [Dreamcast VMU: live LCD, standalone launch and checkpoint return](vmu.md)

- [CHIP-8 family: speed control and Mega backend](chip8-family.md)
