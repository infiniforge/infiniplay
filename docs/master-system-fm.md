# Master System Yamaha FM audio

The bundled Genesis Plus GX core emulates the Yamaha YM2413 (OPLL) FM Sound Unit.
During Master System play, open **Pause → Yamaha FM** and choose:

- **Auto** (default): use the core's cartridge database and region rules. Japanese
  Master System hardware has FM; the core also identifies known FM-enabled games.
- **On**: expose the FM chip, including for compatible export games and FM patches.
- **Off**: disable the FM chip and retain the game's ordinary sound hardware.

The choice is saved per game. It applies on the next launch from the library,
because games often check for the FM board during boot. Changing the setting
does not reset the running game. The menu displays the saved choice; the dialog
and confirmation explain when it takes effect. Games need their own FM music
code; enabling the chip cannot synthesize an FM soundtrack from PSG-only music.

The app supplies the public `genesis_plus_gx_ym2413` option (`auto`, `enabled`,
`disabled`) before loading a Master System game. `MasterSystemFm` defines the
policy and stored values; app-private `sms_fm` preferences use the game ID. Other
console profiles do not receive this option. The existing core's default FM
emulation implementation remains in use. No core source or dependency pin changed.

`test-sms-fm.py` runs an original generated Z80 cartridge that programs an FM-only
tone through ports F0/F1/F2. It checks real core audio: On produces a nonzero tone,
Off is silent, and Auto boots with the export-header default. Video/audio frames,
save-state round trip and original source preservation also pass. The full app
build runs this probe on Termux. These checks establish synthesis and option
routing, not real-game audio accuracy or Android menu/device acceptance.
