# Shared CD loading

Sega CD (all three BIOS regions), PC Engine CD, Saturn, PlayStation and 3DO use
one frontend loader, transfer queue, readiness model and drive indicator. Core
adapters only choose their required raw-PCM or WAVE representation. Existing
BIOS requirements, source identity and per-game saves remain authoritative.

## Startup and background audio

For CUE/M3U media, data-bearing files materialize first. Independent audio files
are opened through InfiniSelect and inspected by Sound for their exact CD timeline, then
recorded in an app-private `.cd-loading.json` plan. The session starts once its
data files and accurate disc layout are available. Audio transfers continue in
one background queue; requesting a pending track promotes it ahead of other
queued tracks. Completed files publish atomically. Interrupting a session removes
partial transfers and leaves completed tracks available for the next launch.
A per-import lock serializes overlapping old/new session writers.

The actual console firmware/game runs while remaining audio materializes.
PlayStation requests the real BIOS boot logo while background transfers remain.
Several bundled Libretro cores require a valid content path and reject an empty
`retro_load_game(NULL)` call, so this is not a universal empty-drive BIOS boot
before any data is available. The normal loading indicator covers data/layout
preparation; BIOS/game rendering begins after that shared startup gate.

Accurate lengths are necessary to construct a CD table of contents. Tagged or
header-described formats can often provide them from limited positional reads.
Codecs without exact lengths need an initial bounded duration scan. Archive
members without positional access must be materialized for that inspection.
Single-file images with embedded audio, CHD and NRG normalization retain their
existing required image-preparation steps; their core receives the same session
activity/read interface. Loading does not invent track durations or alter indices.

## Pending audio policy

At the user's request, gameplay continues with temporary silence when requested
audio is not ready. `Track N is loading` appears unobtrusively at the display edge.
Once bytes are ready, subsequent reads return real samples at the current CD
position; playback does not restart the track or stall the emulation thread.
Sound still owns decoding, rate/channel conversion and sector padding. Import does not require exporting complete tracks to WAV. Two active decoders and a bounded 2 MiB
hot-block cache serve background PCM reads; the ordinary Sound disk cache fills
only as played/prefetched ranges are decoded.

The app-owned public Libretro VFS uses Java readers for pending PCM. This avoids
Android proxy-FD page caches retaining temporary zero pages after audio becomes
ready. RIFF headers and declared sizes stay valid throughout loading. Data reads
never substitute silence. Source/decoder failures remain explicit in reports and
show `Track N could not load`; reopening the game retries missing transfers.

## Activity indicator and themes

The generic disc lamp follows actual disc reads, materialization reads and audio
preparation. A count shows remaining transfers; a requested track gets its own
loading/error notice. `CdActivity` contains UI-independent state. The placeholder
`CdDriveIndicator.Palette` and view can be replaced by a future controller theme;
no controller-theme implementation is claimed by this change.

## Relocated cached imports

New short aliases use relative symbolic links, so moving a prepared import into
an existing game's private directory preserves its tracks. The shared session
preparer also repairs old absolute aliases when the relocated directory's exact
staging UUID matches their original target. Targets must remain inside that
private import. Repair changes only generated links, preserves game IDs/saves,
and never downloads or copies source payloads again. Missing or escaping targets
remain errors; filenames are not guessed from unrelated cached directories.

CD import/preparation updates the modal indicator for source/companion resolution, archive-directory and descriptor reads, each data-file copy, audio-track inspection, NRG/TOC/CloneCD normalization and disc finalization. Known-length copies show a per-file byte total and percentage; stages without a measurable total use an indeterminate indicator. Updates are throttled during copying.

Background encoded-track copies also publish the current track and measured byte percentage to the in-session drive indicator. Foreground stream-only audio preparation uses the same measured copy progress as data tracks.

## Favorites being encoded

A Favorites export can publish a full private CUE and exact pending-audio frame counts once its data tracks are complete. External plans watch for the encoder’s atomic track publication rather than starting duplicate source transfers. The existing VFS queue emits silence while a track is absent, then warms real PCM at its current playback position. The UI keeps a nonmodal transfer card and enables Launch at this data-ready point. This applies to split ISO + MP3/FLAC conversions; copying an intact archive requires that archive to finish first.
