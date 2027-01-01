# Validation

Version 0.4.2 was built on Android ARM64/Termux with JDK 21, Gradle 9.7.1, AGP 8.9.2, Kotlin 2.2.20, SDK 36 and Clang 21. The root `./build.sh --max-workers=2 --console=plain` runs the independent build and tests. Desktop NDK construction is configured but has not been exercised here.

N64 Bob deinterlacing is selectable per game and replaces the final GLES pass with direct core-framebuffer sampling. The near-full-view layout scales aspect-correct game images to the largest available size in portrait and landscape, anchors them near the play-area top and preserves DS/3DS source proportions and hinge spacing. The latest Android build and native checks pass; visual acceptance of both the filter and enlarged layouts remains pending on device.

The Termux native probe explicitly loads the staged `libc++_shared.so` by absolute path before opening any cores. It does not require `LD_LIBRARY_PATH` or `LD_PRELOAD`; APK libraries retain no Termux-specific RPATH. To verify the shell-independent path, run `env -u LD_LIBRARY_PATH -u LD_PRELOAD ./build.sh --max-workers=2 --console=plain`.

Automated checks:

- 61 portable JUnit tests: console layouts and top positioning, the 64-pixel DS hinge default and proportional scaling, unique controls, button positions/markings, theme differences, bounded edits, invalid geometry, 3DS screen-width ratio, touch rejection/mapping, physical-gamepad dead zones, overlapping input release, disconnect cleanup, firmware launch policy, safe M3U/CUE parsing and Genesis cartridge routing, including correction of older library entries; handheld routing/controls and launch gating across duplicate selections, chained work, firmware prompts, cancellation, errors and emulator return.
- 26 InfiniSelect JVM tests, including bounded interoperable .iflink parsing, identity deduplication, independent favorites, caller action IDs/labels and rejection of invalid action arrays, directory JSON bounds, caller namespace/path confinement and initial list/icon preferences. The library also builds/tests independently.
- ABI/initialization/extension checks for all twenty-one packaged cores. Generated original programs exercise NES, GB, SG-1000/Master System/Game Gear, Mega Drive through both Sega cores, PC Engine and Atari 2600; the pinned SNES core's original renderer-test generator exercises SNES. Each checks 120 video/audio frames and a save-state round trip. A `.gen` probe also forces the app's Mega Drive hardware option and checks the pinned core's actual machine identifier after running the 8-bit Sega profiles.
- FDS rejection without `disksys.rom`; a generated original boot stub and six-side blank FDS image test actual core callbacks for eject, select every side, insert, invalid side and inserted-side-change rejection, video/audio and serialization. This does not test retail games or real firmware compatibility.
- PCE CD: a generated boot stub plus three blank CUE/BIN discs loaded through M3U verify actual eject/select/insert callbacks, inserted-disc-change rejection, frames/audio and serialization. These are test stubs, not substitute console firmware or real-game compatibility checks.
- Dependency pins, Android assembly, native SONAME/runtime dependencies, 16 KiB page alignment, packaged ABI, absence of broad storage permissions in the APK manifest and transparent icon assets.

The APK signature verifies and the packaged offline notices include explicit Libretro acknowledgments and the API header license. The build succeeds with a D8 warning about rewriting Kotlin metadata for PlayActivity; no reflection-based use of that metadata is part of the app. Broader interactive validation remains pending; user-confirmed playback is recorded below.

The user confirmed device playback on 2026-11-19 for SG-1000, Master System, Game Gear, NES, Game Boy, Game Boy Color, SNES and PC Engine. The user also confirmed Genesis after its `.gen` routing correction. The user subsequently confirmed Atari 2600, Atari 5200, Atari 7800 and Atari Lynx after the Folder 0.1.13 container-verification fix. The user also confirmed Virtual Boy and Sega 32X. The user subsequently confirmed Game Boy Advance and Neo Geo Pocket. On 2026-11-20, the user confirmed Nintendo 64 and Nintendo DS. These reports establish playback for nineteen systems, not exhaustive game, save, input or lifecycle coverage. No Android device is connected to the development tools. The 0.2.3 Folder-owned embedded UI, relay paging and storage ownership, incoming View/Share grants, firmware-assisted immediate launch and both list/icon toggles need device acceptance. Still required on hardware: USB/Bluetooth hotplug and simultaneous fingers, portrait/landscape transitions during play, InfiniSelect cancellation/relaunch and provider sibling grants, audio lifecycle, SRAM persistence after background/restart, state slots, real FDS firmware/game playback and multi-CD changes with an imported compatible core. Automated parser and FDS adapter tests do not establish multi-CD game compatibility.

The [first batch of vintage systems](systems.md) has bundled cores. N64 and DS playback are confirmed; PlayStation, PSP and 3DS have bundled defaults awaiting device confirmation. gpSP and melonDS remain optional manual imports. Core libraries must be Android ARM64 Libretro/GLES-compatible; arbitrary core binaries are not guaranteed to work. DS/3DS rendering assumes the documented zero-gap top/bottom source layout. The DS gap defaults to 64 native pixels after the spacing adjustment; the 3DS gap remains provisional and adjustable rather than an exact measured hardware value. Controller art is hardware-inspired, not manufacturer artwork. Unusual controller mappings may need future per-device remapping.

Libretro does not provide a universal game-wants-new-disk event, so the Eject/Open control is available whenever the core exposes removable media. Games show their own disk prompts. M3U/CUE references outside the selected directory, nested M3U and inaccessible siblings are rejected clearly. Compressed-ROM archives are not unpacked by the app; use a supported core/source provider or extract them first. Save export, arbitrary library deletion and a core downloader are not implemented in this initial build.


The 0.2.3 gateway change passed the standalone selector AAR/JVM build, compilation
of its Android device-test APK, the Play build, 42 portable core checks and all
13 native core probes/generated programs. The selector has 19 JVM tests;
Folder's filename/view code is app-owned again, and its existing regression tests
remain there. The new EmbeddedBrowserDeviceTest checks Folder-owned accessibility
nodes, actual breadcrumb navigation, selected-file grants and Folder state
restoration after surface re-creation. It has been compiled, not executed:
`adb devices -l` reports no attached device. Cross-app input/rendering, Favorites
menus, rotation, process-death recovery and fallback still need device acceptance.
The APK check verifies that Play requests no broad storage permissions. Install
both updated APKs for complete Folder embedding; see [browser behavior](browser.md).

The 0.2.4 callback transport fix builds against InfiniSelect 0.2.1. The selector
AAR and its 19 JVM tests pass; the Android instrumentation APK also compiles.
Two new Android parcel tests cover callback unmarshalling with a platform-only
class loader, original handler dispatch and payload delivery, including progress
callbacks. These Android tests have not been executed here because no device is
attached. The reported ClassNotFoundException identifies the callback subclass
in 0.2.3; cross-app browser acceptance on the updated APK still needs hardware.

The full 0.2.4 Play build passed 42 portable application tests, 19 selector JVM
tests and all thirteen native-core probes/generated-program checks. APK
verification passed ARM64/16 KiB/native-dependency and notices checks; its
signature verifies and its manifest declares no permissions.

The 0.2.5 browser update pins InfiniSelect 0.2.2 and requires Folder 0.1.9 for
locked collection roots and a flat embedded frame. Recents/Favorites use locked
roots; Open uses unrestricted Virtual root. The Android instrumentation suite
now injects physical taps instead of accessibility click actions, hosts the
browser away from screen origin, and covers locked-root Back, surface
restoration and switching back to Open. Its APK compiles; execution and visual
alignment confirmation remain pending on an attached device.

The full 0.2.5 Play build passed 42 portable application tests, 19 selector JVM
tests and all thirteen native-core checks. The signed APK verifies ARM64,
16 KiB native alignment, portable dependencies, notices and no permissions.

Version 0.2.6 uses InfiniSelect 0.2.3's general .iflink model, including
directory targets and arbitrary absolute URI schemes. A directly delivered
directory shortcut navigates through Folder's embedded gateway; game-specific
Favorites checks belong to Play. The selector's standalone AAR/JVM build passes
21 tests and its instrumentation APK compiles. Folder's target-routing tests
cover local/network/SAF directories, linked archives, app/custom URI handlers
and preservation of original game-link metadata. UI and actual URI-handler
acceptance still require device execution.

The full 0.2.6 Play build passed 42 portable application tests, 21 selector JVM
tests and all thirteen native-core checks. APK signature, ARM64/native
dependencies, 16 KiB alignment, notices and permission checks pass.

The 0.2.7 resource-URI fix pins Select 0.2.4. Five new regression tests reproduced
the strict Java URI failure for names with spaces before the fix; all 26 selector
JVM tests now pass. They cover the reported filename pattern, raw/encoded identity
round trips, existing-link deduplication and directory JSON, while preserving
relative-resource and temporary-relay rejection. Folder 0.1.12 uses Store 0.1.1
to encode the SFTP filename component at its source. Actual SFTP import still
needs confirmation on the user's device.

The full 0.2.7 Play build passed 42 application tests, 26 selector JVM tests and
all thirteen native-core checks. APK signature, ARM64/16 KiB/native-dependency,
notices and permission checks pass. Store 0.1.1 separately passes 124 JVM tests,
including SFTP encoding of spaces/exclamation marks and Unicode-preserving
filename round trips; its standalone AAR also builds.

Version 0.2.8 adds caller-defined **Open in emulator** to the embedded and
floating game pickers, and **Use as firmware** to firmware selection. It uses
existing selector action IDs/results and Folder's actual long-press menu. Game
ZIPs are accepted by the picker and staged intact; a compatible core is still
required. No browsing, core, protocol or storage-permission changes were needed.
The full standalone build passes 42 application tests, 26 selector JVM tests
and all thirteen native-core checks/generated programs. APK ARM64/16 KiB,
portable dependency, notices, permission and signature checks pass. The new
long-press paths still need touch confirmation on the user's device.

Version 0.3.0 bundles mGBA, Beetle NeoPop and Beetle WonderSwan, exposing five
new handheld profiles. Six new portable tests cover extension/header routing
(including Color `.ngp` files and persisted system correction), bundled-core
selection, firmware policy, physical controls and rotation-safe viewports.
The full build passes 48 portable application tests and 26 selector JVM tests.
All 16 cores pass native ABI/initialization checks. Original generated programs
for GBA, NGP/NGPC and WS/WSC each run 120 video/audio frames and a state round
trip without external BIOS. GBA's program performs an actual SRAM write.
NGP flash and GBA/WS save memory survive snapshot/reload/restore, and the source
cartridge bytes remain unchanged. The NGP adapter exposes no freed save buffer
after unload. WS probes read the actual emulated input port for every X/Y and
A/B/Start button and exercise both directions of the rotation toggle.

These checks establish native integration, not retail-game or device acceptance.
The user subsequently confirmed GBA and Neo Geo Pocket playback, now `[x]`; Pocket Color and WonderSwan/Color remain `[?]`.
USB gamepads, real saves after Android background/restart, display rotation and
custom control geometry still need interactive device coverage. The 0.3.0 APK
passes signature, ARM64/16 KiB/native-dependency, notices and permission checks;
its upstream submodules are unmodified and its direct source pins match.


Version 0.3.1 adds a 50% dark/light modal loading scrim above the embedded
Folder surface, a 64dp animated spinner and Opening/Preparing/Starting labels.
It stays active through import and emulator handoff; Session dismisses its
indicator after the first frame or on error. Seven new portable launch-state
tests cover repeat selections, chained workers, firmware prompts, cancellation
or failure, emulator return, directory links and task-count underflow.
The full build passes 55 application tests, 26 selector tests and all 16 native
core checks. Signature, ARM64/16 KiB/native dependencies, notices and permission
checks pass. Actual scrim visibility, touch blocking over Folder, dark/light
colors, large-image startup, firmware prompts and lifecycle transitions still
need device acceptance; no device is attached to the development tools.


Version 0.4.0 bundles the existing N64, PlayStation, PSP, DS and 3DS profiles.
Five new portable tests cover compiled defaults, ambiguous disc routing,
PS-X executable/header detection, CSO/3DSX routing, retained PlayStation firmware
gating, exact two-screen options/touch mapping and compatible renderer choices.
All 60 application and 26 selector JVM tests pass. Generated original programs
already verify PlayStation and DS video/audio, save-state round trips and source
preservation. A generated N64 program exercises the ARM64 recompiler, writes
RDRAM, advances through emulated frames, produces a GLES framebuffer and restores
a save state. A static image can legitimately reuse a framebuffer, so this probe
checks 120 emulation steps and the CPU-written memory rather than requiring a
new image on every step. GPU probes use an actual offscreen EGL/GLES 3.2 context;
they do not establish Activity/touch/controller/lifecycle compatibility.

PSP replacement fonts and core data are shipped in the APK and prepared privately
under the loading overlay. The source build uses pinned upstream CMake projects
for PSP/3DS, plus generated compatibility adapters; upstream source checkouts
remain unmodified by this work. Desktop NDK construction remains unexecuted here.
The five profiles remain `[?]` until user game/device confirmation. Still needed:
real selected PlayStation BIOS and CUE/BIN/CHD/M3U playback/disc changes, PSP
movies/audio/Memory Stick persistence, DS/3DS touch coordinates and screen spacing,
3DS decrypted-game playback and GLES compatibility, save persistence after app
background/restart, gamepads and display-orientation changes.


The completed 0.4.0 source build passes all 21 core integration checks. PSP's
original ELF waits for asynchronous boot, verifies a CPU-written RAM marker,
runs 120 GLES frames and restores a state. Citra's original 3DSX runs 120 GLES
frames and restores a state. Both preserve the original executable bytes.
Citra's upstream revision generator assumes `.git` is a directory: without a
pinned source-archive revision, its own saved-state header uses `UNKNOWN` and
cannot round-trip. The build now embeds the exact commit for Citra and PPSSPP;
the generated-program state checks pass with those final binaries. PSP's CMake
configuration also disables desktop X11 discovery, avoiding Termux-only dynamic
dependencies in the Android library. The final standalone build, APK signature,
ARM64 ABI, 16 KiB alignment, portable dependency, packaged PSP data/notices and
permission checks pass. All five new roadmap entries remain implemented but
untested for real games and Android UI/lifecycle acceptance.


InfiniSelect 0.2.5 reconnects the Folder surface when Play refreshes after
returning from emulation, and retries one failed remote refresh before surfacing
an error. Its 26 JVM tests pass and the Android cross-process instrumentation
APK compiles. The lifecycle test has not run on hardware because no device is
attached.

See [stereoscopic output](stereo.md) for the flat-default mode slider, pinned InfiniFX pipeline and generated eye-signal adapters.

## Stereo integration verification (2026-12-02)

The standalone Termux build assembles the APK, runs JVM/native core tests and
verifies all21 packaged cores and ARM64/16KiB packaging. The added synthetic
6502 test drives $4016 OUT1 low/high through the generated FCEUmm adapter and
checks the exported phase; ordinary Master System content is excluded from
stereo detection. InfiniFX's own shader/API pixel tests are recorded in its
documentation. Actual game visuals, slider touch placement, hardware tilt and
headset use still require on-device acceptance. No commercial ROMs were used.

## Touch light-gun verification (0.4.6)

The standalone Termux build passes portable device/coordinate tests, the actual
host JNI/input probe and all six selected core-device callback probes using
generated original programs. The complete 21-core integration suite and APK
packaging/signature checks also pass. See [touch light guns](lightguns.md) for
the tested boundaries. Real-game calibration, visible crosshairs, touch/gamepad
combinations and lifecycle behavior still require device acceptance.

The user confirmed the 0.4.6 touch light-gun feature working on device on
2026-12-02. The report did not specify individual games or peripheral profiles;
it does not establish exhaustive calibration, multitouch or lifecycle coverage.

## Automatic light-gun detection (0.4.7)

Portable policy tests cover Auto resolution, legacy saved selection indices,
explicit Off/manual overrides and invalid recommendations. Generated original
programs exercise actual NES 2.0 and NES/Master System CRC database detection,
Genesis Menacer/Justifier cartridge headers, SNES title/CRC detection and unknown
content. The core probes verify that recommendations survive manual Off and do
not leak from a previous game. Auto-selected devices are polled for gun input.
These checks complement the full build/21-core suite. The user subsequently
reported Auto working on device in 0.4.7; individual game/region coverage was
not specified and remains unverified. See [detection
coverage and adapters](lightguns.md).

## Additional engines (0.5.0)

The ARM64 Termux source build packages 25 cores. Portable tests cover new content
routing, ambiguous disc extensions, unique complete CHIP keypads, Jaguar keyboard
keypad contracts and Saturn firmware requirements. The native addition probe runs
generated original CHIP-8/Super-CHIP/XO-CHIP programs with frames/audio/state round
trips, an original looping Jaguar cartridge with frames/state and source
preservation, and Opera's open-source boot with a generated blank disc through
frames/audio/state. Saturn is checked for initialization and rejection without
BIOS; this does not test a Saturn game or prove which rejection condition fired.
The regular integration suite also checks all four core ABIs/extensions.

No proprietary BIOS or commercial game is a test fixture. All six new profiles
remain awaiting real-game and Android device acceptance. Saturn performance,
region BIOS boot, multi-disc swapping, physical/touch controls, background save
persistence and CHIP dialect quirks need device testing. The existing regression
suite and APK ARM64/16 KiB/dependency/signature/permissions checks remain required.
Desktop NDK construction has not been exercised here.

## Master System FM (0.5.1)

The generated original FM-only Z80 cartridge exercises the actual YM2413 through
the pinned Genesis Plus GX core. Enabled produces a tone; disabled produces
silence; Auto boots with the export-header default. Frames, audio, state and
source preservation are checked. See [FM controls and verification limits](master-system-fm.md).

## Archive/CD import validation (0.5.2)

The complete `./build.sh --max-workers=1 --console=plain --no-daemon` passed with
85 Play core tests, 54 Vault archive tests, nine portable NRG parser tests and
115 Sound core tests, plus InfiniSelect tests, all bundled-core synthetic probes
and the APK's exact native inventory, ARM64/16 KiB/dependency/storage checks.
Generated NRG → BIN/CUE → Opera boot/frame/audio/state checks passed.

`python3 scripts/test-media-import-runtime.py` passed against the debug APK under
Android ART. Actual application imports returned byte-identical generated ROMs
from stored/deflated ZIP, RAR, 7z, AR, CPIO, plain TAR, gzip/bzip2/xz TAR and
standalone Zstandard. A seekable NRG avoided a complete NRG staging copy. CUE
tracks encoded as AAC, AIFF, FLAC, M4A, MP3, Ogg, Opus, WAVE, WMA and WavPack
converted to sector-padded WAVE containing nonzero PCM. All original fixture
hashes stayed unchanged. CPIO direct-window regression fixtures cover all four
header formats and the second member's physical offset.

These generated-content probes run without installing or navigating the app.
They do not establish retail-game/BIOS compatibility, every codec, remote URI
provider behavior, or Android activity/lifecycle acceptance.

## CD diagnostics and encoded playback (0.5.3)

The standalone build wrapper passed Play's 92 tests and Sound's 121 tests,
Vault archive/NRG and InfiniSelect tests, the bundled 25-core synthetic probes,
and APK ARM64/16 KiB/dependency/storage checks. The changed host was rebuilt from
source. Unchanged core binaries were reused from the signature-verified 0.5.2 APK
with matching source locks after the local engine build cache was cleared;
this run does not establish a fresh complete engine source rebuild. Default
standalone source-build commands and pinned engine sources remain unchanged.

The APK's actual import/session code passed under Android ART with generated
ROM archives, positional NRG and thirteen audio fixtures. Compatible WAVE/Vorbis
created no PCM cache. Other fixtures retained their encoded files and read PCM
through Android proxy descriptors and the app's public Libretro VFS adapter.
Checks cover exact sizes/CD sector padding, independent open cursors, early/late
reads, nonzero decoded samples, EOF, read-only operations and VFS version
negotiation. The actual Genesis CD reader opened these virtual audio files.
A two-minute FLAC exercises late seeking without eager whole-track conversion.
Raw PCM variants are also compared against sectors returned by the actual
Saturn and PC Engine CD readers, including Saturn hybrid VFS fallback. Native
WAVE payload windows exclude container metadata and need no PCM cache.
A separate real Genesis reader fixture reproduces long-name failure and verifies
that short private aliases expose the original Sega CD boot header.

All original fixture hashes remained unchanged. Debug report creation includes
firmware metadata, native logs, credential redaction and bounded output. These
probes do not install/navigate activities or test the Android share sheet, audible
CD playback, every decoder, retail discs/BIOS, or multi-disc/lifecycle acceptance.
The debug-report workflow supports investigating those remaining device failures.

## Provider handle lifetime (0.5.4)

The build wrapper, portable tests, all 25 bundled-core probes and APK packaging
checks passed using the existing unchanged native engine cache. The Android ART
import/session suite also passed with its archive, NRG and audio fixtures.

A new Android ContentProvider fixture enforces Folder's 32 simultaneous-handle
budget. The actual InfiniSelect → MediaSources → MediaImport path imports a
99-track CUE with byte-identical payloads, a measured peak of one provider handle,
and zero retained handles after completion. An injected provider failure at
track 80 removes the partial import and releases all handles. A copy byte-limit
failure releases its source before the containing MediaSources scope closes.
Original fixture contents remain unchanged. The provider runs locally under ART;
real Folder/SFTP throughput and retail-disc playback still need device retesting.


## Shared asynchronous CD sessions and relocation repair (0.5.5)

The build wrapper passed 95 Play tests, 122 Sound tests, Vault/InfiniSelect suites,
all 25 bundled-core synthetic probes and the APK native/storage/packaging checks.
The host's new reader bridge was rebuilt from source; unchanged cores use the
existing previously verified native cache. No third-party source changes are
part of this integration.

The actual APK passed the generated-content Android ART suite. Added coverage
checks virtual data bytes and drive activity; a gated 99-track provider publishes
data before audio, returns pending silence without blocking, identifies Track 2,
and replaces it with byte-identical samples at the current requested offset.
All tracks complete with one peak provider handle and zero retained handles.
Data-first plans cover Sega CD, PCE CD, Saturn, PlayStation and 3DO. Cancellation
and restart preserve completed files and serialize writers. Provider and copy
limit failures release their handles. Cached encoded tracks use the same
nonblocking reader; already-ready native WAVE/Vorbis remain byte exact without
PCM caches.

A relocated-cache fixture reproduces broken old absolute aliases, then verifies
automatic repair by the session preparer while its source URI is unavailable.
Game/source identity and sentinel saves remain unchanged. Portable regressions
also cover relative aliases surviving moves, idempotent repair and rejected
escaping targets. The report fixture still checks credential redaction and
bounded exports. Original archive/audio/NRG fixture hashes stay unchanged.

These probes do not navigate the installed UI or distribute/use proprietary
BIOS/game fixtures. Visible lamp placement, firmware startup, retail CD playback,
provider throughput and physical touch/gamepad/lifecycle acceptance remain
on-device checks. Empty-drive BIOS boot before data/layout readiness is not
uniformly supported by the bundled core interfaces; see [startup requirements](cd-loading.md).

## InfiniSelect container traversal (0.5.6)

The build wrapper passed 95 portable Play tests, 30 selector JVM tests, Sound/Vault
suites, all 25 bundled-core synthetic probes and APK storage/native checks. The
unchanged native core cache was reused; no vendor sources were modified.

The final APK passed the Android ART media suite through a test-only provider
implementing Folder's public listing/resolution/read contract. Eleven generated
archive fixtures (ZIP stored/deflated, RAR, 7z, TAR and compressed variants, CPIO,
AR and Zstandard) retain exact ROM bytes. The provider advertises CUE/disc
containers as directories plus separate opaque `fileUri` records, matching the
real broker; selected files open through InfiniSelect. Any attempt by Play to
open an outer archive fails the test. Incomplete listings retry and unsafe
entry names fail. Production Play contains no archive reader/decompressor;
Vault Android is used only by that debug fixture storage owner.

The suite also passed all 13 generated audio-format variants in both PCM modes,
actual native CD reader checks, direct positional NRG without whole-image
staging, the 99-track/32-slot provider, data-first startup, pending silence,
resume/cancellation, failures, cache relocation and report privacy. Source hashes
remain unchanged. Cross-app browsing and provider permissions still require device acceptance
with an installed Folder.

This emulated provider test does not establish on-device Folder throughput,
retail-game compatibility or recovery on the user's SFTP server. Install Folder 0.1.15
and Play 0.5.6 together for the new selected-container/file-identity contract
and the updated shared storage backend. No proprietary media/BIOS fixtures were used.

## Shared debug actions (0.5.7)

The debug export path now uses libinfinibug’s window capture, notes, attachment
choices, directory offload and sharing. Persistent log sections preserve their
complete bounded newest tails instead of discarding the newest 64 KiB.

On 2026-12-03 the Android build, JVM suites, generated native-core probes and APK
verification passed with:

```sh
./build.sh --max-workers=1 --console=plain --no-daemon -Pkotlin.compiler.execution.strategy=in-process -x :buildStandaloneCores -x :buildTermuxNative
```

Native sources and their declared build inputs were unchanged. All 27 staged
native binaries were SHA-256 identical to the previous APK, so this Java/Kotlin
update reused that verified cache. The wrapper still ran the native smoke checks,
including generated PSP/3DS GLES programs, serialization and source preservation.
This is not a claim of a fresh native rebuild. Normal standalone/fresh-checkout
build commands remain unchanged.

Interactive directory grants, first-selection return from the emulator process,
screenshot contents, notes, attachment exclusion and actual exported files still
need device acceptance. No real GitHub issue or report was submitted.

## Standalone-core source completeness

The 2026-12-03 configure failure was reproduced with missing Citra
`dist/compatibility_list/compatibility_list.qrc`, `dist/installer` and nested
Zstandard `build/cmake` inputs. The app-owned source view supplied 488 missing
pinned files across initialized repositories, while leaving their deletions and
local source edits untouched. Both PSP and Citra CMake configurations then passed.
Three synthetic Git-repository regression checks passed, including nested source
recovery, live edits, stable timestamps, file modes, staged-work preservation and
symlink source-boundary protection. The repaired standalone native build completed.

The regular wrapper then passed without any task exclusions:

```sh
./build.sh --max-workers=1 --console=plain --no-daemon -Pkotlin.compiler.execution.strategy=in-process
```

This ran the standalone-core task, JVM checks (including 95 Play-core and 30
selector tests), all generated native probes, and APK verification. PSP and Citra
each ran an original generated program for 120 GLES frames with state round-trip
and source-preservation checks. Existing valid native outputs were reused where
Gradle/CMake found them up to date. The final APK has 25 compiled-in cores and
verified ARM64/16 KiB native packaging. Third-party working trees were not edited.

## Writable debug destinations (0.5.8)

The pinned selector now preserves writable requests across its gateway decoder;
the reporter delegates result/grant validation to InfiniSelect on a worker.
Folder remains preferred, with the library-owned fallback only when it is absent.
Version 0.5.8/code 29 was built by the complete wrapper above. Shared reporter
sample debug/release builds and package checks passed. Device directory selection,
persistent export and screenshot acceptance remain outstanding.

## TOC, companion filenames and hidden browser sessions (0.5.9)

The 0.5.8 JSON/log/PNG reports were supplied in the project checkout. Their
43-track `CD_ROM` descriptor uses cdrdao syntax under a `.cue` suffix, including
`ZERO MODE1_RAW`, raw byte offsets and MSF lengths. Vault's new portable parser
normalizes that supported layout from private working copies, preserving source
bytes, data sectors, track offsets and both gap forms; raw audio is byte-swapped
for CUE BINARY CDDA. The supplied geometry ends at byte 767377632.

On 2026-12-03 the complete normal wrapper passed with no task exclusions:

```sh
./build.sh --max-workers=1 --console=plain --no-daemon -Pkotlin.compiler.execution.strategy=in-process
```

Focused results: 97 Play-core, 35 selector and 16 disc-core tests passed. The
standalone selector JVM and Vault disc-core suites also passed. Generated native
checks passed, including the actual Sega CD reader accepting normalized TOC
tracks through the existing short boot-alias workflow, plus PSP/Citra GLES and
state/source-preservation probes. APK verification confirmed 25 cores, ARM64/16
KiB packaging, no broad storage permissions and the exact updated selector/Vault
pins in notices. The built APK is 0.5.9/code 30.

All nine app selector pins and storage boundaries were checked. Their other APKs
were not rebuilt for this selector-only pin update. The browser visibility/reconnect
instrumentation test compiled but was not run: no device was connected. Actual
Ys playback, private reimport of an old bare-BIN entry, browser recovery and
background Binder traffic still require device acceptance. Historical SFTP
hostname-resolution failures are a separate reported condition; these tests do
not establish that the user's server was reachable. User reports remain untracked.


## CloneCD descriptor and subchannel layout (0.5.10)

On 2026-12-03 the complete normal build wrapper above passed with no task
exclusions. The APK is 0.5.10/code 31. Focused results: 99 Play-core, 35 selector and
23 Vault disc-core tests passed. Generated native core checks and APK packaging
verification passed, including all 25 cores, ARM64/16 KiB pages and the exact
selector `d75ec79` / Vault `201a518` revisions in notices.

```sh
python3 scripts/test-media-import-runtime.py
```

The Android ART probe passed using the built APK's DEX/native libraries and
original generated media only. A solid 7z fixture contains IMG/CCD/SUB, uses brackets and long filenames,
and omits optional TRACK sections. A separate selection test places IMG before CCD. The actual
InfiniSelect/import path selected its CCD, retained unchanged IMG/SUB sources,
recovered the stored audio pregap, and passed the raw Sega CD boot header through
the native CD reader and frontend VFS. Existing archive, audio, 99-track,
data-first launch, cancellation/resume, provider-failure and source-preservation
checks also passed. Evidence is in ignored `build/media-import-runtime/evidence.txt`.

Read-only inspection of the supplied Ecco archive established a 17-track European
CloneCD layout; metadata inspection used a generated sparse header-only IMG,
not the supplied game payload as an automated fixture. Its nonstandard SUB
records are retained and counted by the explicit Sega CD preparation policy.
Retail Ecco playback and device interaction remain unverified. Retest using the
CD Europe profile and matching European BIOS: the supplied report selected USA.
No archive, game, BIOS or user diagnostic report is included in the commit.

## Media regions and matching firmware (0.5.11)

The complete normal build wrapper passed on 2026-12-03 with no exclusions:

```sh
./build.sh --max-workers=1 --console=plain --no-daemon -Pkotlin.compiler.execution.strategy=in-process
python3 scripts/test-media-import-runtime.py
```

Focused results: 109 Play-core, 35 selector and 23 Vault disc-core tests passed.
Ten new region tests cover cooked/raw Sega CD security headers, all Saturn area
codes and multi-region priority, PlayStation license sectors, audio-first CUEs,
stored pregaps, Mode 2 subheaders, M3U agreement/conflicts, unreadable formats,
path boundaries and region-specific firmware gates. A USA PlayStation BIOS file
alone does not satisfy the Japan/Europe filename requirement. BIOS fixtures are
generated size-only files, not proprietary firmware or boot-compatibility tests.

The generated solid CloneCD archive passed the Android ART import/VFS probe using
the APK's actual DEX and native libraries. Its European security header selected
`segacd_eu` from a USA preference; the per-game fallback choice survived a fresh
PlayStore read. Existing archive/CD-audio, 99-track, cancellation/resume and source
hash checks passed. The build's generated native core checks and 25-core APK
verification also passed. The final APK is 0.5.11/code 32.

Region prompt presentation, firmware picking/resuming/canceling across activity
recreation, and retail games still need device acceptance. CHD/PBP and unreadable
or conflicting headers use the documented per-game manual region fallback;
these tests do not establish automatic region detection for those formats.

## Numbered ISO/MP3 proposals (0.5.12)

On 2026-12-04 the full normal build wrapper passed with no exclusions, followed
by `python3 scripts/test-media-import-runtime.py`. Focused results: 113 Play-core,
35 selector and 23 Vault disc-core tests passed. Numbered-disc tests cover numeric
ordering, matching prefixes with different descriptive suffixes, same-directory
scope, gap/duplicate/second-data rejection and explicit estimated-CUE metadata.

The built APK's Android ART probe imported a generated descriptor-free ISO/MP3
ZIP through InfiniSelect. Without consent the importer returned its typed
proposal; with consent it produced a three-track estimated CUE. After removing
only the generated private audio copies, the actual background loader reopened
the synthetic source entry and materialized both tracks with byte-exact MP3
preservation. CD audio session preparation passed. Existing region, archive,
99-track, pending-audio, cancellation/resume and source-hash checks also passed.
Native core probes and 25-core ARM64/16 KiB APK verification passed. The APK is
0.5.12/code 33.

No retail media was used in fixtures. Actual games, direct remote-directory
listing, prompt presentation/cancel/recreation and the guessed two-second gaps
still need device acceptance. The implementation cannot reconstruct missing
original index/gap information; the app explicitly labels and confirms estimates.

## Shared regional policy and BIOS reload (0.5.13)

On 2026-12-04 the complete normal build wrapper passed without exclusions:

```sh
./build.sh --max-workers=1 --console=plain --no-daemon -Pkotlin.compiler.execution.strategy=in-process
python3 scripts/test-media-import-runtime.py
```

Results: 123 Play-core, 35 selector, 23 Vault disc-core, 54 Vault Android and
122 Sound audio-core tests passed. New generated cartridge checks cover Sega
country masks, swapped/SMD headers, iNES/NES 2.0 PAL/Dendy/multi-region timing,
SMS export ambiguity, SNES header sanity/copier prefixes, native option mappings
and Neo Geo regional BIOS archive gates. No commercial game/BIOS fixture is used.

The old APK reproduced retained host options after teardown and a retained BIOS
when a same-region firmware file was replaced. The compiled host lifecycle probe
now clears old options/update flags while retaining new explicit overrides over
core defaults. The Genesis native probe switches USA → Europe → Japan → Europe,
then replaces the generated Europe BIOS with different generated bytes in the
same process. Actual region/version registers, video mode and captured BIOS CRC
match on every launch. CRC capture occurs at the read boundary, before the core's
byte swapping and interrupt-vector initialization.

All normal native core programs, stereo/light-gun/FM, NRG/TOC/CD-reader and
save/state/source-preservation checks passed. APK verification found all 25
ARM64 cores, 16 KiB alignment, required archive/audio libraries and no broad
storage permissions. The APK is 0.5.13/code 34.

The completed APK's Android ART import probe also passed. It verifies native
archive/CD audio access through InfiniSelect, confirmed numbered ISO/MP3 sets,
CloneCD regional detection, persistent region overrides and clearing Auto,
99-track provider limits, data-first/background-audio behavior, cancellation,
provider failure/cleanup, relocated private aliases and bounded/redacted reports.
Evidence is in ignored `build/media-import-runtime/evidence.txt`.

Retail firmware/game compatibility, the original boot-time error screenshot,
menu interaction/recreation and other device acceptance remain unverified.
Unknown BIOS region-free capabilities are not inferred from their filename or
hash; no capability catalog is implemented. The separate reported `.local` host
lookup failure still depends on network name resolution, not region handling.

Vectrex uses pinned VecX with software vector rendering, a 33:41 display, analog joystick and four numbered buttons. `.vec` selects Vectrex; ambiguous `.bin` requires a system choice. Vectrex playback was confirmed by the user on 2026-12-04.

Vectrex native validation: original generated 6809 loop/reset-vector firmware and a blank cartridge verify missing-firmware rejection, 120 video/audio frames, save-state serialization/restoration and unchanged source bytes. This does not establish retail-game or device compatibility. Portable tests check `.vec` routing, ambiguous `.bin`, firmware size and numbered controller mappings in both orientations.

The user confirmed Vectrex device playback on 2026-12-04. This records reported playback, not exhaustive game, save, controller or lifecycle coverage.

3DO input: the session explicitly connects Opera port 0 as a standard joypad and disables unused ports, with one active input device for compatibility. Touch controls include A/B/C, L/R, P and X plus the D-pad. Native checks inspect Opera’s peripheral bus for every direction/button press and release; game/device controller acceptance remains pending.

On 2026-12-04 the user confirmed 3DO rendering, including FMV, while reporting nonworking controller input. This is partial validation; input acceptance remains pending after explicit controller connection.

2026-12-05 offline media validation: full standalone build passed Sound encoder tests (3), Vault disc export tests (2), Select tests, generated native-core probes and APK packaging checks. Android ART media import probe passed gateway-only CUE/TOC companions, whole-archive favorites, scoped publication, offline reimport, MP3/FLAC ZIP round trips, original-media hashes and positional read/write semantics. Final collection launch, last-success metadata and profile migration verification is recorded below when completed. Handset browser/touch acceptance remains separate.

Final collection runtime probe passed on the built APK under Android ART: last successful core/system persists after a failed attempt, original/offline identities share preferences, `threedo` → `3DO` migration preserves colliding files, link system refresh preserves embedded custom artwork, and update-only publication does not recreate removed favorites. The complete media runtime probe and source-hash checks passed.

Final matching builds: InfiniPlay `build/favorites-release-check.log` completed standalone tests, native probes and APK verification; InfiniFolder `build/favorites-final-validation.log` completed 479 tasks successfully. `build/favorites-runtime-final.log` passed the final Play APK Android ART probe. These checks do not establish handset UI acceptance.

2026-12-05 on-demand sources: full standalone build/native probes/APK checks passed (`build/on-demand-handles-final.log`). Android ART media probe passed (`build/on-demand-windows-runtime.log`): an 8 MiB disc keeps a sparse private scaffold, tail reads use InfiniSelect, partial windows translate offsets/EOF, 99-track VFS registration opens no backing sources, the library pool retains at most four, session close releases handles, and original-media hashes remain unchanged. CUE/TOC/CloneCD/NRG, numbered ISO/MP3, native WAVE/Vorbis and streaming decoded audio cases passed. Retail-game/network/UI acceptance remains separate.

Recent relaunch follow-up: standalone Play build/native probes/APK checks passed (`build/recent-relaunch-debug.log`); the packaged APK ART media probe passed (`build/recent-relaunch-runtime.log`), including closing the previously registered session after registering a new session for the same prepared game and then reading the new mapping. Folder’s standalone build and six shortcut-routing tests passed (`build/recent-link-routing.log`). Inline preparation status/Return/debug controls and persistent gameplay debug placement compile successfully; handset UI/recent-tap acceptance still requires retesting.

Generated Favorite export checks cover audio-first discs whose data publishes before audio, exact pending-audio frame counts, atomic track publication, and byte-preserving ISO extraction. ART/VFS checks run both MP3 and FLAC with data ready and audio absent, confirm nonblocking silence followed by real PCM once encoding completes, and verify successful background publication retains playback media. Cancellation covers reading, encoding, ZIP packaging, original-archive copying, destination publication, and restoring an existing game record after canceling at data readiness. These checks do not establish handset foreground-service, notification or navigation acceptance.

Background Favorite conversion also runs under an Android-style symbolic alias for the trusted application files directory. The host canonicalizes that base before allocating its new output; a separate portable check confirms that an actual symlink at the output directory remains rejected.

## Fluid Controls

Portable tests cover floating origin and release, diagonal scaling, sensitivity and dead zones, independent pointers, immediate button-down reporting, ambiguous swipes, per-button autofire changes and state cleanup. The Termux build also runs a compiled host probe that checks short taps, pulse spacing and direction changes, independent autofire rates against 50 and 60 emulated frames per second, native analog, the Virtual Boy secondary D-pad, Atari 5200 keypad, N64 C buttons, reset and per-frame stepping through a synthetic core at 4× speed. Finger feel, overlay visibility and hardware disconnect behavior still need on-device checks.

An Android view probe verified selection and persistence in both directions, touch origins beyond the artwork for the D-pad and analog stick, motion relative to the starting touch, and neutral input on release. It also verified button priority and DS stylus targeting. The debug APK build and native input probes passed using existing core binaries.

CHD subchannel validation uses original generated Mode-1/audio sectors, valid Q
records, an intentional Q CRC error, extra R-W bytes, and stored pregaps. The
packaged native encoder produces CD-FLAC CHD and verifies its SHA-1. Genesis,
PCE and PCSX CHD readers recover the exact encoded bytes on random hunk reads.
Saturn checks raw sectors, raw P-W conversion, track transitions and stored
pregaps. Opera checks data-sector addressing. These tests establish generated
format compatibility. Retail-disc playback remains a separate device check.

Audio resume regression coverage exercises the generated host start method with a fake stream: successful starts, background-revoked streams, missing streams, failed reopening followed by recovery, and bounded retries. This checks recovery decisions; real Android background/foreground and route interruptions still require device acceptance.

The responsive-controller build validates 37 profiles at ten portrait/landscape phone/tablet viewports using packaged artwork, checking complete bindings, finite bounds and uniform measured cluster transforms. Directional gate sweeps cover cardinal exclusion, eight-way sectors, independent/symmetric divider edits, zero diagonals and hysteresis beside narrow sectors. Compiled host checks cover four-way PWM transitions and the Virtual Boy, WonderSwan and N64 directional channels. Comfort, accessibility service interaction, screen cutouts and simultaneous multitouch still need on-device acceptance; the generated gallery is not a device screenshot.

Controller decoration checks validate 189 path-only SVG layers from 28 credited references, source/control anchors, per-asset size limits, NES red/Game Boy blue legend colors, GBA label placement, and decorative extents in all 370 controller viewport cases. The renderer is compiled and the reference-vector contact sheet is inspected; final on-device appearance remains unverified.

## Later-console checks

`test-ps2-io.py` exercises bounded streaming, independent file positions, late seeks beyond 4 GiB and EOF. `test-vulkan-host.py` uses generated Vulkan images to check device negotiation, synchronization, BGRA color order, staging reuse and cleanup. `ModernSystemsTest` checks GDI geometry/reference preservation and bindings for the new controllers. `test-modern-cores.py` uses original generated SH-4/PowerPC executables for native diagnostics; `test-modern-art.py` runs the original MIPS fixture inside ART with the real Framework JVM attachment and checks a RAM marker. These are integration probes, not retail-game acceptance.

The 0.6.0 APK passed `./build.sh` and the Android ART media-import runtime probe. Generated mixed-mode GDI tracks retained their sector modes, offsets and native random reads. A sparse 6 GiB Xbox fixture remained reference-backed, with a verified 192 KiB native read past 5 GiB through the private VFS alias. These checks do not establish retail-disc compatibility.

Firmware path regression (0.6.1): the reported Dreamcast launch failed before the picker because its `dc/` firmware paths were rejected as filenames. `FirmwarePathsTest` now checks missing-firmware enumeration for every bundled core and region, installation into Dreamcast/Xbox subdirectories using generated size fixtures, and rejection of absolute/traversing/ambiguous paths. All three tests and `./build.sh` passed. The on-device Browse interaction still needs confirmation.

Dreamcast black-screen regression (0.6.2): the reported Jet Grind Radio CDI identified correctly and initialized GLES, but the screenshot remained black. A generated SH4 program fills RGB565 video memory and writes a RAM execution marker. Running it through Flycast and the compiled host Video presenter reproduced 60 black frames before the fix. Unbinding the inherited GL_ARRAY_BUFFER before host client-array setup produced 60 red frames verified with GLES readback. This test is part of the Termux build; retail-game playback still needs user confirmation.

Dreamcast controller regression (0.6.3): the user screenshot confirms rendered game output but reports a removed controller on Port A. Original SH4 Maple DMA commands reproduced a no-device response without initial port configuration. Initializing all four ports before content loading produced a controller GetCondition response with pressed A/left trigger, a VMU DeviceStatus response and a no-device response on unused Port B; the same probe retained 60 correctly displayed red frames. Real-game input acceptance still needs user confirmation.

Dreamcast pacing regression (0.6.4): an original SH4 program reads its emulated hardware timer while producing no new video images. Without Flycast vblank pacing, 60 frontend calls advanced about 38 guest seconds in the observed diagnostic run; with pacing enabled, they advanced 0.988 seconds. `test-dreamcast-pacing.py` checks that 60 calls cannot advance more than about one guest second, independently of video callbacks, and compares generated-audio duration with the emulated timer. Busy-device core timeouts can advance less time; they must never create a catch-up speedup. The visual/Maple probe retains its video and controller checks with pacing enabled. Native counter checks cover fresh/duplicate frames, rate changes, generated-audio time, stalled audio progress, fast-forward intervals and reset; compiled host checks cover batched calls and audio counting without an output device. These fixtures do not establish sustained retail-game speed.

The 0.6.4 full build passed, including the pacing, visual, controller, shared-host and counter checks. The APK counter JNI contract was also verified under Android ART with its seven-field snapshot. Actual Jet Grind Radio speed and feel remain for user confirmation.

VMU checks: `scripts/test-vmu-core.py` executes an original LC86 program,
verifies live A/Up input in the 48×32 LCD, batched audio, deterministic
Libretro save/advance/restore including malformed-state rejection, three complete
load/run/unload cycles and source preservation. `VmuMediaTest` covers fragmented FAT
chains, DCI normalization and invalid media. `test-dreamcast-video.py` also
checks actual Maple LCD writes, complete card snapshots, bounds rejection and
checkpoint restoration. All 42 controller profiles fit ten portrait/landscape
viewports. Full interactive handoff and retail mini-game coverage remain pending.


## Graphics revision and InfiniFarm timing (2026-12-24)

The graphics checkout and lock both select `05f7cf7`. Additional local viewport
and regression changes were retained, with the original edits backed up before
alignment. Existing shader preference keys remain unchanged; saved LCD light
colors are also supplied through `grayscaleLightColor`.

- PASS: 26 libinfinifx portable tests and syntax validation of 20 shader stages.
- PASS: generated-pixel tests on the system GLES3 driver for five LCD palette
  endpoints and CRT RGB/BGR channel ordering (`scripts/test-display-gles.py`).
- PASS: app DisplayCompatibilityTest (three tests) validates every console/screen
  LCD/CRT graph and checks saved custom colors and BGR order. Chip8TimingTest
  (three tests) checks the InfiniFarm marker, unchanged defaults and invalid data.
- PASS: Android ART probe using the built APK and actual CHIP-8/SUPER-CHIP ROM
  headers checks the 50,000-instruction/second policy, ordinary-program defaults,
  all console/screen LCD/CRT graphs, and the saved LCD light-color mapping.

The local Termux OpenMPT input was explicitly updated from 0.8.10 to the installed
0.8.11 patch; other native input versions are unchanged. The SONAME and all 267
previous public symbols remain available. Its JNI bridge passed invalid-input,
metadata, duration and bounded silent-PCM checks. The pre-existing full-view
layout regression now checks complete bounds and full-width/full-height fitting.

The full `./build.sh --max-workers=1 --console=plain` run and APK verification
passed. These generated fixtures and packaged-code checks do not establish real
game compatibility, Activity presentation, or installation of the APK.

## CHIP-8 speed and Mega native checks

`Chip8SpeedTest` and `Chip8TimingTest` pass in the portable Java suite (164 tests
with the current source). `scripts/test-chip8-speed.py` exercises actual native
cores at 60 and 500,000 instructions/second, live updates, independent timers,
JAXE snapshot-clock reapplication, Mega palette/PCM, CLS frame yields, key waits,
24-bit addressing and the historical random-table correlation regression.
The optional actual-ROM endurance run covers 15 emulated minutes with natural
growth/aging and PCM; see [CHIP-8 family emulation](chip8-family.md) for exact
counts, sampling scope and remaining device checks.

The completed build passes the full Android/native pipeline and APK inventory,
ABI/alignment/dependency checks. `scripts/test-chip8-apk.py` additionally extracts
the APK's own cores and DEX: native adapter2 clock/color/PCM/RNG tests and ART
Mega routing, 16-key control profile and all four speed policies pass. Xbox's
refreshed GLib/PCRE2 closure passes its packaged ART two-session initialization
check. This remains generated-content/ART validation, not a device-game claim.

## GameCube rejected-load regression (2026-12-29)

`python3 scripts/test-failed-core-load.py` executes the compiled host with an
original rejecting core through path, byte and virtual-file loading. It verifies
one deinitialization per rejected load, no normal unload or hardware reset/destroy,
cleared hardware/disk callbacks, repeated cleanup and subsequent successful
software sessions in the same process. It passed against the rebuilt ARM64 host.

`python3 scripts/test-dolphin-load-failure.py` exercises actual Dolphin partial
initialization and repeated malformed-content rejection in one process. Optional
`--vi-dol PATH` also runs an externally supplied original VI smoke diagnostic.
The corrected test-suite diagnostic is 1,088 bytes; Dolphin requires complete
32-byte section reads, so its old 1,076-byte form was rejected before boot.
The padded diagnostic produced eight grayscale bars through Dolphin GLES in a
native check. This does not establish Android final-compositor presentation or
retail-game compatibility. Diagnostic source/packaging fixes are staged separately
under build/gamecube-repair because the standalone suite repository is outside
this session's writable workspace.

`python3 scripts/test-dolphin-video.py PATH_TO_CORRECTED_DOL` additionally
passes the generated VI framebuffer through the compiled shared Video presenter.
On a 640x480 EGL pbuffer it produced 30 fresh frames in 60 core calls and the
expected eight grayscale bars on the screen framebuffer, with no GLES errors.
The Android Java effects layer and Activity window remain outside this check.

## GameCube Android effects regression (2026-12-29)

`python3 scripts/test-dolphin-art.py PATH_TO_CORRECTED_DOL` uses packaged APK DEX
and native libraries under ART with the actual LibretroDroid, GameVideo and
PixelVideo path on a portrait EGL pbuffer. Optional `--apk` and `--host` arguments
allow comparison against a preserved APK with one substituted native host.
The baseline reproduced valid Dolphin source pixels but black effects and screen
textures. Substituting the corrected native host produced all eight bars with no
FX failures or GLES errors. A bounded baseline experiment isolated Dolphin's
unit-zero sampler (`GL_NEAREST_MIPMAP_NEAREST`): unbinding it alone restored
output. The test uses original diagnostic content, not commercial media. Retail
games and the Activity window still need device acceptance.

Add `--diagnostics` to the ART regression to enable the actual debug sampling
path. The final packaged APK passed source, effects and portrait-screen color
checks with zero FX failures and nine bounded sample messages, with no GLES
errors introduced by diagnostics. The shared-core build/check sequence also
exercises the presentation changes with Dreamcast.

## Geometry-only timing changes (2026-12-29)

`python3 scripts/test-runtime-timing.py` drives the compiled host with an original
16x16 fixture and an actual GLES context. It checks NTSC 119.88 to 59.94 Hz and PAL
100 to 50 Hz changes with identical geometry, both independently paced and
VSync paths, preserved manual 2x speed, one AV query per notification and explicit
AV timing taking priority over a stale getter. The fixture rejects a timing query
made reentrantly inside `retro_run`. The test also checks elapsed pacing intervals
so a corrected counter alone cannot satisfy it.
