# Later console engines

InfiniPlay integrates pinned upstream Libretro cores in the application process:

| System | Core | Media | Firmware and graphics |
| --- | --- | --- | --- |
| Dreamcast | Flycast | GDI and tracks, CDI, CHD, CUE, M3U; SH-4 ELF homebrew | `dc/dc_boot.bin` (2 MiB), `dc/dc_flash.bin` (128 KiB), GLES 3 |
| GameCube | Dolphin Libretro | GCM, ISO, RVZ, GCZ, DOL homebrew | Shipped free replacement IPL/DSP and compatibility data, GLES 3 |
| Wii | Dolphin Libretro | WBFS, WIA, WDF; selected ISO/RVZ/GCZ; WAD after NAND import | Shared Dolphin system data, Classic Controller frontend profile, GLES 3; user-owned BootMii/vWii NAND import for WiiWare |
| PlayStation | PCSX-ReARMed (already bundled) | CUE, CHD, PBP, M3U, PS-X EXE | Existing regional BIOS prompts |
| PlayStation 2 | Play! | ISO, CUE, CHD, ELF homebrew; explicitly selected PS2 CSO | HLE firmware, GLES 3; JVM initialized through Framework's Android API |
| Original Xbox | xemu Libretro | ISO/XISO through the frontend VFS | Android 10+, Vulkan-capable GPU, MCPX ROM (512 bytes) and flash BIOS (256 KiB or 1 MiB) |

These integrations do not establish compatibility or full-speed retail-game playback. Roadmap statuses distinguish engine integration from device/game acceptance. No proprietary firmware or games are distributed.

## Storage and controls

Bundled core assets install on the worker once per pinned revision. An atomic revision marker avoids re-statting thousands of installed files on every launch, and individual payload writes avoid per-file fsync stalls.

All external bytes and companion lookup use InfiniSelect. Large image files remain random-access references. Runtime views register before core creation. GDI metadata preserves track sequence, LBAs, sector sizes and byte offsets while replacing filenames with private VFS aliases. The VFS exposes version 4's 64-bit stat operation and fills large core reads with bounded 64 KiB JNI transfers.

The Xbox engine's existing `content` protocol delegates disc bytes to the Libretro VFS. Its private alias names are intercepted inside the emulator host; they are never Android picker or provider requests. Its upstream CHD reader does not support this VFS protocol, so Xbox CHD is rejected instead of extracting the archive or booting sparse placeholders. Use ISO/XISO. Xbox console storage and its generated dashboard/HDD/cache live under app-owned `saves/xemu/system`; firmware is linked from the app's firmware directory. Proprietary source firmware remains unchanged.

Play! uses the Framework stdio stream API through an app-owned Bionic cookie bridge to the existing Libretro VFS. Its generated source view selects that stream for image reads, keeps core preferences under `saves/play_ps2` and memory cards/HDD/host files in the per-game save directory, and compares untagged Android addresses in its protection-fault handler. Upstream checkouts are unchanged.

Dreamcast explicitly connects its standard controller on Port A and initializes Ports B–D as disconnected before loading content, allowing Flycast to attach the default VMU. GameCube and PS2 have separate left/right analog sticks. Xbox includes both sticks, both triggers, Back/Start and black/white buttons. The common responsive cluster layout and Fluid Controls apply in both orientations. Right-stick release is independent of the left stick.

## Dreamcast timing

The host explicitly enables Flycast's `reicast_vblank_pacing`: each frontend interval advances one emulated vblank, including loading screens or 30 FPS games that do not draw every vblank. Threaded rendering remains enabled. Without that option Flycast can advance multiple vblanks during one frontend call, so counting calls does not measure game speed.

The optional overlay counts fresh core video callbacks separately from speed. Speed uses the duration of generated PCM, counted before audio output or muting; silent sound samples still count. A core that has not provided audio uses an interval-based estimate marked `~`. A 30 FPS game can therefore show about 30 FPS and 100% speed. Debug `core.timing` records also include duplicate frames, core-call rate, target timing and the speed-clock source. Pause/resume restarts the measurement window.

## Vulkan presentation

The host implements the public Libretro Vulkan device-negotiation interface, queue locking, image/semaphore synchronization and teardown. One reusable host-visible staging buffer transfers the selected core image into the existing GLES compositor. This keeps the controller, screen effects and lifecycle paths common. This first presentation bridge performs a GPU-to-CPU copy and GLES upload; device performance must be measured before claiming native-speed Xbox playback.

## Standalone builds

Run `./build.sh` from this checkout. `PLAY_NATIVE_JOBS` controls compiler concurrency. New engine source and nested dependencies are pinned in the ordinary gitlinks/lock file. Large upstream frontends build in isolated CMake/Meson directories.

On Termux, the Xbox build also requires the package versions in `xemu-termux-dependencies.json`: GLib, libepoxy, libsamplerate, libusb, PCRE2, libiconv, libandroid-support, xxHash and zlib. Their native dependency closure is copied under private APK names, with local runtime paths removed. License texts are retained under `licenses/xemu-termux`. This uses installed toolchain prerequisites, not a sibling app's output.

For a desktop NDK build, provide `PLAY_XEMU_PREFIX` containing Android ARM64 GLib, libepoxy, libsamplerate and their dependencies (for example vcpkg's `arm64-android` triplet); the Xbox recipe uses the NDK Android 29 compiler. QEMU's own pinned Meson wheels bootstrap its build. The generator also uses pinned `PyYAML==6.0.5` in the private build environment. The first build requires network access.

## Checks

`test-ps2-io.py` verifies bounded short reads, independent cursors, an 8 GiB virtual image, seeks past 6 GiB, EOF and closing. `test-vulkan-host.py` verifies real device negotiation, semaphore waits, color order, buffer reuse and teardown using generated solid-color images. Java tests cover GDI layout preservation, unsafe/malformed descriptors, archive selection and modern control bindings. The layout gallery checks every profile in ten viewports.

`test-dreamcast-video.py` also checks visible output from an original SH4 framebuffer program through the actual compiled host presenter, including the core-to-host GL buffer-state transition.

Generated CPU programs and ART startup probes are diagnostic fixtures, not commercial-game compatibility tests. Mixed-mode retail discs, sustained audio, state restoration, background/foreground behavior and performance still require on-device acceptance for these new engines.

The Xbox build cache also fingerprints its package manifest and the resolved
SDK Vulkan loader path. Changing those inputs reruns configure to refresh Meson's
dependency cache, preventing references to removed versioned loader filenames.
