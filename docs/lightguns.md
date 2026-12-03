# Touch light guns

Open the pause menu during a game and choose **Touch light gun**, then a device.
The choice is saved per game; the default is **Auto · detect from game**.
The pause menu shows Auto's resolved peripheral (or controller). Explicit Off and
manual gun selections override detection. Existing saved selections keep their
meaning after upgrading; choose Auto once for a game previously set manually.

| System | Bundled core | Device | Console port |
| --- | --- | --- | --- |
| Master System | Genesis Plus GX | Light Phaser | 1 |
| NES | FCEUmm | Zapper | 2 |
| Genesis | Genesis Plus GX | Menacer or Justifier | 2 |
| Super Nintendo | Snes9x 2010 | Super Scope or Justifier | 2 |

QuickNES and arbitrary imported cores are not covered by this controller contract.
Select FCEUmm for NES Zapper games. Select the peripheral appropriate to the game;
Auto uses the loaded ROM's identification rather than its filename. One touch
gun is supported; unknown games remain in controller mode. Detection covers known
versions, not every hack, translation or homebrew game.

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

## Automatic detection

- **NES:** FCEUmm's recommended input from its CRC database, NES 2.0 expansion
  device metadata and other core-supported ROM metadata identifies Zapper games.
  The reported console port is preserved, including supported port-1 variants.
- **Master System:** Genesis Plus GX's CRC table identifies Light Phaser games.
- **Genesis:** Genesis Plus GX's internal cartridge-header rules select Menacer
  or Justifier. Detection uses the core's normalized cartridge representation,
  including formats it decodes, instead of guessing from the external filename.
- **SNES:** the pinned core's Super Scope compatibility flag is supplemented by
  22 known ROM CRCs (20 Super Scope, two Justifier) and an exact space-padded
  internal title match for Lethal Enforcers. CRC identifiers are cross-checked
  against [OpenEmu's SNES9x frontend](https://github.com/OpenEmu/SNES9x-Core/blob/master/SNESGameCore.mm).
  Snes9x supplies the normalized ROM checksum after copier-header handling.

Detection is local and queried after the core loads its game, before selecting
controllers. Reset, state load and surface recreation reapply the saved policy.
Switching peripherals never rewrites the ROM. Some games optionally support guns;
choose Off when you want their ordinary controller mode. Games with unrecognized
versions can still use the manual device choices. QuickNES and arbitrary imported
cores do not have this detection contract; the supported bundled profiles above
are required.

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

The app-owned `play_detect_lightgun()` core export returns a packed port/device
recommendation, or zero for an unknown/controller game. FCEUmm's existing adapter
reads its recommended `GameInfo` inputs. The generated Genesis frontend view
captures the core's own load-time peripheral choice, starting from neutral
joypads to prevent carryover across games. This snapshot is independent of later
manual overrides. The generated SNES frontend uses `play_snes_guns.h` with the
core's current ROM metadata. The host queries only the already-loaded library
with `RTLD_NOLOAD`; an absent export means controller mode. Vendor checkouts and
dependency revisions remain unchanged.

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

Version 0.4.7 adds Auto. Synthetic native probes exercise NES 2.0 metadata,
NES/Master System CRC recognition, Genesis internal headers, SNES internal titles
and CRC-only recommendations, unknown-game fallback, cross-game isolation and
recommendations surviving manual Off. Fixtures are generated original programs;
CRC-targeted padding exercises database rows without including game content.
The portable policy tests verify Auto resolution, manual overrides, stable saved
indices and rejection of incompatible recommendations. The user subsequently reported Auto detection working on device in 0.4.7.
The report did not identify individual games, regions or peripheral profiles;
it confirms the reported workflow without establishing exhaustive coverage.
