# Stereoscopic output

Virtual Boy, Master System and NES sessions have a discrete output-mode slider
below their game screen, revealed by tapping the rendered image. Every session
starts at **Flat**, with the slider hidden. The six
stops are Flat, Anaglyph (red/cyan), Parallel, Cross-eye, Cardboard and Tilt.
Tilt uses the phone gravity/accelerometer sensor through libinfinifx's filtered
viewpoint controller. Headset optical calibration and real-game visual acceptance
remain device-specific; Cardboard starts with the library's identity lens profile.

The app pins libinfinifx and calls its public GLES conversion/capture API on the
Libretro GL thread. Its final-pass adapter supplies the core texture, then draws
the converted texture in the existing game-screen rectangle. Core video and game
state remain owned by the core; settings and presentation belong to InfiniPlay.
Repeated display frames retain the converted image without being paired as new
eye frames. Pending shutter captures hold the last completed output. Reset and
state-load operations clear pending eye pairs and cached source images.

Virtual Boy requests gap-free side-by-side white eye images from Beetle VB,
allowing full eye separation before output conversion. Flat shows its left eye.
Virtual Boy Flat, Parallel and Cross-eye output uses red on black.
This console-specific output palette preserves red intensity and alpha after
packing, without modifying the original eye images or anaglyph conversion.
Master System reads the core's existing 3D-cartridge flag and glasses register.
Generated build copies of Genesis Plus GX's system/VDP files disable its legacy
one-eye suppression and export the shutter phase. Ordinary cartridges retain
ordinary video. Original pinned source files remain untouched.

NES offers a **3D source** selector: ordinary 2D, red/blue anaglyph, red/cyan
anaglyph, Famicom shutter glasses, or shutter glasses with swapped eye order.
The choice is remembered per game. Choosing a stereo output for an unconfigured
NES game selects red/blue input; use the source selector for other formats. With
a 3D source selected, Flat also flattens that source. Ordinary games retain their
full-color original video. Anaglyph reconstruction cannot restore discarded
colors. Games must have their own 3D option enabled where applicable.

For Famicom shutter games a generated FCEUmm input-source view observes OUT1
(bit 1 of $4016) while retaining the original controller handler. The phase is
exposed through an app-owned export and paired by libinfinifx; eye order can be
swapped for the game's phase convention. The signal is used only when the user
selects shutter input, avoiding classifying ordinary controller writes as 3D.
See the hardware reference for the [Famicom 3D System](https://www.nesdev.org/wiki/Famicom_3D_System).

These source adapters are generated under build/native-source, retaining upstream
copyright headers; no vendor checkout is edited. Both Termux and NDK builds use
the same generated sources. The render bridge retains its loaded core reference
until reconfiguration and resolves the current thread's JNI environment, avoiding
stale callbacks across GL-thread/context recreation. Source media is never edited.

3DS is excluded from this change following the final requested system list. Its
existing dual-screen/touch presentation is preserved.

Version 0.4.3 reserves the measured control-row height before fitting the screen,
so height-limited landscape layouts cannot place the slider offscreen. Its
version code is 16, distinguishing it from the older 0.4.2 APKs.

## Presentation and idle controls (0.4.5)

Parallel and Cross-eye use a double-width render texture and a matching display
aspect (twice the single-eye aspect), fitted to the full available width/height
without stretching. A two-source-pixel opaque black line separates the eye views.
The slider reserves space below the image only while visible. Tapping the rendered
image reveals it; taps on overlaid buttons and the slider itself do not count as
image taps. The slider is hidden when a session resumes.

Touch controls, the pause button, media controls and the slider auto-hide after
ten seconds without screen touch interaction. Touch anywhere wakes the controls;
the waking gesture does not press an invisible game button. A waking image tap
also reveals the slider. Held fingers, menus and control editing keep controls
available. Releasing the final finger starts a fresh ten-second countdown.
Gamepad input does not restart the screen-touch clock. Timers stop while paused
and are removed at destruction.
