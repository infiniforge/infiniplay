# Shared CD loading

Sega CD (all three BIOS regions), PC Engine CD, Saturn, PlayStation and 3DO use
one frontend loader, transfer queue, readiness model and drive indicator. Core
adapters only choose their required raw-PCM or WAVE representation. Existing
BIOS requirements, source identity and per-game saves remain authoritative.

## Startup and background audio

For CUE/M3U and cdrdao TOC media, Play prepares the game data and keeps references to independent audio. Raw tracks use their sector counts. Encoded tracks use the last observed decoded length when available. A first launch estimates the duration from the encoded file size and preserves every declared CUE index. Startup opens no optional audio payloads. Play uses the decoder’s length when available or learns it when playback reaches the end of the audio.

If the source is missing, Play supplies silent sectors through the last CUE index or across the declared TOC window. A missing or corrupt audio companion can still have a valid track number and index. Data-bearing files (including files that share data and audio tracks) are required. Single-file images such as CHD retain the selected core's own disc handling.

## Playback

Reference-backed game data and audio use InfiniSelect positional reads on dedicated workers. Reads request only the bytes the core needs, split at a 64 KiB maximum, and cache those exact ranges (up to 4 MiB per reader). A slow read can pause game
frames while Play shows disc activity and keeps the pause menu available. A
timed-out required read shows a disc error with a return to the library. A
pending positional read continues across pause and focus changes; closing the
session cancels it. A sequentially compressed archive may still take time to
reach a distant offset.
Vault streams the prefix without loading the complete image into memory, keeps a
bounded temporary disk spool of decoded bytes, and permits a longer read window
for slow archive decoding. A first distant seek still has to decode its prefix.

Sound starts decoding when emulation asks for samples. It uses the disc’s published track length to expose PCM in roughly 23 ms blocks. A track with unknown duration can play while its length is still unknown. Pending blocks return silence, and subsequent reads use decoded samples at the current CD position. Reference-backed raw audio uses the same nonblocking queue. For a mixed BINARY CUE with uniform 2352-byte sectors and audio after all data tracks, Play keeps the original indices and reads the audio tail on its own provider handle. A music seek within that tail cannot make a core data read wait for it. Unreadable sources and decoder failures return silence and appear only in debug reports. Encoded audio with an estimated duration is padded or clipped to its published length. At most two decoders and a bounded memory cache serve each session.

Play exposes audio views through the Libretro VFS so temporary silence cannot persist in an Android proxy descriptor's page cache. The drive indicator follows reads and any active background work. Cached imports and in-progress Favorite encodes can still supply tracks as they become available.

If Android cannot open an audio output stream, the emulator continues and drops its samples.

## Relocated cached imports

New short aliases use relative symbolic links, so moving a prepared import into
an existing game's private directory preserves its tracks. The shared session
preparer also repairs old absolute aliases when the relocated directory's exact
staging UUID matches their original target. Targets must remain inside that
private import. Repair changes only generated links, preserves game IDs/saves,
and never downloads or copies source payloads again. Missing or escaping targets
remain errors; filenames are not guessed from unrelated cached directories.

Open, Recents and Favorites resolve their selected source through the same launch path. An offline Favorite can point at a different physical source from its original. Play remembers each prepared layout so switching between them preserves the game ID and saves without reimporting. The loading indicator appears for slow source resolution, disc layout or emulator startup. Measurable transfers show byte totals and a percentage.

## Favorites being encoded

A Favorites export can publish a full private CUE and exact pending-audio frame counts once its data tracks are complete. External plans watch for the encoder’s atomic track publication rather than starting duplicate source transfers. The existing VFS queue emits silence while a track is absent, then serves real PCM at the requested playback position. The UI keeps a nonmodal transfer card and enables Launch at this data-ready point. This applies to split data + MP3/FLAC conversions; copying an intact archive requires that archive to finish first.

Audio requests that fall behind playback remain queued for retrieval after
current-position requests and nearby read-ahead. Retrieved PCM stays in an LRU
memory cache sized to one sixteenth of the Java heap, from 4 to 32 MiB.
The preparation indicator follows the currently requested block.
For large LZMA entries, Folder uses Vault's bounded native streaming decoder.
A solid archive must still decode the compressed prefix to reach a later audio
sector. Available blocks play while later blocks are pending.

## Persistent offline Favorites

Add to Favorites copies the selected ROM, complete archive or disc set through
InfiniSelect into the persistent collection media namespace. SHA-256 fingerprints
reuse an existing completed copy with identical bytes. Each source record retains
its original URI, display name and MIME metadata. Favorite links target the local
media. The final link publishes only after all files complete. Removal releases
the payload after its last system favorite reference is removed.

Eligible CUE/TOC and CloneCD mixed-mode discs offer Original, MP3 and FLAC. Converted data
tracks retain their sector bytes and sector mode. Audio tracks retain their
published numbering, ordering, stored pregaps, indexes and explicit gaps.
Output uses a CUE and STORE-only ZIP entries for direct positional data access.
Sound supplies seekable PCM audio views through the existing VFS. Unsupported
layouts retain their complete original media with a conversion notice.

Copies and conversion run in the existing foreground transfer service with
progress and cancellation. Conversion checks space for scratch, archive and
publication. A fingerprint reuses an existing persistent payload after copying
and hashing the selected source. Sources with identical bytes at different URIs
share persistent storage, while their original metadata remains recorded.

Conversion fallback displays the specific incompatibility in the transfer card.
CloneCD sets with unrepresentable R-W data or invalid Q timing retain their
complete original archive/set. Initial format eligibility uses descriptor
metadata; full subchannel validation occurs after the user chooses conversion.

CloneCD optimization automatically uses lossless CD-FLAC CHD when the original
SUB data cannot be represented in CUE/audio ZIP. The complete 96-byte subchannel
record is preserved per sector, including nonstandard Q bytes. Valid Q records
supply track index metadata while the original SUB bytes remain authoritative.
This also selects lossless CHD when MP3 was requested. Original keeps the source
format. Input ranges still use InfiniSelect. The encoder verifies output before
persistent publication.

CloneCD subchannels are inspected before Choose a format appears. Validated
small layout metadata and SUB bytes are retained for this Favorite operation.
A subchannel-bearing image offers Original and FLAC (CHD). MP3 is omitted.
The full inspection is reused during encoding and cleared with the operation.
