# SVG touch controls

The gameplay overlay and the controller editor share the same artwork, controls and default layout. For each matching profile, InfiniPlay fits one uniformly scaled arrangement of the extracted input surfaces into the play area. Each button keeps its measured proportions, and distances between the measured buttons scale together. The fingertip targets of small controls extend beyond the visible SVGs. DS and 3DS reserve a strip below the lower screen so the default controls leave the full touchscreen available to the stylus.

Genesis and Sega CD use the three-button pad, while 32X uses the six-button pad. Famicom Disk System uses the NES pad, PC Engine CD uses a standard PC Engine pad, and the SC-3000 joystick overlay uses the compatible SG-1000 pad. The SC-3000 keyboard panel uses the extracted export-model keycaps with the existing PicoDrive keyboard bindings. The measured Pi and Reset keycaps have no matching input in the current keyboard bridge. The Family BASIC keyboard uses SVG key shapes and its existing key arrangement.

Inputs missing from a reference, such as an unseen shoulder button, stay available in a row beneath the measured controls with labeled fallback SVGs. Game Boy Color, Virtual Boy and the CHIP interpreters use SVGs with their existing arrangements. Some supplied references are perspective photographs or third-party controller variants. The Atari 7800 artwork uses the catalog's RetroGameBoyz-compatible pad.

Existing per-console and per-orientation edits take precedence. Choose **Reset** in the controller editor or **Reset this orientation** from the session controls menu to use the measured arrangement, then drag or resize individual controls as needed.

The APK bundles the extracted SVGs and corresponding measurements under `assets/controllers/`. `layouts.json` includes the reference credits and source layout fingerprints. For a future artwork refresh, run `python3 scripts/import-controller-art.py /path/to/controls/supported-consoles` from the app checkout and review the generated changes. The app builds and runs with the checked-in assets.


## Fluid Controls

Choose **Normal** or **Fluid** above the gameplay controls or in **Pause → Touch controls**. In Fluid, each D-pad and analog stick has a touch area around its saved position that extends beyond the artwork. Touch anywhere in that area to center the control under your finger, then drag relative to that starting point to steer. You can keep steering beyond the touch area until you lift your finger. Lifting returns the input to neutral and the artwork to its saved position. Buttons keep their own touch targets, and the DS and 3DS lower screens keep their stylus targets.

| Gesture on a button | Input |
| --- | --- |
| Tap or hold | Press the button at its selected fire rate |
| Swipe down | Turn Auto Press on |
| Swipe up | Turn Auto Press off |
| Swipe right | Increase the fire rate from None to 4, 8, or 12 Hz |
| Swipe left | Decrease the fire rate down to None |

Auto Press keeps the button active after you lift your finger. With Auto Press off, the selected fire rate applies only while you hold the button. A rate of None sends a continuous press while the button is active. The center of the left lamp turns green when a press reaches the emulator. The outline blinks at the selected rate even while the button is idle. Selecting None hides the outline. You can steer and gesture with separate fingers. Each finger commits at most one swipe. A diagonal drag without a clear dominant direction stays an ordinary press.

Open **Pause → Touch controls** for dead zone, sensitivity, response curve, and **Analog Simulation**. Simulation works in either mode. Normal measures displacement from the saved D-pad center. Fluid measures from your initial touch. Each digital direction receives its own proportion of emulated frames, and diagonal steering can use different horizontal and vertical magnitudes. Analog sticks continue sending analog values. Individual keypad buttons and WonderSwan's discrete directional keys keep their individual button mappings.

Mode and tuning preferences are saved across sessions. Changing mode or tuning, disconnecting a controller, or leaving gameplay clears held directions, latches and autofire.
