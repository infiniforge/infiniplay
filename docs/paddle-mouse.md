# Master System paddle and Genesis mouse

The bundled Genesis Plus GX core can use optional Sega peripherals on player
port 1. Their settings are saved per game in the pause menu. Enabling one
selects that peripheral for port 1; the other port remains a standard pad.

## Master System paddle

Choose **Master System paddle** in the pause menu. The centered touch slider
sets paddle position from left to right, and the left analog stick on the
player 1 gamepad controls the same axis. The existing **1** button fires;
**PAUSE** remains available. Turn the option off to restore pad or Light Phaser
input.

## Genesis Mega Mouse

Choose **Genesis Mega Mouse** for Mega Drive/Genesis or Sega CD games. Dragging
on the game picture moves the mouse and presses its left button. A second touch
presses the right button. A connected Android mouse sends relative movement,
left/right/middle buttons and the vertical wheel. Touch D-pad/buttons remain
available outside the game picture.

The Mega Mouse and an optional light gun share port 1, so enabling the mouse
uses that port in place of the gun for the current session. Choosing a light gun
from the pause menu turns the mouse option off.

## Integration and verification

The core already defines the Master System Paddle Control and Mega Mouse
peripherals. The app selects their public Libretro device IDs. The generated
LibretroDroid input source supplies Android mouse deltas and button state
without modifying the pinned host checkout. The paddle reuses the host's public
analog X event path.

The standalone `./build.sh` workflow builds these changes. Real paddle hardware,
commercial mouse games, Android mouse devices and touch gestures still need
on-device acceptance.
