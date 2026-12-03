# Touch light guns

Open the pause menu during a game and choose **Touch light gun**, then a device.
The choice is saved per game; the default is **Off · controller**.

| System | Bundled core | Device | Console port |
| --- | --- | --- | --- |
| Master System | Genesis Plus GX | Light Phaser | 1 |
| NES | FCEUmm | Zapper | 2 |
| Genesis | Genesis Plus GX | Menacer or Justifier | 2 |
| Super Nintendo | Snes9x 2010 | Super Scope or Justifier | 2 |

QuickNES and arbitrary imported cores are not covered by this controller contract.
Select FCEUmm for NES Zapper games. Select the peripheral appropriate to the game;
there is no automatic light-gun game detection. One touch gun is supported.

Tap the rendered game image to aim and fire. Holding a finger holds the trigger;
dragging moves the aim, and lifting releases the trigger while keeping the last
cursor position. Aim uses the actual aspect-correct game rectangle. Tapping
outside it supplies an offscreen shot/reload where the core/game supports it.
Visible controller buttons take priority over aiming. The existing controller A
button also triggers; B maps to gun auxiliary A, X/Y to auxiliary B/turbo, and
Start to gun Start/Pause. On Super Scope, B is its Cursor button and X/Y toggles
turbo. Labels are the app's Libretro button identities, not physical gun labels.

The cores draw the cursor: Genesis Plus GX's gun cursor and FCEUmm's crosshair
options are enabled; Snes9x 2010 enables its built-in crosshair. The emulated
Super Scope Cursor button is separate from the frontend aiming crosshair.
Games may still require their own calibration or peripheral setup.

After the controls auto-hide, aiming still works immediately and keeps controls
hidden. Tap outside the game image to reveal the controls, or use Back for the
pause menu. Gun touches do not reveal the stereo slider; change stereo output
before enabling the gun. Either eye in parallel/cross-eye display maps to the
same native aiming coordinates.

## Integration ownership

`TouchLightGun` owns supported profile IDs, device subclasses, ports and touch
normalization. `SessionActivity` selects the peripheral through the public host
API. `PadView` routes one aiming pointer alongside other controller fingers.
`play_lightgun.h` owns gun state on the emulation GL thread. The generated host
`input.cpp` view handles base/subclass light-gun queries, normalized absolute
coordinates, trigger, offscreen/reload and auxiliary buttons.

The pinned Snes9x 2010 frontend only accumulates legacy relative gun coordinates.
`prepare-extra-cores.py` creates `build/native-source/lightgun-snes-libretro.c`
from its pinned translation unit, preserving the source/license. It translates
modern absolute coordinates to native width/current screen height, fixes the
Justifier Start ID, registers its missing pointer mapping and disables the
joypad-only fast path for selected guns. No upstream checkout is edited. Recheck
these revision-sensitive transformations when updating the core pin.

## Verification

`./build.sh` runs portable mapping/geometry tests. On Termux it also runs
`test-lightgun-host.py` against the actual host JNI and input callbacks, and
`test-lightgun-cores.py` against all six peripheral profiles with generated
original NES, SNES, Master System and Genesis programs. These checks cover
coordinate delivery, gun subclasses, trigger/release, retained aim, offscreen
reload and actual core polling. They do not establish commercial-game hit
accuracy, cursor appearance, calibration or Android multitouch acceptance.

The user confirmed the 0.4.6 touch light-gun feature working on device on
2026-12-02. The report did not specify individual games or peripheral profiles;
it does not establish exhaustive calibration, multitouch or lifecycle coverage.
