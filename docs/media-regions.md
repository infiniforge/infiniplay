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
the filename. Other systems retain their existing core/firmware policies;
HLE/region-free profiles do not acquire new BIOS requirements.

A matching installed BIOS avoids the prompt. A missing/wrong-size BIOS prompts
through InfiniSelect; selecting a candidate validates it before replacing the
canonical private file, then resumes the same pending launch. Cancel aborts the
launch. BIOS files and saves remain app-private and source media is unchanged.
The selected Sega CD region does not change the system-wide preferred core.
Existing per-game/core saves remain at their current paths; switching regional
core IDs retains those files but uses that profile's existing save directory.

Validation still checks firmware sizes, not authenticity or all possible BIOS
revisions. Supply the requested region's BIOS; renaming a different-region BIOS
does not convert it. No proprietary firmware is shipped or downloaded.

Implementation references: the pinned cores' `genesis/core/loadrom.c`,
`saturn/disc.c`, `saturn/mednafen/ss/ss.c`, `pcsx/libpcsxcore/misc.c` and
`pcsx/frontend/libretro.c`. BIOS conventions are also described by the
[Saturn core](https://docs.libretro.com/library/beetle_saturn/) and
[PCSX ReARMed core](https://docs.libretro.com/library/pcsx_rearmed/).
