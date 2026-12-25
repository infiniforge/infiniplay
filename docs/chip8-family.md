# CHIP-8 family emulation

CHIP-8, Super-CHIP and XO-CHIP retain their bundled JAXE implementation and
existing compatibility options. Mega-Chip uses a separate app-owned Libretro
adapter around three unmodified, hash-locked Cadmium RS-M8001 interpreter files
at revision `77fe529471d704bda7f9947b7619aba44719ff02` (MIT). It runs in process;
no other emulator application is needed. The normal private import, keypad and
session lifecycle paths are shared.

## Speed control

Open the pause menu and choose **Emulation speed**. The slider spans 60 to
500,000 instructions per second on a logarithmic scale. Apply saves a separate
preference for this game and core; Cancel discards edits; Restore default removes
that preference and applies the content's normal clock immediately. The dialog
pauses emulation while editing. These are instruction rates, not hardware MHz
or a multiplier for frame rate.

JAXE defaults to 1,000 instructions/second. Version-1 IFARM8-marked InfiniFarm
ROMs for its three architectures default to 50,000. Mega defaults to 500,000.
An explicit preference wins over content timing. JAXE states contain their old
CPU frequency; after restoring a state, the session reapplies the current
preference (or content default) through the public variable API before running.

JAXE delay/sound timers keep their 60 Hz cadence. The Mega adapter owns a 50 Hz
clock and produces 882 stereo samples at 44,100 Hz per frame; changing CPU speed
changes neither timer frequency nor PCM playback pitch. Low speeds can make
programs respond slowly or miss intended events, and the host device may fail
to sustain high selected rates. The existing frame counter measures core frames,
not actual instructions per second. Mega CLS presents and yields the current
frame, and key waits idle the CPU; selected instruction rates are ceilings, not
a promise that a guest using these waits will execute that many instructions.

## Mega graphics and sound

The Mega profile produces 256×192 XRGB8888 video, native ARGB palette conversion,
indexed sprites and extended addresses in a 16 MiB guest RAM allocation.
Programmable PCM supports looping `0600`, one-shot `0601` and `0700` stop, using
unsigned 8-bit source samples resampled to stereo output. Audio events are
scheduled within the frame at instruction boundaries. InfiniFarm's Mega ROM
carries its own sky/brown/red palette; a grayscale XO theme does not supply or
limit that palette. InfiniFarm has only spawn/despawn cues, with F muting them.

`.megachip.ch8` and `.mc8` select Mega automatically. `.schip.ch8` and `.xo.ch8`
select their respective JAXE profiles. Generic `.ch8` selects ordinary CHIP-8;
use a dialect-specific filename for other content. Existing
imports are corrected using their filename through the normal routing policy.

The adapter selects standard RS-M8001 semantics, with its separate original-VIP
mode disabled. The frontend supplies CxNN with a full-period 32-bit xorshift
source, preserving random-byte AND mask semantics. The reference 256-byte table
permanently correlated one-worker rejection sampling with an unsuccessful birth
roll. ROM loads/resets normally seed from the monotonic clock; the optional
`infiniplay_mega_seed` core variable accepts a nonzero 32-bit number for
reproducible tests (default `auto`). Upstream source files remain unchanged.
It implements no XO profile and does not replace JAXE. Manual
Mega save states are unavailable: the upstream interpreter's private key-wait
state has no snapshot API, so the adapter declines rather than saving an
incomplete snapshot. Mega RAM and sound reset with the game; no SRAM is claimed.
Broader Mega game compatibility remains unverified.

## Validation

`python3 scripts/test-chip8-speed.py` runs original generated ROMs against the
packaged native cores: both endpoint clocks, live changes, independent timers,
JAXE state-clock reapplication, native Mega palette pixels, PCM loop/one-shot,
stop, reset, native CLS frame yields, a key press/release spanning frames, and 24-bit memory addressing
above 64 KiB, plus the random-table correlation regression. `Chip8SpeedTest` verifies logarithmic mapping, content defaults
and filename/core routing. The normal `./build.sh` includes these checks.

The optional actual-ROM check is reproducible with the port repository's ROM
and generated metadata (no game is bundled with InfiniPlay):

```
python3 scripts/test-infinifarm-mega.py /path/infinifarm.megachip.ch8 /path/build/megachip.json --screen build/mega-colony-native.png
```

The native 45,004-frame run covers 900.08 emulated seconds at seed 731: population
1–6, 24 observed increases and 21 decreases, 45 RGB colors, 895 distinct sampled
frames and 704 nonzero PCM batches from the actual ROM. Four RAM samples landed
between soil removal and destination writes; each returned to 8,417 cells on the
next frame. The test rejects a persistent deficit. There was no core shutdown.
These checks caught and now prevent the historical random-table birth lock.
The report is `build/mega-colony-native.json`; the PNG is a native framebuffer
capture, not an Android Activity screenshot.

On-device palette appearance, audible sound, UI gestures and sustained pacing
still require user confirmation. A successful Android build is not that proof.

The APK itself also passes `python3 scripts/test-chip8-apk.py`: packaged native
version `77fe529-adapter2`, 256×192 / 50 Hz / 44,100 Hz output, native clock/palette/
PCM/input/RNG checks, and an ART run of the APK's routing, keypad and speed-policy
DEX classes. The full `./build.sh` and its generated-core probes pass. The debug
APK was dispatched with `xdg-open`; installation and device acceptance are not
inferred from that dispatch.
