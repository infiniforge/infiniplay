# SC-3000 and Famicom keyboards

PicoDrive provides SC-3000 machine emulation. InfiniPlay exposes it as a separate
system profile and routes .sc files to PicoDrive with the machine forced to
SC-3000. The standard touch pad and an on-screen keyboard can be used together.
The on-screen keyboard uses the extracted SVG keycaps and measured arrangement
of the SC-3000 export model. See [SVG touch controls](touch-controls.md).
USB and Bluetooth keyboards send key-down and key-up events into PicoDrive's
SC-3000 key matrix, including Shift, Ctrl and Function modifiers.

For NES/Famicom games using Family BASIC, select **Family BASIC keyboard** in the
pause menu while using FCEUmm. This connects the keyboard to FCEUmm's Famicom
expansion port; the regular player controllers remain on their own ports. The
keyboard setting is remembered per game. The on-screen keyboard button appears
when the expansion is connected. Famicom keyboard input is currently available
with FCEUmm, not QuickNES.

The generated LibretroDroid adapter uses input event port 4 for keyboard keys.
PicoDrive's app-owned source adapter translates the Libretro key IDs to its
SC-3000 matrix codes. FCEUmm consumes the same polled Libretro keyboard state
through its Family Keyboard implementation. Pinned upstream checkouts remain
unmodified.

Build integration is covered by the standalone ./build.sh workflow. Keyboard
and SC-3000 behavior still needs acceptance on an Android device with a game or
a Family BASIC program that reads keyboard input.
