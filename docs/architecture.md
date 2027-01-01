# Architecture

The root Android application `com.infiniplay` targets ARM64, compile SDK 36, target SDK 35 and minimum SDK 26. `play-core` is portable Java 17 for geometry, control mapping, firmware policies, media manifests and multi-source button state. `retro-host` compiles the Java/Kotlin public API of pinned LibretroDroid 0.13.2; CMake builds its native host and Oboe; the build packages 25 emulator core libraries, including separate upstream CMake builds for PPSSPP and Citra.

`PlayActivity` hosts Folder's complete browser surface through the thin InfiniSelect gateway, routes View/Share through the same immediate-open flow, requests shared .iflink collections through the permission-owning Folder relay, stages through InfiniSelect, stages content and gates launch on core/firmware availability. `SessionActivity` runs non-exported in `:play_session`, keeping a native crash separate from the library UI. Its LifecycleRegistry owns the GLRetroView lifecycle. Native media, polled-keyboard, serialization and geometry calls execute on its GL thread. Android lifecycle pauses release controls and capture save memory. The pause/settings dialog pauses emulation; changing removable media leaves frames running so games observe the eject interval.

`PadView` draws [SVG touch controls](touch-controls.md) and handles multiple fingers, D-pad diagonals, analog sticks, stylus and drag/pinch editing. `ControllerPlacement` fits logical clusters with independent uniform transforms before `PlayStore` applies saved overrides by input ID. Touch targets can extend beyond the artwork. DS and 3DS reserve space for the default controls below the touch screen.

The portable touch controller tracks pointer ownership, floating origins, and gestures. The overlay supplies hit geometry and draws the state. Native `PlayTouchInput` advances autofire and each digital direction's fractional accumulator immediately before every `retro_run()`, including each frame of a batched step. Each button lamp combines the latest frame’s scheduled presses with the session’s ordinary button state. The fire-rate ring uses an independent pulse tied to emulated time. The generated host merges scheduled pulses with the existing joypad, keyboard, and N64 C-button mappings. The ordinary analog and physical controller routes remain in the session input mux.

ScreenLayout fits the largest aspect-correct screen rectangles inside the complete area reserved for play, using the full width in portrait and full height in landscape; customizable controls overlay the image. Every Libretro final frame passes through the pinned libinfinifx GLES engine into a view-resolution, host-owned render target. Pixel scaling is the default; long-pressing a screen opens its independent per-game shader picker for smooth scaling, LCD-over-pixel, or CRT-over-smooth. Console profiles supply native logical panel dimensions and subpixel orientation; the LCD options include light/dark gaps and separate monochrome dark/light colors. The host composes each DS/3DS source crop into its own fitted destination viewport before native presentation, preserving independent upper/lower shader settings and touch mapping. Optional stereo conversion remains before this final display pipeline. The pause/settings action is a small translucent button over the play view instead of a full-width toolbar. For DS/3DS, `play_screens.h` draws the two source rectangles during the host's final render pass. The generated `video.cpp` replaces the final draw call and adds an optional bob pass for N64; pinned source is unchanged. DS cores must output top/bottom at zero gap. 3DS uses a 400×480 combined frame with a centered 320-pixel lower screen. Incompatible core layouts/hybrid arrangements need an adapter; importing a core alone does not guarantee compatibility. The hinge gap is app-owned, remains proportional across orientations and rejects touch in the bezel/upper screen; the DS default is 64 native pixels and can be changed from the pause menu. The native host is compiled with an explicit `<functional>` include for newer Clang headers.

Removable media uses standard Libretro callbacks on the emulation thread. The small FCEUmm adapter includes pinned implementation files in application-owned translation units and exposes the real FDS drive state as disk callbacks. This includes state restored from saves and disk changes from controller shortcuts. It never modifies the pinned submodule. Eject, select and insert are separate operations; side selection while inserted is rejected. The theme record supplies console-specific Open/Eject styling. Cores using the standard legacy disk interface work with the same UI; the host advertises disk interface version 0.

`LaunchProgress` tracks selection ownership, outstanding worker tasks and the emulator handoff on the main thread. Chained callbacks finish their current task only after scheduling follow-up work, keeping the browser blocked throughout. Selection ownership persists across firmware prompts, while the visual loading window only covers active work/handoff. `LoadingOverlay` uses a separate modal Android window so it also covers Folder's embedded topmost SurfaceView; Session dismisses its loader on the first rendered frame or a core error.

N64 Bob deinterlacing is stored per game. The host replaces its final GLES pass with a direct core-framebuffer bob filter, uses the VI field marker passed by Mupen64Plus-Next to select the active field, and interpolates omitted scanlines. It leaves emulation cadence unchanged; progressive titles can retain full vertical detail by leaving it off.

Fresh atomic JSON reads keep launcher and emulator-process settings consistent. Content import uses a single worker and staged copies; data and the disc layout publish before execution. Independent CD audio decodes on demand and substitutes silence for pending or failed reads; see [shared CD loading](cd-loading.md). UI errors retain a recoverable launch path. Additional cores must be compatible Android ARM64 ELF shared libraries; ELF screening checks architecture, not trust or core ABI correctness.

Source locks cover all direct checkouts, with upstream nested pins recorded by their parent gitlinks. Standard Android tooling resolves third-party Maven dependencies. Termux builds remove local runtime RPATHs and package their C++ runtime; NDK builds use static libc++. Both link 16 KiB-aligned native libraries. `scripts/check-pins.py` refuses mismatched direct dependencies.

The 5200 keypad uses a small generated `input.cpp` addition exposing polled Libretro keyboard state. Each keypad button maps to its real key code, rather than sharing the fire-button mapping. The 5200 controller subclass is selected explicitly. The app-owned LibretroDroid input adapter reserves event port 4 for hardware and on-screen keyboard events, translating Android keycodes to Libretro key IDs without changing the pinned host class layout. A generated PicoDrive source adapter maps those keys to the SC-3000 matrix; FCEUmm uses its existing polled keyboard path when the Family Keyboard expansion is connected. The same generated input adapter exposes relative mouse movement, buttons and wheel events for Genesis Plus GX; touch drags and an external Android mouse feed the optional Mega Mouse, while the Master System paddle uses the existing analog X axis. Extra-core source/define manifests are evaluated from pinned upstream Makefiles and compiled out of tree. PicoDrive uses portable interpreters with no dynamic recompiler; 32X performance needs device evaluation.

The PCE CD adapter registers the loaded CD set with the same standard removable-media callbacks used by FDS and Sega CD. It keeps eject and insertion separate so the emulated drive observes a real tray interval. Source adapters and build manifests remain in app-owned files.

mGBA is built from its pinned supported CMake Libretro target, with desktop
frontends, optional dependencies and GPU renderers disabled. NeoPop and
WonderSwan use the existing evaluated upstream Makefile source/define manifests.
All three retain the portable ARM64/16 KiB packaging checks. No upstream source
is edited. The new profiles reuse the same Folder/InfiniSelect import, collection,
gamepad, orientation, control-customization and session paths.

The app-owned `ngp_adapter.c` includes the pinned NeoPop translation unit and
adds the standard save-memory view over its writable cartridge flash. NeoPop's
normal unload-only `.ngf` path cannot supply a background SRAM snapshot by
itself. The adapter exposes the loaded cartridge buffer and length only while
loaded, allowing the existing GL-thread host save/restore path to persist it
in the game's private core-specific save directory. Source ROM bytes are never
replaced. WonderSwan's own save-memory API supplies cartridge SRAM.

WonderSwan's eight directional buttons map directly to the core's stable
landscape keymap; display rotation is independent. LibretroDroid handles the
core's rotation/geometry callbacks. Play gives it the available controller-safe
viewport so a rotated game is fitted using its current aspect ratio.


The existing five later-system profiles now have bundled defaults. PCSX, DeSmuME
and Mupen64Plus-Next join the upstream Makefile source-manifest evaluation path.
PCSX retains upstream NEON translation-unit defines and its ARM64 recompiler.
Mupen's target compiler generates structure offsets into an object; the build
extracts its upstream `@ASM_DEFINE` records for assembler headers, avoiding host
ABI guesses. Its upstream export map keeps private ARM64 references local.

PPSSPP and Citra are built with their own supported CMake projects in separate
caches to avoid their target names/options colliding with each other or the
native host. Both Termux and desktop NDK builds stage the two resulting libraries
through the app's generated JNI source set. Optional desktop frontends, web
services, tests and LTO are disabled for Citra. Its complete source view supplies missing tracked build inputs from pinned Git blobs in app-owned output, including nested dependency CMake files; present source stays linked and vendor working trees remain untouched. The existing generated source view removes
a developer-hook installer that assumes `.git` is a directory; pinned files are
unchanged. A generated copy of its error formatter handles Bionic's GNU `strerror_r` signature correctly. Termux uses pinned AOSP NDK CPU-feature compatibility sources and a
small include adapter so LibreSSL can supply its reentrant syslog implementation
without conflicts with Termux's inline polyfills. Desktop builds use the NDK.
Both large builds embed their exact pinned revision despite upstream scripts
that assume `.git` is a directory. Citra consumes this revision in its save-state
header; an `UNKNOWN` revision breaks state round trips. The source locks and
offline notices cover all new cores and compatibility data.

The build initializes only the PPSSPP/Citra dependency trees used by these core
configurations; unrelated CI fixtures and standalone frontend dependencies are
not required. PSP asset preparation runs on the import worker under the loading
overlay, before the emulator handoff. DS/3DS options fix the native two-screen
frame layout and enable pointer input so the existing screen splitter and
bezel-rejecting touch map can be used directly.

## Third-party extension policy

Keep pinned upstream checkouts clean. Add behavior in app-owned wrappers,
Libretro adapters, or build rules; existing generated compatibility source views
remain under our build output. See [dependency integration](dependency-integration.md)
for extension boundaries, revision checks, cleanup rules, and the vendor-file
restoration record.

See [stereoscopic output](stereo.md) for the flat-default mode slider, pinned InfiniFX pipeline and generated eye-signal adapters.

See [touch light guns](lightguns.md) for tap/drag aiming, per-game peripherals, core cursors and generated integration adapters.

The 0.5.0 profiles add four pinned Makefile-source-manifest cores: Virtual
Jaguar, Opera, Beetle Saturn and JAXE. `ExtendedLayouts` owns their controller
contracts; Jaguar numeric keys use the existing GL-thread keyboard adapter with
the core's public number-row option. JAXE's three profiles share one binary and
select documented compatibility presets through public core options. No new
storage implementation or companion-app dependency is introduced.

Archive traversal is the existing InfiniSelect/Folder listing and source-resolution
contract. Play maps names to returned opaque entry URIs for its media-selection
policy, then prepares private emulator files. No archive parser, decompressor,
backend URI constructor or outer-archive temporary copy lives in production Play.
The complete remote UI stays Folder-owned.

Cdrdao TOC parsing and raw track normalization are public Vault disc-core APIs.
Play recognizes the descriptor through that API, obtains referenced source bytes
through InfiniSelect, and supplies only private working copies to normalization.
The resulting standard CUE uses the existing boot and per-core loading pipeline.
The selector's embedded lifecycle now follows host visibility so stopped clients
do not retain Folder's remote accessibility hierarchy.

CloneCD candidate/reference selection stays in Play; parsing and CUE preparation
use the pinned Vault disc-core API. Original IMG/SUB working copies are retained,
and the established boot aliases/VFS provide the core paths. Nonrepresentable
subchannel behavior is explicit in the preparation result and diagnostics.

`MediaRegion` inspects bounded private disc headers on the launch worker. Its
result drives per-launch Sega CD core selection, Saturn's public region option
and regional firmware requirements in both the launcher and emulator process.
Unknown regions use a per-game choice in PlayStore, without changing global core
preferences. See [media regions](media-regions.md).

`NumberedDisc` is a portable media-selection proposal for ISO track 01 and
consecutive matching MP3s. MediaSources exposes its confirmed synthetic CUE
through the existing Node contract. A typed proposal interrupts import before
payload copying; the launcher requests explicit consent and retries through the
same import/refresh path. CdLoading reopens that synthetic entry through
InfiniSelect when background tracks need materialization.

Vectrex uses pinned VecX with software vector rendering, a 33:41 display, analog joystick and four numbered buttons. `.vec` selects Vectrex; ambiguous `.bin` requires a system choice. Vectrex playback was confirmed by the user on 2026-12-04.

Vectrex: VecX software renderer, `.vec` cartridges (or `.bin` with system choice), analog joystick and buttons 1–4. Requires a user-supplied 8,192-byte `vecx.bin` system ROM through the standard firmware prompt. The app-generated VecX source view removes upstream embedded BIOS arrays and reads this file instead; upstream sources remain unchanged. Color overlays and 3D accessories are not integrated. Vectrex playback was confirmed by the user on 2026-12-04.

3DO input: the session explicitly connects Opera port 0 as a standard joypad and disables unused ports, with one active input device for compatibility. Touch controls include A/B/C, L/R, P and X plus the D-pad. Native checks inspect Opera’s peripheral bus for every direction/button press and release; game/device controller acceptance remains pending.

FavoriteTransferService owns long-running Favorite copy/conversion/publication in the library process, independently of PlayActivity and the isolated emulator lifecycle. Data-ready converted game entries use external CD loading plans and atomically published audio tracks. PlayStore serializes same-process game-record writers so background publication cannot overwrite concurrent imports. The inline transfer card never holds the selection gate.

The default session process remains `:play_session`. A launch token is acknowledged during secondary-process attachment and Activity entry. If Android returns cancellation after at least eight seconds without acknowledgement or a recorded crash/ANR, Play retries the same prepared game once in CompatibilitySessionActivity in the existing library process. Superseded late primary entries exit before native initialization. After Android cancels an unattached launch, subsequent launches use compatibility mode for the current device boot. A new device boot tries the session process again. Compatibility execution shares the library process, so a native crash there can also close the library and its background work; acknowledged core failures never trigger this retry. The user confirmed a PC Engine CD launch through this compatibility retry on 2026-12-05; this does not establish behavior for every core.

The generated Saturn CHD source view accepts RW/RW_RAW track metadata and
projects stored subchannel bytes into the existing raw-sector API. It reuses
the native CHD reader and retains original Q bytes, including CRC errors.
The upstream core checkout is unchanged.

The in-session setup menu offers a persistent Frame rate counter toggle (off by default). Its overlay samples a thread-safe count of completed `retro_run` calls once per second, including batched core frames. Pauses restart the sampling interval. This measures emulation cadence, not unique game animation frames or game-logic ticks. Screen spacing is shown only for DS/3DS.

Audio diagnostics record session pause/resume, Android stream start/stop results and state, plus ten-second input frame and nonzero-batch totals. These distinguish core silence from a stopped output stream after an interruption; they do not establish audible device output.

When Android revokes a stopped audio stream during backgrounding, the generated host resume adapter closes that stream, recreates its output and buffers, and retries playback once. A failed initial open also gets another attempt on resume. Stream failures leave emulation running and remain in the debug log.

DirectionalGate owns the shared 360-degree sector partition, radial dead zone and angular hysteresis. PadView is a ViewGroup with separate accessible vector mode buttons, and uses one TouchController directional path in Normal and Fluid modes. It passes gated axis pairs and the four-way restriction to the native frame scheduler in one GL-thread command. Native direction snapshots drive the visual feedback. Composite WonderSwan and N64 directional footprints reuse the original controls and bindings. PlayStore stores controller settings and optional game overrides in directional-controls.json, independently of legacy orientation layout files. The visual sector editor tests a local gate without injecting game input.

ControllerArtwork loads fixed trim/printed legends from decorations.json separately from the input surface index. ControllerPlacement includes source-anchored trim bounds in the uniform cluster fit while keeping the original cap scale and bindings. PadView paints the noninteractive trim behind the moving surfaces, translating both with Fluid origins, and reuses an 8 MiB bounded size-bucket cache for traced SVG playback.

CHIP-8 family timing, per-game speed overrides and the app-owned Cadmium Mega
adapter are documented in [CHIP-8 family emulation](chip8-family.md). Existing
JAXE compatibility profiles remain separate. Mega timers/PCM run independently
of the instruction budget; no upstream source adaptation is required.

## Rejected hardware-core launches

The generated native host unwinds all three rejected content-loading paths before
reporting an error: core deinitialization, callback revocation, VFS cleanup and
host reset. A rejected load does not call the normal game-unload or graphics
context-destroy hooks, since those stages were never entered. New host creation
also resets the previous environment and VFS. Native surface readiness becomes
true only after content and graphics initialization complete; SessionActivity
ignores premature SurfaceCreated events from the host View after a caught error.
This prevents a subsequent software core from calling stale Dolphin graphics or
disk callbacks. Repeated destruction after a rejected load is harmless.

Dolphin's generated Boot source separately unwinds its initialized UI, logging,
input and controller services on failed boot, including disk-control state. It
leaves the ordinary successful-game unload path intact. The generated source is
selected through the standalone CMake adapter; pinned vendor files are unchanged.

## Hardware presentation state boundary

The app-owned presentation guard captures the core's GLES program, framebuffer,
viewport, vertex-array/buffer, texture/sampler, pixel-buffer, mask and enabled-test
state. Frontend effects and screen presentation use unbound sampler objects and
neutral drawing state, then restore the core state before its video callback
returns. Dolphin can leave a mipmapped sampler on texture unit zero; allowing it
to override frontend non-mipmapped texture filters produces black output without
a GL error. The JNI effects callback also preserves the native presenter viewport
and program around PixelVideo allocation/clear operations.

Debug GameCube sessions log only selected frame boundaries: core graphics state,
small pixel samples of source/effects/screen, errors at each boundary, effects
texture IDs and screen geometry. Sampling is limited to frames 1, 2, 60, 180 and
multiples of 600; it never reads a full framebuffer or logs every rendered frame.

## Runtime emulation pacing

The host re-reads the core's public AV information after a geometry-only timing
notification, once `retro_run` has returned. This covers Dolphin's initial VI
settle from 119.88 to 59.94 Hz and PAL 100 to 50 Hz even when the visible dimensions
stay the same. Geometry payloads are never treated as full AV structures.
Explicit AV timing takes priority if both notification types occur in one step.
Notifications are consumed once; there is no per-frame timing poll. The scheduler
finishes its current wait before adopting the new rate for the next step, keeping
manual speed multipliers separate from the core's base interval. Applied target
and display rates appear in the bounded core log as `timing.applied`.
