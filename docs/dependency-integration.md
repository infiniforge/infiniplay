# Third-party dependency integration

Keep third-party library and core checkouts unmodified at their exact upstream
pins. InfiniPlay owns the integration code; changing an upstream working tree or
creating a fork is not the default way to add frontend behavior.

## Where changes belong

- Add Kotlin/Java wrappers and public-API adapters in the owning app or an
  InfiniForge library when the functionality is reusable.
- Use upstream callbacks, configuration options, supported subclassing, and
  documented interfaces before considering source adaptations.
- Keep native Libretro adapters under `src/main/cpp`, and build/packaging rules
  under our CMake/Gradle files and `scripts/`. Build upstream targets out of tree.
- Exclude unwanted prebuilt binaries from our source sets or packaging rules.
  Do not delete tracked upstream binaries, source build scripts, tests, or assets.
- Preserve upstream license notices and record exact gitlinks and lock entries
  together when intentionally updating a dependency.

The existing FDS and PCE CD adapters, NeoPop save-memory adapter, and host screen
layout integration illustrate app-owned extensions; see [architecture](architecture.md).
These adapters have revision-sensitive assumptions and must be checked when the
upstream pin changes. They do not imply every upstream feature can be extended
through a stable API.

## Existing generated source adaptations

Some current compiler/platform compatibility work produces adapted source views
under app-owned `build/` directories, as described in the architecture guide.
Preserve that separation: record the pinned source, transformation, reason, and
validation for each generated adaptation. Never write the adapted source back
into `third_party/` or rely on an uncommitted vendor patch for a standalone build.
Document an unresolved interface limitation before proposing a new upstream patch
or fork.

## Cleanup and the 2026-12-01 restoration

The workspace publication audit found pre-existing deletions, rather than
functional source edits, in LibretroDroid, PicoDrive, Snes9x2010, Mupen64Plus,
Citra, and nested libchdr, miniaudio, OpenXR-SDK, armips, Boost, SPIRV-Headers and
zstd checkouts. Deleted files included bundled binaries, build definitions, test
fixtures and distribution assets.

Those tracked files were restored from each checkout's existing Git index. No
third-party revision or upstream remote was changed, and no forks were created.
The original deletion diffs were saved locally under
`build/vendor-deletion-backup/` before restoration. That directory is disposable,
ignored local evidence; it is not a dependency or a required build input.

A scan after restoration found the third-party working trees clean, including
their nested submodules. This was a source-state check, not runtime emulator
validation. Functional changes to our adapters still require the checks in
[validation](validation.md).

Cleanup must target app-owned generated output. Directory names such as `build/`
and `dist/` also occur in tracked upstream sources; never recursively delete them
throughout the vendor tree. Keep local diagnostic captures out of source commits.

See [stereoscopic output](stereo.md) for the flat-default mode slider, pinned InfiniFX pipeline and generated eye-signal adapters.

See [touch light guns](lightguns.md) for tap/drag aiming, per-game peripherals, core cursors and generated integration adapters.

Archive traversal uses the InfiniSelect gateway; CD processing uses pinned
Vault disc-core and Sound modules. Sound codecs ship in production; Vault Android
readers belong only to the debug fixture provider. The debug APK shares one
C++ runtime across these components. The APK verifier maintains an explicit native inventory and checks
16 KiB alignment, packaged dependency resolution and absence of local runtime
paths; Termux additionally checks the chosen C++ runtime's build ID. Vendor core
checkouts remain unchanged. See [media import](media-import.md).

CD diagnostics generate a host `environment.cpp` view to persist bounded core
log messages; the upstream checkout is unchanged. Its VFS include is explicitly
resolved against the host because libretro-common has a different header with
the same suffix. `play_diagnostics.cpp` owns JNI configuration, log rotation and
rate limits. Sound owns CD PCM normalization/streaming and the Android file
projection; Play owns per-session file descriptors and a two-decoder LRU. Private
short CD aliases adapt legacy core filename limits without modifying the core.

The host's generated environment view negotiates an app-owned public Libretro
VFS v3 adapter for session PCM paths. Each open gets an independent positional
cursor over a duplicated Sound proxy descriptor; ordinary files delegate to the
host. Newer unsupported VFS requests are rejected rather than exposing missing
callbacks. This bridges Android's restriction on reopening proxy FDs by pathname
without changing any pinned core or upstream LibretroDroid source.

Pending PCM also uses app-owned Java positional readers through the same VFS.
Returning temporary silence through Android proxy FDs would allow kernel page
caches to retain those zeros; direct reader callbacks observe readiness on every
read. JNI bounds each buffer, preserves independent cursors and attaches native
worker threads when necessary. All decoding stays in Sound, and all remote
source access uses InfiniSelect; Folder owns its Vault archive backend. Vendor sources remain unmodified.

In 0.5.6 all archive listing/entry reads move to InfiniSelect's existing public
relay APIs. Production depends on Vault disc-core for NRG normalization only;
Vault Android remains debug-only to serve generated archive fixtures through a
test provider. This fixture storage owner is not an application fallback. No
vendor changes are needed. Folder 0.1.15+ accepts ordinary selected archive file
URIs in the directory relay.

## Missing tracked Citra build inputs

Some working trees are missing tracked `dist/` files or nested dependencies’
`build/` directories. These names also contain upstream source inputs, including
Citra’s compatibility-list resource, installer CMake file and Zstandard CMake
project. They must not be treated as disposable app output.

`scripts/source-view.py` creates an app-owned complete source view at
`build/native-source/citra-complete`. Present files remain live links to their
checkout. Missing tracked files are read from the owning initialized repository’s
HEAD blobs, including nested submodules, without restoring or editing the vendor
working tree or changing its index/revision. The existing Citra hook/Bionic
adaptations then use that view. Changed pins/missing-file sets refresh the view;
unchanged views retain timestamps. Staged additions with no pinned blob fail
explicitly instead of inventing replacement content. The manifest alongside the
view records the source revision and restored blob IDs.

Run `python3 scripts/test-source-view.py` for nested recovery, executable/symlink
modes, live edits, stable reuse, corrupt generated metadata and source-path guards.
Run `python3 scripts/build-standalone-cores.py --configure-only` to validate both
upstream CMake configurations without a lengthy native compile. The regular
`./build.sh` still compiles and checks native outputs normally; no task exclusions
or changes to third-party source are required for this recovery.

The 0.5.13 generated `environment.cpp` view clears the host option map and its
update flag at initialization. Pinned LibretroDroid retains that map across
teardown; carrying it into another session can retain regional/machine options.
`test-region-host.py` checks the actual compiled host, including preservation of
new explicit overrides when a core registers its defaults. The upstream checkout
is unchanged. The generated Genesis wrapper includes the app-owned
`play_genesis_diagnostics.h` for actual regional state and loaded-BIOS checksums;
`test-cd-regions.py` uses original generated firmware/data in a repeated-region
sequence. Neither helper ships game/BIOS payloads or patches vendor files.

The extra-core manifest evaluator also uses the same generated view for Snes9x.
The existing checkout lacks 28 pinned files, including `build/Makefile.common`;
Make evaluates the repaired view and CMake compiles its pinned source paths.
The source checkout and its deletions remain untouched. Existing source-view
checks cover nested missing inputs, symlinks, reuse and live local edits.

At a new `retro_load_game`, the app-owned Genesis wrapper invalidates only the
cached CD-BIOS loaded flag. This reloads the user's current firmware instead of
reusing a region-only cached copy. The repeated-region native probe also replaces
a generated Europe BIOS with different generated bytes and verifies the new CRC.

The generated Genesis `loadrom.c` view calls the app's checksum capture immediately
after a successful CD BIOS read, before byte swapping. The core later changes an
interrupt vector in its in-memory image, so checksums taken after initialization
cannot identify the original loaded file. No firmware bytes are patched by the
adapter or written back to the source file.

Vectrex: VecX software renderer, `.vec` cartridges (or `.bin` with system choice), analog joystick and buttons 1–4. Requires a user-supplied 8,192-byte `vecx.bin` system ROM through the standard firmware prompt. The app-generated VecX source view removes upstream embedded BIOS arrays and reads this file instead; upstream sources remain unchanged. Color overlays and 3D accessories are not integrated. Vectrex playback was confirmed by the user on 2026-12-04.

## Later-console frontends

Flycast and Dolphin use their supported Libretro CMake targets with GLES enabled. Dolphin's pinned Sys assets are packaged through the existing core-assets installer. Play! uses its supported Libretro target, public Framework JVM/stdio APIs and a Bionic stdio cookie bridge into the host VFS. The isolated build generates three small source adaptations: the private core-preference and per-game card-directory selection in `main_libretro.cpp`, stdio selection in `DiskUtils.cpp`, and untagged address comparison for Android protection faults in `ee/EeExecutor.cpp`. The build asserts each upstream insertion point before replacing target sources. No adaptation is written into a vendor checkout.

The host advertises VFS v4 with 64-bit stat and fills large caller reads through bounded JNI/provider transfers. API table initialization and the fallback backend pointer are thread-safe. The Vulkan interface comes from xemu's pinned public Libretro header; the host reuses one staging buffer and the existing GLES compositor. The generated host source routes Vulkan context/device negotiation, reset, video callbacks and release through `play_vulkan.cpp`.

xemu builds using its supported Meson Libretro frontend. Its own read-only VFS block driver consumes the app's private content alias. A generated-config adjustment disables libc feature probes (`close_range`, `getrandom`, `copy_file_range`) which can link against the build phone despite lacking declarations at the Termux toolchain's public API level; QEMU's existing portable fallbacks remain in use. Non-platform native dependencies are staged under private APK names with rewritten SONAME/NEEDED references and no build-machine RPATH. See [later engines](modern-engines.md) for prerequisite versions and validation limits.

The generated host video presenter unbinds `GL_ARRAY_BUFFER` before supplying its client vertex arrays. Flycast can leave its own VBO bound after rendering; without this reset the host treats CPU vertex pointers as VBO offsets and presents black. `test-dreamcast-video.py` runs an original SH4 framebuffer program through Flycast and the compiled host Video presenter, checking displayed pixels with GLES readback.
The standalone Flycast, Dolphin and Play! builds use app-owned complete source views for missing tracked files in initialized nested dependencies. This recovers deleted build inputs from their pinned Git blobs without changing vendor checkouts.

For Flycast, the generated host initializes all four controller ports immediately after `retro_init` and before loading content: a standard joypad on Port A and no devices on Ports B–D. The setup uses public Libretro callbacks and records a native diagnostic. Connecting only after the GL surface appears is too late for the initial Maple device construction. The generated SH4 probe also issues Maple DMA queries to verify Port A button/trigger state, VMU recognition and Port B absence.

The host separately counts fresh video callbacks, duplicates, completed core intervals and generated PCM duration through the app-owned frame-statistics module. PCM time is counted before output/mute checks, while core intervals provide an explicitly approximate fallback for cores with no audio. Public runtime AV timing callbacks update the stored rate and the next host pacing interval. Flycast enables its supported vblank-pacing option instead of changing its emulation implementation.

## VMU and live Dreamcast accessory

VeMUlator source adaptations are generated into `build/native-source/vmu-*`:
last-dot extension detection (dotted provider/private paths), an explicit 48:32
aspect ratio (the pinned host collapses the frame when the core reports Libretro's
zero-aspect fallback), initialized RAM/flash allocation, initialized flash writer
and released flash buffers, plus batching the public single-sample audio callbacks
through the host's existing batch API. DCI is normalized by the app's bounded
metadata adapter, avoiding the upstream unsigned DCI reversal loop. No vendor
checkout is modified.

Flycast compiles `flycast_vmu_adapter.cpp` through the standalone CMake override.
It observes the existing LCD callback and reads the current card through Maple
RawDma while paused. The generated version script adds only `play_vmu_*` to
upstream's exports. `play_vmu_bridge.cpp` holds a reference to the loaded library
and provides bounded JNI copies; it owns no storage implementation.


## Display-library revision compatibility

`libraries/libinfinifx` and `dependencies.lock.json` both select `05f7cf7`.
InfiniPlay passes its existing saved monochrome light color to
`grayscaleLightColor`, retaining `grayscaleTint` in the parameter map; the dark
color and RGB/BGR CRT order keep their existing settings. No stored shader
preference keys change. DisplayCompatibilityTest validates the actual app graphs
for every console panel against the pinned library schema and checks custom
monochrome colors and BGR order. These checks do not establish device appearance. The optional
`python3 scripts/test-display-gles.py` checks the shipped LCD palette endpoints
and CRT RGB/BGR channel order on a real GLES3 driver; it uses generated pixels,
not game content or Activity screenshots.

Additional local library regression coverage and the viewport-normalization fix
were retained during revision alignment. A backup patch and Git stash preserve
the original uncommitted library edits.


The local Sound Termux manifest records the installed OpenMPT 0.8.11 patch.
All other native package pins retain their prior values. Its SONAME and all 267
public symbols from the previous packaged OpenMPT remain available. A generated
silent-module fixture exercises the JNI bridge's probing, metadata, duration,
bounded PCM and invalid-input handling. This checks the patch integration, not
exhaustive tracker-format playback.

## Mega-Chip interpreter

Three exact Cadmium RS-M8001 source files are vendored with their MIT notice and
SHA-256 entries in `third-party.lock.json`, from revision `77fe529471d704bda7f9947b7619aba44719ff02`.
They remain unmodified. `src/main/cpp/megachip_adapter.cpp` owns the Libretro
callbacks, independent timer/PCM scheduling, input, and CPU budget. It uses the
interpreter public API; unsupported complete state capture is explicitly declined.
JAXE speed changes use its existing public core option, with no vendor patch.

The Mega adapter supplies a full-period xorshift source for standard CxNN
random-byte-and-mask results through the interpreter's public register state.
The historical fixed table correlates one-ant rejection sampling with birth
rolls and can prevent population growth indefinitely. The vendor files remain
byte-for-byte hash-locked; the frontend owns this random-source policy, clock,
frame yields and PCM scheduling. A deterministic seed is available for tests.

## Termux native input refresh

The installed GLib 2.90.3 retains all 1,898 exports from the previously staged
2.90.1 library. PCRE2 10.50 retains all 79 prior exports from 10.49 and adds nine;
ASCII/Unicode match/reject and invalid-pattern cleanup checks through GLib pass.
The environment manifest now records those installed versions. No other package
pin changes. Native integration and generated-core checks still gate the APK.

Xbox's configuration fingerprint includes the package manifest and resolved
Vulkan loader path. Its previous cache referenced the removed SDK loader
`libvulkan.so.1.4.369` after an upgrade to 1.4.372. A changed fingerprint reruns
QEMU's existing configure, which refreshes Meson's dependency cache while
retaining ordinary compiled objects. No vendor file or platform library is
patched, and the exact package-version guard remains in place.

## Dolphin rejected-load cleanup

The standalone build generates `build/native-source/play-dolphin-boot.cpp` from
the pinned Dolphin Boot source. It substitutes cleanup for its three failed-load
returns, unwinding only the services initialized before each failure. A deferred
CMake target adapter substitutes this file on `dolphin_libretro`; no writes pass
through the completed source view's links into upstream. Normal unload and
single-core exception-stack shutdown are unchanged. See the rejected-load checks
in [validation](validation.md).

The Android host build also generates a Java/Kotlin source view in
`retro-host/build/generated/retro-host/java`. It adapts the pinned
`GLRetroView.onDestroy` to run core shutdown on the emulation thread, retaining
Dolphin's single-core signal-stack and EGL lifetime requirements. The source
view is generated by the host Gradle task from the existing upstream checkout.
