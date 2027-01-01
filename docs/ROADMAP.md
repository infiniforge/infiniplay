# InfiniPlay roadmap

Status: `[ ]` unimplemented · `[?]` implemented but untested · `[x]` tested.

A system is **tested** here only after interactive device/game validation. Automated tests are listed separately in [validation](validation.md); native synthetic probes do not certify game compatibility. A controller profile/manual core-import path counts as implemented but untested and is identified below.

Device playback confirmed by the user on 2026-11-19 and 2026-11-20 for the nineteen checked systems below. This records reported playback, not exhaustive game, save, controller or lifecycle coverage.

The first core bundle focuses on systems through the SNES era plus Sega add-ons, Neo Geo and Virtual Boy. Version 0.3.0 adds GBA, Neo Geo Pocket/Color and WonderSwan/Color; generated-program checks do not mark them device-tested. Version 0.4.0 bundles the existing N64/PlayStation/PSP/DS/3DS profiles. The user confirmed N64 and DS playback on 2026-11-20; PlayStation, PSP and 3DS still await interactive confirmation. This document preserves the full longer-term system list. See [bundled systems](systems.md) for formats and firmware.

## Atari

- [x] Atari 2600
- [x] Atari 5200
- [x] Atari 7800
- [x] Atari Lynx
- [?] Atari Jaguar — bundled Virtual Jaguar; cartridge profile
- [ ] Atari Jaguar CD

## Nintendo

- [x] Famicom / NES
- [?] Famicom Disk System
- [x] Super Famicom / SNES
- [x] Game Boy
- [x] Game Boy Color
- [x] Virtual Boy
- [x] Nintendo 64 — bundled Mupen64Plus-Next
- [x] Game Boy Advance — bundled mGBA; gpSP remains a manual core import
- [x] GameCube — bundled Dolphin Libretro; generated DOL startup probe, controller and video path verified
- [?] Wii — bundled Dolphin Libretro profile, NAND import and WiiWare launch path; retail Wii disc/device validation pending
- [x] Nintendo DS — bundled DeSmuME; DSi support remains unimplemented
- [?] Nintendo 3DS — bundled Citra; decrypted content and OpenGL ES 3.2 required
- [ ] Nintendo Wii
- [ ] Nintendo Wii U
- [ ] Nintendo Switch

## Sega

- [x] SG-1000
- [x] Master System / Mark III
- [x] Game Gear
- [x] Mega Drive / Genesis
- [?] Mega-CD / Sega CD
- [x] 32X
- [ ] Sega CD + 32X
- [?] Saturn — bundled Beetle Saturn; BIOS required
- [?] Dreamcast VMU — bundled VeMUlator HLE mini-games, live LCD and Dreamcast checkpoint handoff; generated programs tested, device flow pending
- [?] Dreamcast — bundled Flycast; generated SH-4 ELF startup probe, retail/device validation pending

## NEC

- [x] PC Engine / TurboGrafx-16
- [?] PC Engine CD / TurboGrafx-CD
- [?] Super CD-ROM² — included by PC Engine CD with System Card 3
- [ ] SuperGrafx
- [ ] PC-FX

## SNK

- [?] Neo Geo AES / MVS
- [ ] Neo Geo CD
- [x] Neo Geo Pocket
- [?] Neo Geo Pocket Color

## Sony

- [?] PlayStation — bundled PCSX-ReARMed; user BIOS required
- [?] PlayStation 2 — bundled Play!; ART/GLES and generated MIPS program checks, retail/device validation pending
- [?] PlayStation Portable — bundled PPSSPP
- [ ] PlayStation Vita
- [ ] PlayStation 3

## Microsoft

- [?] Original Xbox — bundled xemu Libretro; Vulkan host and native API checks, BIOS/game boot validation pending
- [ ] Xbox 360

## Other consoles and handhelds

- [ ] ColecoVision
- [ ] Mattel Intellivision
- [x] Vectrex — bundled VecX; playback confirmed by the user on 2026-12-04
- [ ] Magnavox Odyssey²
- [ ] Fairchild Channel F
- [ ] Bally Astrocade
- [ ] Emerson Arcadia 2001
- [?] 3DO Interactive Multiplayer — bundled Opera; rendering/FMV user-confirmed, controller fix awaiting device confirmation
- [ ] Philips CD-i
- [?] Bandai WonderSwan
- [?] WonderSwan Color
- [ ] Amiga CD32
- [ ] FM Towns Marty
- [ ] Bandai Playdia
- [ ] Watara Supervision

## CHIP-8 family

- [?] CHIP-8 — bundled JAXE
- [?] Super-CHIP — bundled JAXE, separate compatibility profile
- [?] XO-CHIP — bundled JAXE, separate compatibility profile
- [ ] CHIP-8X
- [ ] CHIP-10
- [?] Mega-Chip — bundled Cadmium RS-M8001 adapter; native palette/PCM checks pass; device acceptance pending


### Reported CHIP-8 family bugs

- [ ] Investigate suspected stale ROM reuse when reopening a rebuilt ROM with
  the same filename/URI. InfiniFarm XO appeared to retain an older palette;
  unique build-number filenames are the current workaround. Reproduce with
  changed ROM bytes under the same name, compare with a renamed copy, and check
  import/private-working-copy invalidation. Preserve game/save identity while
  refreshing changed source content. User-reported suspicion; not yet reproduced
  or fixed. No emulator implementation change requested at this stage.

### Planned CHIP-8 family settings

- [x] Automatic timer-aware instruction-rate governor for CHIP-8, Super-CHIP,
  XO-CHIP and Mega-Chip; confidence-scored rolling IPS with 20% headroom,
  recognized busy-wait yielding, 60 Hz timers, per-ROM automatic cache and
  separate manual override. Generated JAXE/Mega probes cover timer-polled and
  timerless ROMs. Android interaction and sustained device pacing remain pending.


The 0.5.0 batch adds Jaguar cartridges, 3DO, Saturn and the first three CHIP
profiles. These statuses describe integration, not device/game validation.
