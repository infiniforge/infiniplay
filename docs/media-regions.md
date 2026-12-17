# Media regions and firmware

InfiniPlay 0.5.11 checks already-imported private media on the launch worker before
opening the firmware prompt. This applies to new imports, Recents/Favorites and
external launches, including sets browsed through InfiniSelect inside archives.
It does not change the system-selection policy or read/decompress public sources
outside InfiniSelect.

| System | Detection | Launch and missing-BIOS behavior |
| --- | --- | --- |
| Sega CD / Mega-CD | `SEGADISCSYSTEM` and the security-code byte at data offset `0x20b`, matching pinned Genesis Plus GX | Selects `segacd_jp`, `segacd_us` or `segacd_eu` for this launch and requests only `bios_CD_J.bin`, `bios_CD_U.bin` or `bios_CD_E.bin` (131072 bytes) |
| Sega Saturn | `SEGA SEGASATURN` and its 16-byte area field at data offset `0x40` | Selects the matching public region option; requests `sega_101.bin` for Japan/Asia NTSC or `mpr-17933.bin` for other supported regions (524288 bytes) |
| PlayStation | License text in data sector 4 | Requests `scph5500.bin` for Japan, `scph5501.bin` for North America or `scph5502.bin` for Europe (524288 bytes); the core chooses the matching BIOS from its system directory |

Saturn supports North America, Japan, South Korea, Europe, Brazil, Asia NTSC,
Asia PAL and Latin America. Multi-region area headers follow the pinned core's
priority: U, J, K, E, B, T, A, L. The selected public option keeps firmware gating
consistent with that choice even when the core has game-specific database rules.
Sega CD follows the pinned core's security-code interpretation: `0x64` Europe,
`0xa1` Japan, otherwise USA after verifying the disc signature.

Reads are bounded to small headers and descriptors of at most 1 MiB. The CUE
probe skips audio, honors the first data track's INDEX 01 and handles cooked
2048-byte sectors, raw Mode 1/2 2352-byte sectors and Mode 2 2336-byte sectors.
Generated CCD/NRG/TOC CUEs and short boot aliases use this same path. M3U checks
all referenced discs; conflicting regions require a manual choice. Paths stay
inside the game's private import directory, including resolved aliases.

If no recognized header is available, a region chooser appears before the BIOS
prompt. This includes CHD/PBP, unsupported data modes, modified/homebrew headers,
missing data and conflicting playlists. The choice is remembered per game and
used on subsequent launches when automatic detection remains unavailable.
Detected media takes precedence over that fallback. No region is guessed from
the filename. Regional timing controls for other systems are listed below;
HLE/region-free profiles do not acquire new BIOS requirements.

A matching installed BIOS avoids the prompt. A missing/wrong-size BIOS prompts
through InfiniSelect; selecting a candidate validates it before replacing the
canonical private file, then resumes the same pending launch. Cancel aborts the
launch. BIOS files and saves remain app-private and source media is unchanged.
The selected Sega CD region does not change the system-wide preferred core.
Existing per-game/core saves remain at their current paths; switching regional
core IDs retains those files but uses that profile's existing save directory.

Sega CD checks the region field of the installed and newly selected BIOS files.
An unambiguous territory that differs from the requested slot prompts for a
replacement. Unknown and multi-region headers can still use their selected slot.
InfiniPlay does not ship or download firmware.

Implementation references: the pinned cores' `genesis/core/loadrom.c`,
`saturn/disc.c`, `saturn/mednafen/ss/ss.c`, `pcsx/libpcsxcore/misc.c` and
`pcsx/frontend/libretro.c`. BIOS conventions are also described by the
[Saturn core](https://docs.libretro.com/library/beetle_saturn/) and
[PCSX ReARMed core](https://docs.libretro.com/library/pcsx_rearmed/).

## All bundled regional systems (0.5.13)

Each emulator session starts with a fresh core-option map. The generated host
adapter clears both overrides and their update flag before the next core
registers its defaults. This prevents one game's regional or machine selection
from being inherited by another game in the same process. Sega CD explicitly
selects automatic CD hardware plus the required regional timing.

| System/profile | Automatic information | Applied behavior / fallback |
| --- | --- | --- |
| Mega Drive / Genesis, 32X | Verified SEGA header and country field; ordinary, byte-swapped and SMD cartridge headers | USA/Japan/Europe priority follows Genesis Plus GX; the 32X option also supports Japan PAL. Unknown headers retain native auto detection. |
| Master System, Game Gear | TMR SEGA cartridge header, including copier-prefix offsets | Japanese metadata selects Japan. Export/world metadata does not identify PAL versus NTSC; native detection remains active and the user can override it. Game Gear retains the core's handheld timing. |
| SG-1000 | Native core identification | Auto region, with per-game Japan/USA/Europe override. |
| NES | iNES and NES 2.0 timing fields | NTSC, PAL or Dendy. Multi-region, archaic/dirty and unreadable headers retain native auto/database detection. PAL/Dendy uses bundled FCEUmm if QuickNES was preferred, since QuickNES does not expose those timings. |
| Famicom Disk System | Fixed Japanese hardware profile | NTSC plus the existing `disksys.rom` gate. |
| SNES | Internal LoROM/HiROM/extended headers with checksum/complement, mapper and reset-vector checks; optional copier prefix | NTSC/PAL follows the pinned Snes9x country-code interpretation. Ambiguous or interleaved images retain the core's auto detection. |
| Sega CD, Saturn, PlayStation | Private disc-header probes described above | Matching BIOS gate, regional machine selection and explicit PAL/NTSC option where exposed. |
| Jaguar | Native title-database defaults | Auto preserves the core's per-title defaults. An explicit USA/Europe override selects NTSC/PAL and disables those defaults so they cannot override the chosen timing; other per-title compatibility/performance presets are also disabled for that override. |
| 3DO | No reliable territorial metadata in the supported import path | Asks Japan/USA/Europe once per game; Europe selects PAL1, Japan/USA NTSC. The pinned region-free Embedded Opera Boot remains the firmware policy; no retail BIOS is fabricated or downloaded. PAL2 resolution and optional retail BIOS/font selection are not exposed here. |
| Neo Geo AES/MVS | Cartridges commonly serve several territories | Asks USA/Japan/Europe/Asia once per game and uses Geolith's regional machine option. Existing BIOS archives and validation remain required. |
| 3DS | Citra's native automatic region handling | Explicit Auto, with Japan/USA/Europe/Australia/China/Korea/Taiwan overrides. Supported decrypted content retains the existing firmware policy. |
| Atari 2600, Atari 7800, N64 | The pinned cores already select region from their own cartridge metadata/databases | Keep native detection; these core revisions expose no matching frontend region override. The host option reset still applies. |
| Atari 5200, Lynx, GB/GBC, GBA, Neo Geo Pocket/Color, WonderSwan/Color, Virtual Boy, PC Engine/CD, PSP, DS, CHIP-8 variants | Existing fixed hardware, native identification or region-free/HLE behavior | No invented PAL variant or additional geographic BIOS requirement. Existing firmware requirements remain. |

For Sega CD, open the pause menu and choose **Video standard**. **Auto (BIOS)**
uses PAL for a Europe BIOS slot and NTSC for a North America or Japan slot.
**PAL (50 Hz)** and **NTSC (60 Hz)** override video timing and the master clock
independently of region and BIOS. The per-game setting applies after reset or
relaunch. **Reset game** saves battery-backed memory, closes the running
session and boots the prepared game through its firmware with fresh region
and timing settings.

European Mega-CD uses PAL hardware. Japanese Mega-CD uses NTSC. Japan PAL is
an independent region/TV combination exposed by PicoDrive, not the ordinary
Japanese Mega-CD profile. Geographic region, video timing, language and BIOS
identity are separate facts; an unknown header is not classified from its name.

The pause menu's **Region** action stores a per-game override for the next reset
or launch.
**Auto** removes that override and the old manual fallback. An explicit override
wins over automatic detection; without one, the detected region wins over the
remembered unknown-media choice. Media requiring a region decision asks before
BIOS selection; native-auto profiles can continue with their core's detection.
Changing a profile can select a different existing save directory; prior saves
are retained. All source access remains through InfiniSelect, and the bounded
header probes operate only on private imported copies.

Debug reports add firmware SHA-1 and CRC32 alongside the previous hashes. The
Genesis adapter logs its actual machine-region register, PAL/NTSC mode, loaded
BIOS-region tag, loaded BIOS CRC32 in source byte order, master clock, mount
status and track count. Comparing that
CRC with the selected private file distinguishes a stale/different loaded BIOS
from a requested-region mismatch. This is diagnostic metadata, not a BIOS dump
or proof that an unknown BIOS revision matches its filename.

Neo Geo archive validation follows the selected hardware region. AES Japan
needs `neo-po.bin`; other AES regions use `neo-epo.bin`, alongside `000-lo.lo`.
MVS requires `japan-j3.bin` (Japan), `sp-u2.sp1` (USA), `sp-s2.sp1` (Europe), or
`sp-45.sp1` (Asia), plus `000-lo.lo`, `sfix.sfix` and `sm1.sm1`. A USA-only archive
cannot satisfy the Japan gate. The InfiniSelect picker validates the pending
region's exact member set before replacing the private ZIP; full archives with
several regions remain usable. Source archives are unchanged.

For a future core, add its public regional options, media evidence and firmware
member/name requirements together. Use native auto detection when metadata is
ambiguous; require a user choice when the core exposes no reliable auto mode.
Add generated tests for the launch gate and actual native region where possible.
Regional policy must not introduce a public-storage reader or modify upstream
checkouts.

Firmware validation checks sizes and the Sega CD territory field. Neo Geo also
checks the selected regional ZIP members. Hashes identify the bytes
for diagnostics and do not certify region-free behavior. Firmware identity,
known supported territories and emulated video timing must remain separate in
any future catalog. Unknown modified BIOSes must remain unverified rather than
being rejected solely for a differing hash or declared universally compatible.

Save states made under a different region or timing may be incompatible; this
policy does not convert them. Existing save/state files remain at their current
per-game/core paths. Returning to the original region/core retains access to
that profile's files.

The Genesis wrapper also clears the cached CD-BIOS loaded flag at a new content
launch. The pinned core keys that cache only by region and can retain old bytes
if a BIOS file was replaced while the same library stays loaded. The new launch
reads the current private firmware file. A generated same-region replacement
probe reproduces the old cache behavior and checks the loaded CRC after the fix.
This does not change the user-selected BIOS file or patch its contents.

The native CRC is captured immediately after BIOS file loading, before byte
swapping and the core's later in-memory interrupt-vector initialization. Hashing
the running BIOS would otherwise differ legitimately from the source file.
