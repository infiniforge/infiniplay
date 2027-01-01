# SVG touch controls

The gameplay overlay and controller editor share the same artwork and responsive defaults. Controls are grouped into directional, face-button, option, shoulder/trigger, stick and numeric-keypad clusters. Each cluster gets one uniform scale and translation; measured button proportions, staggered rows and diamond arrangements stay together. Reference photos that overlap rear triggers use a separated shoulder pair for usable touch targets.

Portrait layouts use space below the game display first and reserve the controller footprint so tall and rotated displays can shrink to clear the controls. Landscape layouts put clusters in side columns, using overlays where space is limited. Keypads receive their own central area. DS/3DS reserve a portrait controller footer and use side controls in landscape. Layouts respond to the safe view's dimensions, density and orientation. Small visible controls receive minimum 48dp touch targets where space permits, with nearest-center selection between adjacent targets. Mode/editor buttons have separate 48dp targets and Android accessibility descriptions.

Genesis and Sega CD use the three-button pad, while 32X uses the six-button pad. Famicom Disk System uses the NES pad, PC Engine CD uses a standard PC Engine pad, and the SC-3000 joystick overlay uses the compatible SG-1000 pad. The SC-3000 keyboard panel uses the extracted export-model keycaps with the existing PicoDrive keyboard bindings. The measured Pi and Reset keycaps have no matching input in the current keyboard bridge. The Family BASIC keyboard uses SVG key shapes and its existing key arrangement.

Inputs missing from a reference stay in their logical cluster with labeled fallback SVGs. Game Boy Color, Virtual Boy and the CHIP interpreters use SVGs with their existing arrangements. Some supplied references are perspective photographs or third-party controller variants. The Atari 7800 artwork uses the catalog's RetroGameBoyz-compatible pad.

Existing per-console and per-orientation edits take precedence. Choose **Reset** in the controller editor or **Reset this orientation** from the session controls menu to restore the recommended cluster arrangement. Dragging, pinching and Size / position edits move or resize the whole selected cluster by default. Turn off **Move and resize whole cluster** in Size / position for individual edits. Layout saves remain separate per console and orientation; existing saved positions and sizes take precedence.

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

Open **Pause → Touch controls** for dead zone, sensitivity, response curve, and **Analog Simulation**. Simulation works in either mode. Normal measures displacement from the saved D-pad center. Fluid measures from your initial touch. The angular gate selects directions before the native scheduler applies proportional frame pulses. Analog sticks continue sending analog values. Keypads keep their individual mappings. WonderSwan's X/Y keycaps and the N64 C buttons retain their artwork and bindings but share directional footprints that include the spaces between their buttons.

Mode and tuning preferences are saved across sessions. Auto Press and each button's fire rate are saved per game and remain enabled through layout refreshes, inactivity hiding, controller disconnects, and leaving or reopening gameplay. Swipe up turns Auto Press off; swipe left reduces that button's rate to None. Held fingers and directional inputs are still released when gameplay pauses or the controller disconnects.

## Angular D-pads and visual editor

Tap the drawn cross/star beside a D-pad to choose the custom-drawn 4-way cross, 8-way star, or sector-editor icon. **Setup → Directional controls** offers the same editor by name. Configuration controls do not send gameplay presses. Both Virtual Boy D-pads, both WonderSwan clusters and the N64 C cluster have independent settings.

Four-way defaults divide the entire footprint into four 90-degree sectors centered on the cardinal axes. Eight-way defaults use eight 45-degree sectors; a diagonal selects both corresponding cardinal directions. Direction updates use a single native command containing both axes. Four-way gating is defended again by the frame scheduler, including PWM transitions. Ordinary physical-controller mappings remain available.

The visual editor shows translucent sectors, radial dividers and the central dead zone. With **Test touch** on, drag to see the selected direction without sending input to the game. Turn it off to drag a divider or the dead-zone edge. Choose a divider in the list and use the large +/− buttons for precise one-degree adjustments. Dead-zone and hysteresis controls also have large adjustment buttons. Hysteresis defaults to 3 degrees and is capped locally to half the neighboring nonzero sector width so narrow sectors remain reachable; the radial dead zone defaults to 12%.

Rotational symmetry links quarter-turn counterparts. Turning it off permits independent divider edits. Divider moves exchange width between adjacent sectors, retaining a continuous 360-degree partition. Diagonals may shrink to zero; cardinal sectors retain at least one degree. Reset 4-way/8-way restores standard sectors. Directional gating, Normal/Fluid origin selection and Analog Simulation remain independent.

Save settings for this controller or enable **Override for this game**. Use **Use controller defaults for this game** and Save to remove an override. The directional configuration is separate from existing orientation-specific layout files. The native direction markers show actual scheduled input, including PWM off frames, rather than only the finger's location.

## Validation

The portable sector tests cover full angle sweeps, 4-way exclusion, standard 8-way sectors, dead zones, angular hysteresis, symmetry, independent divider edits and zero-width diagonals. The compiled host tests exercise 4-way PWM transitions, independent Virtual Boy/WonderSwan lanes and N64 C-button routing. The standard Termux build exports **build/controller-layouts/index.html** and **bounds.json** for all 37 controller profiles at ten portrait/landscape phone/tablet viewports using the packaged measurements. Bounds and complete bindings are checked automatically. These checks do not establish comfort, accessibility service behavior, or multitouch acceptance on a physical device.

## Cluster bezels and printed legends

The packaged `controllers/decorations/` SVGs add fixed trim and shell-printed labels from 32 of the controller references used for the moving surfaces. This includes the NES white surrounds and red lettering, SNES face-button plate, Jaguar keypad plate and engraved numbers, Vectrex rings/numbers, and handheld option labels. Controls whose reference already prints the legend on the moving key retain that existing artwork. Profiles without a matching reference keep their existing fallback graphics.

Decoration paths are separate, noninteractive layers behind the moving controls. Shared plates are partitioned among their source anchors, reassembling under the cluster's common transform. Labels and trim follow cluster movement/scaling and Fluid origins; they do not depress with the keycap. Recommended layouts fit the decorative extents as well as the original caps. Directional surrounds participate in the directional footprint; printed labels add no separate actions. Existing saved positions/sizes still take precedence; Reset this orientation restores a default fitted to the new trim.

Regenerate from the inspected catalog with `python3 scripts/import-controller-decorations.py /path/to/controls`. The optional generation tool reuses that catalog's `generate_control_art.py` mask/Bezier tracing helpers and needs Pillow, NumPy and Potrace. It writes standalone path-only SVGs with source-image fingerprints/credits in `decorations.json`; builds and runtime need no controls checkout, fonts or photographs. Curated fixed-plate/lettering regions are in `scripts/controller-decoration-regions.json`. Small photographic details and perspective remain approximations from those references. `python3 scripts/preview-controller-decorations.py` exports vector composites and an inspection contact sheet (Pillow/rsvg-convert).

The renderer reuses AndroidSVG and keeps an 8 MiB cache of size-bucketed trim bitmaps to bound memory and avoid replaying complex traced photo paths on every touch frame. The SVGs remain the authoritative assets. Automated checks reject raster payloads/font-dependent legends and validate source anchors, credits, cluster transforms and decorative extents across the existing 370 viewport cases.

Dreamcast, GameCube, Xbox Duke and PlayStation 2 now use measured SVG input surfaces and traced fixed labels/bezels. Their original stagger and cap proportions are retained through the common cluster transforms. The Dreamcast central LCD opens the [standalone VMU](vmu.md) confirmation without emitting a gameplay button. VMU D-pad and A/B use the credited measured VMU reference. Rear controls absent from the inspected front references retain the common fallback shapes.

Dreamcast omits all fixed decoration, including the surrounding rings and external Start trim. Its original moving SVG caps, triangular Start button and intrinsic button labels remain. The decoration import recipe disables the Dreamcast trim profile so regeneration preserves this choice.

Single left/right shoulder pairs share the same top row and available height, including Dreamcast’s L/R triggers when its left side has more directional clusters than its right side. Saved control positions remain independent overrides.
