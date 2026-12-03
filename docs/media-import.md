# Archive, CD audio and NRG imports

InfiniSelect owns the selected URI, grants and relative-sibling resolution. Vault owns
archive and NRG parsing. Sound owns codec selection, audio decoding and PCM
conversion. Play owns selection policy, limits, private staging and emulator paths.
No third-party emulator checkout is modified by this integration.

## First playable archive entry

ZIP (including stored entries), 7z, RAR, TAR and compressed TAR variants,
CPIO, AR/DEB, ARJ and CAB use Vault's installed readers. Play sorts candidate
filenames case-insensitively, with exact-name ordering as a tie breaker, and
imports the first supported ROM or disc image. CUE/M3U referenced members are
companions rather than independent candidates. The selected descriptor and only
its recursively referenced files retain relative paths. Data files copy first;
independent audio can continue through the shared session queue. The
original archive URI stays the game/recents/favorites identity; the title comes
from the selected member. Already imported games launch from their private copy.

Archive names must be safe relative paths. Symbolic links and unreadable selected
members are rejected, as are missing/ambiguous case-insensitive sibling matches,
path traversal and malformed descriptors. References require an exact match or
one unique case-insensitive match. Password prompts, encrypted archives,
multipart-volume discovery, nested archive search and standalone compressed ROM
wrappers other than Vault's existing Zstandard container support are not added.
A codec/parser error is reported; it never selects an unrelated later game.

## Positional access and limits

Play opens descriptors through InfiniSelect and probes the actual open handle.
A seekable, known-length descriptor becomes a read-only block device. Vault uses
it for archive indexing and entry reads. Stored ZIP and supported uncompressed
TAR/CPIO/AR entries can expose direct byte windows. NRG footer/table inspection
and track extraction use positional reads on those windows or the original
seekable descriptor, without first copying the complete NRG. Compressed archive
entries still require decoding; direct random access is never claimed for their
decoded bytes. Sources that cannot seek are staged once per archive operation.

Plain-file provider handles close as soon as each track copy finishes; positional
NRG handles close after that image is normalized. A containing archive keeps its
one shared source handle for the operation. Stream wrappers explicitly release
their owned devices because BlockDeviceInputStream itself only borrows a device.
Failure and size-limit paths use the same release scopes. A 99-track CUE therefore
does not require 99 simultaneous remote/provider handles.

The emulator requires local paths, so chosen ROMs, discs and required companions
still have private working copies. Decoded PCM uses a positional block/prefix cache;
existing explicit Sound export APIs still use random WAV header writes. Selected source media is always opened
read-only; writable provider capability never authorizes modifying a ROM/archive.

Import bounds are 512 media/generated files, three reference levels, 1 MiB per
CUE/M3U, 4 GiB per ordinary imported file or stream-only outer archive, and 8 GiB
per complete staged set, including retained encoded audio/NRG and normalized
NRG tracks. A directly seekable outer archive need not fit the staging bound.
Seekable NRG tracks are limited by the complete set budget. Archive catalogs are
limited to 200,000 members and 512 descriptors (8 MiB combined descriptor data). Free-space checks and cancellation
remove incomplete working files; no partial game enters the library.

## CD audio

Import retains the encoded audio files. It no longer converts every CUE audio
track into a complete WAV before launch. Raw BINARY tracks remain byte exact;
CHD files stay compressed and the core handles their on-demand reads.

Classic 44.1 kHz stereo 16-bit PCM WAVE files play directly. Readers that
expect raw CD audio receive a header-free, sector-padded window over the original
WAVE payload, without decoding or a PCM cache. The linked Saturn,
PC Engine CD and Sega CD readers also play compatible 44.1 kHz stereo Ogg Vorbis
tracks directly using their own Tremor decoder. Other formats/rates/layouts use
Sound's installed streaming decoders and a read-only positional WAVE view,
normalized to CD PCM as blocks are requested. Sega CD receives a WAVE view;
Saturn, PC Engine CD, PlayStation and 3DO receive raw PCM views so container
headers never become audible samples. Sound pads the final partial CD
sector with silence and preserves CUE INDEX/PREGAP timing. MOTOROLA audio uses
explicit big-endian decoding; encoded files containing data tracks are rejected.

The Android projection lives in Sound's `AudioPcmDescriptor`; it exposes
app-owned decoded PCM, never a separate route to user storage. Play owns its
session descriptors and cache lifetime. Its app-owned adapter exposes virtual PCM
paths through the public Libretro VFS v3 protocol, using independent positional
read cursors over borrowed descriptors. Ordinary disc files retain the host
filesystem implementation. No proxy descriptor is reopened through `/proc`,
which Android can deny. Unsupported VFS versions are rejected. At most two streaming audio decoders
remain active, rather than one decoder per track. Frame-seekable decoders seek
into the original encoded source; other streaming decoders fill a prefix cache.
The cache may grow to the complete track if all of it is played, and is removed
when the session closes. Abandoned session caches are cleaned on the next
emulator-process start. Sound decoding failures remain explicit. The frontend intentionally emits
temporary silence for pending audio, with a visible track-loading/error notice;
see [shared CD loading](cd-loading.md).

Some codecs do not report an exact decoded length. Sound counts their output
once with bounded buffers and no PCM file, caches the exact frame count against
encoded file size/mtime and decoder, then reopens for playback. This first check
can still take time; the loader shows duration-check progress and the report logs
it. Ordinary legacy decoders that buffer the complete encoded input/PCM are
excluded from the CD streaming path. Unsupported codecs report a real error.

Private boot descriptors use short flat filenames and relative filesystem links to the
imported tracks; the original descriptors and encoded tracks are retained.
This avoids legacy core filename limits without duplicating payloads. Existing
v2 cached audio conversions reuse their retained encoded originals when present.

## Nero NRG

Vault's portable `disc-core` parses NERO/NER5 footers, DAOI/DAOX and ETNF/ETN2
single-session CD track tables. Supported payloads are MODE1/2048, MODE2/2336,
MODE1/2352, MODE2/2352 and raw 2352-byte AUDIO. Track payloads remain byte exact;
stored DAO pregaps and ordinary TAO inter-track pregaps are represented in CUE.
Normalized BIN/CUE media is passed to the existing PlayStation, Saturn, Sega CD,
PC Engine CD or 3DO core. A generic NRG uses the existing system chooser.

Multisession, DVD, cooked Mode2/2048, subchannel-bearing tracks, unknown modes,
overlapping/out-of-bounds tracks and malformed metadata are rejected. CDTEXT,
ISRC/catalog, track flags and additional indices are not exported. This is CD
normalization, not a universal Nero image mount or DVD emulator.

Old cached NRG/archive imports are refreshed into a new private subdirectory;
v2 CUE/M3U conversions reuse retained encoded originals without reimporting the
source. Game IDs, authoritative sources, saves and settings are preserved.
Original private cached media is retained. A private import revision
marker prevents repeated preparation; no metadata is written into selected media.

## Validation

`./build.sh --max-workers=1 --console=plain` runs Play core tests, positional NRG
parser tests, app/Select tests, APK checks and (on Termux) synthetic emulator
probes including a generated NRG normalized and loaded through Opera. Vault's
archive-import tests cover stored ZIP positional windows, compressed ZIP/TAR.GZ
copy-out and limits. Sound's CD tests cover rate/channel/precision conversion,
sector padding, byte limits, cancellation and source preservation.
`python3 scripts/test-media-import-runtime.py` separately uses the built debug APK
under ART with generated ZIP/RAR/7z/TAR/CPIO/AR/Zstandard ROMs, positional NRG and
encoded audio tracks (requires FFmpeg for fixture generation). It checks actual
imports and unchanged source hashes, rather than only parser methods. These checks
do not establish Android provider behavior, every codec, cross-app URI-provider
behavior or retail CD/BIOS compatibility. Installed-app acceptance remains necessary.

Version 0.5.5 also repairs previously relocated absolute aliases in place,
preserving cached payloads and saves. Queue state and remaining/failed track
numbers appear in debug reports. See [shared CD loading](cd-loading.md).
