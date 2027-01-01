# Bundled systems

The first batch targets systems through the SNES generation, including Sega's CD/32X add-ons, Virtual Boy and Neo Geo. Version 0.4.0 also bundles the existing N64, PlayStation, PSP, DS and 3DS profiles. Version 0.3.0 also bundles GBA, Neo Geo Pocket/Color and WonderSwan/Color cartridge emulation.

| System | Compiled core | Content | Required external firmware |
| --- | --- | --- | --- |
| Atari 2600 | Stella 2014 | `.a26`, `.bin` | None |
| Atari 5200 | Atari800, forced 5200 mode | `.a52`, `.car`, `.bin` | None: bundled open-source Altirra replacement OS |
| Atari 7800 | ProSystem | `.a78`, `.bin` | None |
| Atari Lynx | Handy | `.lnx`, `.lyx` | `lynxboot.img`, 512 bytes |
| Sega SG-1000 | Genesis Plus GX | `.sg` | None |
| Master System | Genesis Plus GX | `.sms` | None; optional Light Phaser and paddle peripherals |
| Sega SC-3000 | PicoDrive | `.sc` | None |
| Game Gear | Genesis Plus GX | `.gg` | None |
| NES/Famicom | FCEUmm, QuickNES | `.nes` | None |
| Famicom Disk System | FCEUmm + standard disk adapter | `.fds` | `disksys.rom`, 8,192 bytes |
| Game Boy / Game Boy Color | Gambatte | `.gb`, `.gbc` | None |
| Super Nintendo | Snes9x 2010 | `.sfc`, `.smc` | None for ordinary cartridges; special coprocessor content may have core-specific needs |
| PC Engine / TurboGrafx-16 | Beetle PCE Fast | `.pce` | None |
| PC Engine CD | Beetle PCE Fast | `.cue` + tracks, `.chd`, `.m3u` | `syscard3.pce`, 262,144 bytes (also accepts a 512-byte copier header) |
| Mega Drive / Genesis | Genesis Plus GX | `.md`, `.gen`, `.smd`, `.bin` | None; optional Mega Mouse peripheral |
| Mega-CD / Sega CD | Genesis Plus GX | `.cue` + tracks, `.chd`, `.iso`, `.m3u` | Automatically selects USA/Europe/Japan from media; `bios_CD_U.bin` / `bios_CD_E.bin` / `bios_CD_J.bin`, 131,072 bytes each; only the selected region is required |
| Sega 32X | PicoDrive | `.32x` | Core's replacement bootstrap; no external BIOS required for this profile |
| Neo Geo AES / MVS | Geolith | `.neo` cartridges | AES: `aes.zip`; MVS: `neogeo.zip`. [Regional BIOS members](media-regions.md) are validated for the selected Japan/USA/Europe/Asia machine. Per-game region choice selects USA/Japan/Europe/Asia |
| Virtual Boy | Beetle VB | `.vb`, `.vboy` | None |
| Game Boy Advance | mGBA | `.gba`, `.agb` | None: built-in HLE BIOS |
| Neo Geo Pocket | Beetle NeoPop | `.ngp` | None: built-in HLE BIOS |
| Neo Geo Pocket Color | Beetle NeoPop | `.ngc`, `.ngpc`, color-header `.ngp` | None: built-in HLE BIOS |
| WonderSwan | Beetle WonderSwan | `.ws` | None |
| WonderSwan Color | Beetle WonderSwan | `.wsc` | None |
| Nintendo 64 | Mupen64Plus-Next + GLideN64/HLE RSP | `.z64`, `.n64`, `.v64` | None for ordinary cartridges; 64DD is not exposed |
| Dreamcast VMU | VeMUlator, HLE | `.vms`, `.dci`, `.vmu`, raw 128 KiB `.bin` mini-game cards | None; [VMU behavior and limitations](vmu.md) |
| Sega Dreamcast | Flycast, ARM64 JIT/GLES | `.gdi` + tracks, `.cdi`, `.chd`, `.cue`, `.m3u`, homebrew `.elf` | `dc/dc_boot.bin` (2 MiB), `dc/dc_flash.bin` (128 KiB) |
| Nintendo GameCube | Dolphin Libretro, ARM64 JIT/GLES | `.gcm`, `.iso`, `.rvz`, `.gcz`, `.dol` | Free core data ships with Play |
| Nintendo Wii | Dolphin Libretro, ARM64 JIT/GLES | `.wbfs`, `.wia`, `.wdf`; selected `.iso`, `.rvz`, `.gcz`; `.wad` after NAND import | Free core data ships with Play; Classic Controller profile is the default frontend input; import your own BootMii/vWii NAND for WiiWare |
| PlayStation 2 | Play!, ARM64 JIT/GLES | `.iso`, `.cue`, `.chd`, homebrew `.elf`; selected PS2 `.cso` | HLE firmware |
| Original Xbox | xemu Libretro, ARM64 TCG/Vulkan | `.iso`, `.xiso` | Android 10+, compatible Vulkan GPU, `xemu/mcpx_1.0.bin` (512 bytes), `xemu/Complex_4627v1.03.bin` (256 KiB or 1 MiB) |
| PlayStation | PCSX-ReARMed, ARM64 recompiler/NEON GPU | `.cue` + tracks, `.chd`, `.pbp`, `.m3u`, PS-X `.exe` | `scph5500.bin` / `scph5501.bin` / `scph5502.bin`, 524,288 bytes; only the media region is requested via InfiniSelect |
| PlayStation Portable | PPSSPP, GLES | `.iso`, `.cso`, `.pbp`, homebrew `.elf` | None; pinned replacement fonts and core data ship with Play |
| Nintendo DS | DeSmuME, software renderer/ARM interpreter | `.nds` | None for the bundled HLE profile; melonDS remains a firmware-requiring manual alternative |
| Nintendo 3DS | Citra, ARM64 Dynarmic/GLES | decrypted `.3ds`, `.cci`, `.cxi`, homebrew `.3dsx` | None for supported decrypted content; proprietary keys/system archives are not included |

Neo Geo uses the TerraOnion `.neo` format; Geolith does not load MAME-style ZIP game sets. No game conversion or copyrighted game content is distributed. The core also contains Neo Geo CD functionality, but the app does not expose a Neo Geo CD profile in this batch.

Unambiguous filename extensions select their system automatically. Generic `.bin`, `.rom`, `.iso`, `.cue`, `.chd` and `.m3u` files use the system selected before import. SG-1000/Master System/Game Gear force their machine type rather than relying solely on cartridge heuristics. SC-3000 uses a separate PicoDrive profile and supports hardware and on-screen keyboards. Sega CD selects its regional entry from imported media at launch; see [media regions](media-regions.md). The 32X profile uses a six-button pad; Mega Drive/Genesis and Sega CD default to the original three-button arrangement. Master System paddle and Genesis Mega Mouse peripherals are optional per game; see [paddle and mouse controls](paddle-mouse.md). The 5200 profile includes the complete keypad and analog stick. Neo Geo uses the four colored arcade buttons, and Virtual Boy uses two distinct D-pads.

PC Engine CD trims ten scanlines of bottom overscan by default to hide edge artifacts such as repeated tiles. Use **Pause → Trim bottom edge** to show the full frame for a game. The setting takes effect during play and is saved per game.

Virtual Boy defaults to flat red/black output. Tap the rendered game screen to reveal the stereo output slider; see [stereoscopic output](stereo.md) for anaglyph, parallel, cross-eye, Cardboard and tilt modes. The right hardware stick controls the second D-pad.

Source compatibility references: [Genesis Plus GX](https://docs.libretro.com/library/genesis_plus_gx/), [PicoDrive](https://docs.libretro.com/library/picodrive/), [Beetle PCE Fast](https://docs.libretro.com/library/beetle_pce_fast/), [Atari800](https://docs.libretro.com/library/atari800/), [Geolith](https://docs.libretro.com/library/geolith/), [Beetle VB](https://docs.libretro.com/library/beetle_vb/). See [validation](validation.md) for the distinction between a bundled core and tested games/devices.

GBA and Neo Geo Pocket playback are user-confirmed; Pocket Color and WonderSwan/Color still await device/game confirmation.
GBA keeps its A/B, L/R and Start/Select controls. Pocket/Color use a joystick,
A/B and OPTION. WonderSwan/Color show the eight physical X1–X4/Y1–Y4 buttons,
A/B and START. The additional **ROTATE** control sends the core's display-toggle
button; physical X/Y labels retain their mappings across display rotation.
USB gamepads use the D-pad/left stick for X1–X4 and R2/R/L2/L for Y1–Y4.
The host fits horizontal and vertical games at the largest aspect-correct size
inside the near-full-view area in either orientation. Customizable touch controls
overlay the display. Cartridge `.ngp` headers distinguish Pocket
Color titles using that shared suffix, and saved system hints survive import.
Sources: [mGBA](https://github.com/libretro/mgba),
[Beetle NeoPop](https://github.com/libretro/beetle-ngp-libretro),
[Beetle WonderSwan](https://github.com/libretro/beetle-wswan-libretro).


InfiniPlay 0.4.2 adds a per-game Bob deinterlacing toggle for N64. It starts off because Bob can soften progressive video; turn it on for visible combing.

The user confirmed N64 and DS playback on 2026-11-20. PlayStation, PSP and 3DS
remain implemented but unconfirmed on Android with retail games. N64 and PSP
use GLES; Citra requires OpenGL ES 3.2 and the launcher rejects older GPUs
clearly. DS/3DS retain stacked screens with bottom-screen touch input. Displays
align near the top of the play area; the DS default gap is 64 native pixels. Citra uses the exact zero-gap top/bottom core layout and native
resolution; the app supplies the physical gap. Encrypted 3DS games, CIA
installation and DSi are not supported by this profile. PSP core assets are
installed in private storage automatically before launch. PlayStation uses the
existing missing-BIOS prompt and removable-media controls. Generic disc/ELF/PBP
extensions remain ambiguous and ask for a system once. `.cso` selects PSP;
`.3dsx` selects 3DS; a PS-X EXE signature selects PlayStation.

## Version 0.5.0 batch

| System | Core | Content | Firmware |
| --- | --- | --- | --- |
| Atari Jaguar | Virtual Jaguar | `.j64`, `.jag`, `.abs`, `.cof`; ambiguous `.rom`/`.bin` require system choice | Built-in HLE cartridge boot |
| 3DO | Opera | `.iso`, `.cue` + tracks, `.chd`, `.bin` | Pinned open-source opera-boot replacement, GPL-2.0-only |
| Sega Saturn | Beetle Saturn | `.cue` + tracks, `.chd`, `.m3u` | `sega_101.bin` and `mpr-17933.bin`, 524,288 bytes each |
| CHIP-8 | JAXE | `.ch8`, `.c8`, `.hc8` | None |
| Super-CHIP | JAXE | `.sc8`, `.schip.ch8` | None |
| XO-CHIP | JAXE | `.xo8`, `.xo.ch8` | None |
| Mega-Chip | Cadmium RS-M8001 adapter | `.mc8`, `.megachip.ch8` | None |

Saturn uses automatic media-region detection and requests only the matching BIOS
file; [manual fallback](media-regions.md) handles unreadable headers. Selection and staging use InfiniSelect. No
proprietary BIOS is shipped. Opera uses its upstream included open-source
[opera-boot](https://github.com/trapexit/opera-boot) replacement; compatibility
with real games still needs device confirmation. Jaguar CD remains outside the
exposed cartridge profile.

The first three CHIP-8-family profiles share JAXE's opcode interpreter. The CHIP-8 profile keeps
its default quirks; Super-CHIP uses JAXE's legacy preset and XO-CHIP uses its XO
preset. The profiles are not automatic opcode dialect detectors: use the
appropriate extension/profile, and expect unusual historical interpreters to
need further compatibility work. CHIP-8X and CHIP-10 are roadmap
entries, not supported dialect claims. A full 1–F/0 keypad maps to the core's
public RetroPad inputs. Jaguar exposes A/B/C, Pause/Option and all twelve keypad
keys; Saturn uses a six-button pad with L/R; 3DO exposes A/B/C, L/R, P and X.
For Famicom BASIC, FCEUmm can connect its Family Keyboard expansion from the
pause menu; its on-screen keyboard and hardware-keyboard events leave the two
standard controller ports available.

All four engines are source-built at exact pins with unmodified upstream
checkouts. New profiles remain awaiting device/game confirmation. Saturn uses
the portable core build rather than promising device-specific performance.

Master System [Yamaha YM2413 FM audio](master-system-fm.md) offers per-game Auto/On/Off selection in the pause menu, applied on the next launch.

Supported single-session Nero NRG CDs can now be imported for PlayStation,
Saturn, Sega CD, PC Engine CD and 3DO. They normalize to the existing BIN/CUE
core inputs; this does not add DVD or multisession support. Encoded CUE audio
uses Sound's installed codecs and CD PCM preparation. See [media import](media-import.md).

Vectrex uses pinned VecX with software vector rendering, a 33:41 display, analog joystick and four numbered buttons. `.vec` selects Vectrex; ambiguous `.bin` requires a system choice. Vectrex playback was confirmed by the user on 2026-12-04.

Vectrex: VecX software renderer, `.vec` cartridges (or `.bin` with system choice), analog joystick and buttons 1–4. Requires a user-supplied 8,192-byte `vecx.bin` system ROM through the standard firmware prompt. The app-generated VecX source view removes upstream embedded BIOS arrays and reads this file instead; upstream sources remain unchanged. Color overlays and 3D accessories are not integrated. Vectrex playback was confirmed by the user on 2026-12-04.

3DO input: the session explicitly connects Opera port 0 as a standard joypad and disables unused ports, with one active input device for compatibility. Touch controls include A/B/C, L/R, P and X plus the D-pad. Native checks inspect Opera’s peripheral bus for every direction/button press and release; game/device controller acceptance remains pending.

See [later-console engines](modern-engines.md) for streaming adapters, Xbox CHD limitations, build prerequisites and validation scope.


### InfiniFarm CHIP-8 timing

Automatic speed is enabled by default for CHIP-8, Super-CHIP, XO-CHIP and
Mega-Chip. The app-owned JAXE frontend adapter and Mega adapter profile executed
`FX15`/`FX07` timer-polled loops, estimate productive work with 20% headroom,
and regulate with rolling confidence-scored samples. Timerless or inconclusive
ROMs retain architecture-specific fallback clocks. Recognized timer busy-waits
yield safely; CHIP-8 delay and sound timers remain at 60 Hz even when Mega video
runs at 50 Hz. Automatic and manual IPS choices persist separately per ROM hash.
The existing defaults remain 1,000 IPS for ordinary JAXE, 50,000 for recognized
IFARM8 ROMs, and 500,000 for Mega.
Octo/C-Octo support configurable cycles per 60 Hz frame, including 1,000 cycles
per frame (60,000 instructions/second), so this is a portable emulator-speed
setting rather than an InfiniPlay-only opcode or memory extension.

### Mega-Chip and adjustable CHIP-8 clocks

Mega-Chip now has a separate bundled Cadmium RS-M8001 adapter, 256×192 color
video and PCM. JAXE itself still has no Mega support. All four profiles provide
a pause-menu per-game logarithmic instruction-rate control. See
[CHIP-8 family emulation](chip8-family.md) for limits, defaults and validation.
