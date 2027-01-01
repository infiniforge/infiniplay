# CHIP-8 family emulation

CHIP-8, Super-CHIP and XO-CHIP retain their bundled JAXE implementation and
existing compatibility options. Mega-Chip uses a separate app-owned Libretro
adapter around three unmodified, hash-locked Cadmium RS-M8001 interpreter files
at revision `77fe529471d704bda7f9947b7619aba44719ff02` (MIT). It runs in process;
no other emulator application is needed. The normal private import, keypad and
session lifecycle paths are shared.

## Speed control

Open the pause menu and choose **Emulation speed**. **Automatic speed** is enabled
by default. The governor watches executed instructions for `FX15` delay-timer
initialization followed by an `FX07` conditional polling loop. It counts productive
instructions between timer synchronization points, excludes recognized polling
loops, applies about 20% headroom, and uses a confidence-gated rolling median with
bounded smoothing. Recognized timer waits yield the CPU safely until the next
architectural timer tick. A ROM without reliable timer evidence keeps its
architecture/content fallback rate.

The current automatic IPS is displayed in the dialog and cached by ROM SHA-256
and core. Unchecking Automatic speed enables the logarithmic 60–500,000
instructions/second slider. The manual IPS is retained independently when
automatic mode is enabled again. Both the mode and manual rate persist per ROM;
separate cores do not share settings. The dialog pauses emulation while editing.

Fallbacks remain 1,000 instructions/second for ordinary JAXE ROMs, 50,000 for
version-1 IFARM8-marked InfiniFarm ROMs, and 500,000 for Mega. JAXE delay and
sound timers run at 60 Hz. Mega retains its 50 Hz video/audio frame cadence, but
its delay and sound timers use an independent 60 Hz accumulator. CPU-rate changes
do not change timer cadence or PCM pitch. Low manual rates can make games respond
slowly or miss intended events, and a device may fail to sustain high rates.
JAXE state restores reapply the selected automatic/manual mode and effective rate.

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
The app-owned Mega adapter serializes the full interpreter state, RAM, framebuffer,
audio playback, timers, and private key-wait flags. It validates the ROM identity
before restore; Mega snapshots use the same version-bound Libretro `.state`
format as other cores. Mega battery-backed SRAM is not claimed. Broader Mega game
compatibility remains unverified.

## Validation

`python3 scripts/test-chip8-speed.py` runs generated ROMs against the packaged
JAXE and Mega cores. It checks manual endpoint clocks and live changes, automatic
learning from timer-polled loops, timerless fallback rates, safe busy-loop yields,
60 Hz delay/sound timers across JAXE's 60 Hz and Mega's 50 Hz frame cadence,
JAXE state-clock reapplication, Mega full-state/RAM round trip, palette/PCM/input/reset
and 24-bit addressing. `Chip8SpeedTest` covers logarithmic mapping, fallback defaults,
automatic option routing and filename/core routing. `./build.sh` includes these
checks. UI gestures and sustained device pacing still need on-device acceptance.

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
