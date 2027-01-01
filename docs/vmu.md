# Dreamcast VMU

The Dreamcast touch controller includes the live 48×32 LCD from the VMU in
Port A, slot 1. The overlay reverses Flycast’s LCD row order vertically for the controller-facing view, preserving the horizontal pixel order. Tap the LCD, or choose **VMU · launch standalone** in the
session menu, then confirm **Launch VMU**. Play pauses Dreamcast, reads the
current card through Flycast's Maple interface, and creates a separate
`vmu-suspend.state` checkpoint before closing the Dreamcast core. A standalone
copy of the card's mini-game runs through the bundled VeMUlator core. Leaving
the VMU relaunches Dreamcast and restores the checkpoint automatically.
Manual save slots are independent. Checkpoints remain recoverable after an
interrupted launch; opening the original Dreamcast item retries restoration.
An empty card or a card with no standalone game produces an explanatory dialog
and leaves Dreamcast paused with a return button.

The main Open browser also accepts `.vms`, `.dci` and `.vmu` files. Select
**Dreamcast VMU** for ambiguous raw `.bin` cards. VMU launches use the ordinary
InfiniSelect import/Recents/Favorites path. DCI payloads are normalized to VMS;
raw 128 KiB cards are interpreted through their directory and FAT, preserving
fragmented program order. Files must contain a mini-game; ordinary Dreamcast
save data cannot run as a program. Multiple mini-game entries require opening
the desired game's VMS file. All processing is bounded to a 128 KiB card.

VeMUlator uses HLE and requires no VMU firmware. D-pad and A/B are supported;
BIOS Mode/Sleep switching remain unsupported by VeMUlator. InfiniPlay
provides a versioned, pointer-free Libretro state for the VMU CPU, RAM, timers,
interrupts, mutable flash and display. It saves automatically when the session
pauses or closes, then restores when that VMU mini-game is opened again. The
standalone mini-game flash is also exposed as VeMUlator's 128 KiB Libretro save
memory; InfiniPlay persists it in the same game's private per-game save file
and reloads it on launch. These mechanisms preserve both emulation progress and
flash data. Each launched mini-game has its own save.
Standalone changes stay in that private save; they do not write back into the
Dreamcast card used to launch the mini-game. Flycast's own card writes and
regular Dreamcast saves remain unchanged. The screen is polled at most ten
times per second while visible; no filesystem polling is needed. Card
extraction only occurs on confirmed launch.

The measured SVG artwork uses the same catalog tracing pipeline as other
controllers. See [reference and reproduction details](../artwork/controller-references/vmu/README.md).

Validation uses an original LC86 program (LCD, A/Up input, batched audio,
repeat sessions and unchanged source), fragmented/FAT/DCI metadata fixtures,
and an original SH4 program for live Maple LCD and card reads. Synthetic
checks do not establish compatibility with every retail VMU mini-game or
on-device acceptance of the complete Dreamcast → VMU → Dreamcast flow.
