# VMU controller reference

`reference.jpg`: Evan-Amos, **Sega-Dreamcast-VMU.jpg**, public domain.
Source: https://commons.wikimedia.org/wiki/File:Sega-Dreamcast-VMU.jpg

The inspected front photograph supplies D-pad and A/B surface silhouettes,
material contours, surrounding rings and printed A/B legends. Reproduce with
`python3 scripts/import-vmu-art.py ~/controls`, using the same Potrace helpers
as the other measured controller imports. Measurements are recorded in that
script; source and measurement hashes are in `assets.json`.

Mode/Sleep are omitted from the standalone input surface because VeMUlator's
HLE implementation does not support hardware BIOS mode switching. The normal
session menu remains available to pause and return. No photograph is loaded
at runtime; packaged controls and decorations contain SVG paths only.
