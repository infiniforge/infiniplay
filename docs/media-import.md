# Archive, CD audio and NRG imports

InfiniSelect owns selected URIs, grants, container directory listings and entry access.
Its Folder backend owns archive parsing/decompression through Vault; Play never
opens the outer archive or creates an archive reader. Vault disc-core owns NRG parsing. Sound owns codec selection, audio decoding and PCM
conversion. Play owns selection policy, limits, private staging and emulator paths.
No third-party emulator checkout is modified by this integration.

## First playable archive entry

ZIP (including stored entries), 7z, RAR, TAR and compressed TAR variants,
CPIO, AR/DEB, ARJ and CAB use the readers installed in Folder. Play uses only
`FolderStorage.list`, `InfiniSelect.requireSource` and `StorageAccess` to browse
and read them. Browsable CUE/ISO rows expose their opaque original `fileUri`,
which Play opens as media rather than traversing the disc contents.
A selected outer archive URI is passed unchanged to the listing
API. Returned child URIs remain opaque, including nested directories. Play sorts candidate
filenames case-insensitively, with exact-name ordering as a tie breaker, and
imports the first supported ROM or disc image. CUE/M3U referenced members are
companions rather than independent candidates. The selected descriptor and only
its recursively referenced files retain relative paths. Data files copy first;
independent audio can continue through the shared session queue. The
original archive URI stays the game/recents identity; the title comes
from the selected member. Already imported games launch from their private copy.

Archive names must be safe relative paths. Symbolic links and unreadable selected
members are rejected, as are missing/ambiguous case-insensitive sibling matches,
path traversal and malformed descriptors. References require an exact match or
one unique case-insensitive match. Password prompts, encrypted archives,
multipart-volume discovery, nested archive search and standalone compressed ROM
wrappers other than Vault's existing Zstandard container support are not added.
A codec/parser error is reported; it never selects an unrelated later game.

## Positional access and limits

Play opens leaf descriptors through InfiniSelect and probes the actual handle.
A seekable, known-length leaf becomes a read-only block device. Folder decides
whether its entry can support positional access, needs decompression or caching,
or should be a sequential pipe; Play implements none of those archive decisions.
NRG footer/table inspection and track extraction use positional leaf reads when
available. Only the selected ROM/disc and referenced companions are staged for
the emulator, not a whole expanded archive. Play never stages an outer archive
to manufacture random access.

Provider handles close as soon as each track copy/inspection finishes. NRG handles
close after normalization. A 99-track CUE therefore does not require 99 simultaneous
remote/provider handles. Cancellation and failures close handles and remove partial
private imports. Background audio reopens its entries through the same selector APIs.

The emulator receives private paths. Referenced CD data paths use the native VFS callback to call libinfiniselect `StorageAccess.openRandomAccess().readAt()` directly, without extracting the source. Local files and generated PCM keep their descriptor-backed views, while cartridges retain private working copies. Decoded PCM uses a positional block/prefix cache;
existing explicit Sound export APIs still use random WAV header writes. Selected source media is always opened
read-only; writable provider capability never authorizes modifying a ROM/archive.

Import bounds are 512 media/generated files, three reference levels, 1 MiB per
CUE/M3U, 4 GiB per imported leaf, and 8 GiB
per complete staged set, including retained encoded audio/NRG and normalized
NRG tracks. Outer archive size/cache limits are owned by Folder.
NRG tracks are limited by the complete set budget. Archive catalogs are
limited to 200,000 members and 512 descriptors (8 MiB combined descriptor data). Free-space checks and cancellation
remove incomplete working files; no partial game enters the library.

## CD audio

New CD imports retain source references for encoded audio and data. PCM decoding is requested on demand; complete encoded-file and PCM-file downloads are not a prerequisite for launch. Legacy local working copies remain usable. Raw BINARY tracks remain byte exact;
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

## Gateway compatibility (0.5.6)

Use InfiniSelect 0.2.7 and Folder 0.1.15+ for automatic selection of the first
playable member from an outer archive. Link/read-error flags are retained; links
are skipped and unreadable chosen media fail explicitly. Incomplete listings
are refreshed before selection, with cancellation and a two-minute wait bound
per directory (an individual blocking provider call still depends on Android).
The traversal budget is 200,000 entries, 4,096 directories and 64 directory levels;
a single listing is also subject to InfiniSelect's 20,000-entry bound. Nested
archives are not recursively searched. Loading records identify source resolution,
container listing and leaf access separately.

Folder remains optional for ordinary local/granted-provider ROM and CD entry
reads. Without it, select an actual entry offered by the document source or
extracted media through the library's fallback picker. Play does not duplicate
archive parsing as a fallback. Vault Android is a debug-only fixture-provider
dependency; production Play uses only Core's format metadata and Vault's portable
NRG disc-core.

## cdrdao TOC descriptors (0.5.9)

Play delegates cdrdao metadata to Vault's portable `disc-core`, detecting its
`CD_ROM`/`CD_DA`/`CD_ROM_XA` header even when the file is named `.cue`. It obtains
all referenced files through InfiniSelect, then asks `CdrdaoToc.normalize` to
prepare per-track BIN files and standard CUE metadata from those private copies.
Raw audio byte order is corrected; data sectors, byte offsets, track lengths,
synthetic/stored pregaps and supported flags/indices retain their meaning.
The normal shared CD boot/alias workflow consumes the resulting CUE on every
supported CD system. Original descriptors and track files remain untouched.

The supported raw subset has up to 99 tracks and one raw segment per track,
including explicit `ZERO MODE1_RAW` gaps. Unsupported concatenation, WAVE TOC
segments, subchannel modes and unknown directives fail explicitly. Interleaved
shared BIN sources must materialize before normalization; independent audio in
ordinary CUE sets continues to use the existing background queue. Normalized
copies count toward the complete 8 GiB import budget.

For PC Engine CD and Sega CD, a selected raw BIN/IMG (and PC Engine CD ISO) first
looks for a same-basename CUE/TOC, including uppercase suffixes. Those cores can
otherwise interpret a raw track as a cartridge. Missing descriptors produce a
specific error rather than launching it as a ROM. Legacy cached raw-track entries
are prepared again through the same path, retaining their game IDs and saves.
Native bare-image behavior for other cores is unchanged.

Companion names use InfiniSelect's literal-filename resolver. Brackets, spaces,
percent signs, query/fragment characters and Unicode remain filename characters,
with no app-owned backend URI construction. Source resolution and all public
reads stay in InfiniSelect. Format semantics are documented in the
[cdrdao manual](https://github.com/cdrdao/cdrdao/blob/master/dao/cdrdao.man).

## CloneCD CCD/IMG/SUB sets (0.5.10)

CloneCD descriptors are now media candidates, including inside solid archives.
Play reads CCD metadata through InfiniSelect, suppresses its IMG/SUB companions
as independent candidates, and stages all three through the same selector APIs.
Vault's portable `CloneCd` API validates single-session v2/v3 tables, the matching
2352-byte/96-byte sector counts, data modes and ordinary Q positions. It recovers
stored pregaps and extra indices even when the CCD omits `[TRACK n]` sections,
then returns CUE metadata referencing the unchanged private IMG. The existing
short boot-alias and playback VFS paths consume that CUE. No second image copy,
audio transcoding, application archive reader or provider-URI constructor is added.

The complete IMG/SUB pair is required. Multisession, scrambled data, CD-TEXT,
four-channel audio, contradictory indices and invalid extents fail explicitly.
Strict conversion also rejects nonstandard Q/R-W records. Sega CD/3DO cores
have no raw-subchannel input in this frontend, so their explicit conversion mode
counts skipped irregular Q and unmapped R-W sectors in `import.ccd.ready` while
retaining the original SUB. This does not add CD+G, LibCrypt or raw-subchannel
protection playback. Other cores retain strict conversion behavior.

Container diagnostics include a bounded member inventory. Optional same-basename
CUE/TOC/CCD lookup distinguishes a missing companion from an ambiguous match;
ambiguous/unsafe names remain errors. Cached Sega CD IMG imports re-enter the
same preparation path while preserving game IDs, saves and authoritative sources.
Since 0.5.11, [media-region detection](media-regions.md) selects the matching
regional profile and missing-BIOS prompt. The supplied Ecco image has a European
security header, so it selects CD Europe even if the preferred profile is USA.

## Numbered ISO/MP3 sets without descriptors (0.5.12)

For CD systems, a selected ISO numbered track 01 can propose a private CUE when
its directory contains matching consecutively numbered MP3s (02–99). The same
filename prefix identifies the set; descriptive suffixes may differ. Files stay
in their own directory; missing/duplicate tracks or a second ISO track are errors.
An existing CUE/TOC/CCD takes precedence, including case-insensitive descriptor
names returned by the storage owner. No ordering is inferred from unnumbered
music or arbitrary directory order.

Before payload import, Play asks whether to use an **estimated layout**. It
explicitly assumes two-second pregaps before audio tracks and INDEX 01 at each
file's start. Audio durations come from the existing Sound inspection path.
Filenames cannot recover original INDEX 00/01 boundaries, extra indices, gap
lengths or MP3 encoder loss; the result is not a lossless reconstruction. Select
the original CUE when available. Cancel preserves sources and the previous import.

Only private CUE metadata is generated; nothing is written beside the selected
media. Track 01 must be a cooked 2048-byte-sector ISO. Original MP3s use the
existing shared CD-audio/native-or-positional-PCM path, not a new transcoder.
Data starts first; independent audio follows the existing background plan and
track-loading notice. Later launches reuse the confirmed import. Legacy cached
numbered ISO entries get one preparation pass while retaining game IDs/saves.

Archive members are listed and resolved through InfiniSelect. Direct ISO
companions are discovered by asking InfiniSelect for the containing location,
then using its Folder directory-listing API; Play constructs no provider/archive
URIs and implements no public-file backend. Folder absence or a provider without
directory browsing cannot discover an implicit set; use a real CUE with granted
sibling access in that case. Installed-Folder listing failures remain visible.
Region detection and firmware prompts then inspect the resulting private CUE.

All external media and each CUE/TOC/CCD/M3U companion resolve and read through InfiniSelect; cores receive private descriptor paths backed by InfiniSelect random-access handles. Archive traversal remains Folder-owned. Recents retain the opened source/archive identity and original filename. Offline Favorites target the complete on-device copy, retaining the archive as a whole when an archive was selected. Old links resolve fresh source metadata before import. Engine choices persist per authoritative source in Play-owned `item-cores.json` across Recents/Favorites and can be changed with the file menu’s **Change emulation engine…** action; system defaults apply to items without a saved choice. Saves remain separated by core.

Offline Favorites are copied to `Internal storage/infini/play/media/favorites/<id>/` through InfiniSelect’s caller-scoped media publication API and InfiniFolder. Every CUE/TOC/CCD/M3U reference is resolved through InfiniSelect and copied before the favorite link is created. Archives are copied whole for Favorites; the normal game-import archive traversal remains Folder-owned. If Folder is absent, the same gateway uses Play-private storage; no shared-storage permission or direct external filesystem backend is added. A matching current Folder build is required for shared publication.

For a supported single-BIN Mode-1/CDDA disc descriptor, adding a Favorite offers **FLAC ZIP**, **MP3 ZIP**, or **Keep original**. The ZIP contains ISO data, one encoded audio file per track and a rewritten CUE with rebased indices. FLAC preserves audio samples; MP3 is lossy (320 kbit/s) with encoder-delay/padding metadata. Unsupported layouts, including Mode-2 data that cannot safely become ISO, retain the original set. Source media is never rewritten. Removing a favorite only removes its link; copied media remains manageable in Folder. Engine choices are keyed by original source identity, including its offline-copy alias.

Conversion choices are hidden for layouts already known to be unsupported. If validation or encoding discovers an incompatibility during conversion, Play shows a notification and publishes the complete original set instead; cancellation still cancels the operation. Failed conversion scratch is removed before that fallback.

## On-demand CD source access

New CD imports keep CUE/TOC/CCD/M3U metadata locally and store authoritative leaf references in `.remote-media-v1.json`. Sparse private path scaffolds preserve the existing metadata parser/path contract; only explicitly required header metadata can be present, never a complete copied disc payload. Before core creation, the CD VFS maps referenced data paths to a callback that calls libinfiniselect `StorageAccess.openRandomAccess().readAt()` directly. Reference-backed data reads come from the source on demand without extracting it. Region checks request only the required header sectors through the same gateway. Sources that cannot supply positional handles fail explicitly.

Vault supplies metadata-only TOC track windows (retaining MOTOROLA audio byte order) and NRG CUE text/track extents. Play passes these windows to InfiniSelect; it does not download normalized track files. CloneCD still reads its SUB metadata to recover indices and requests only the needed IMG mode headers. Sound owns decoded PCM caching and receives source ranges through InfiniSelect. Exact audio duration detection can require scanning formats without a usable duration/index.

Folder/Vault owns archive metadata, native ranges and bounded decompression range caches. RAR catalog listing no longer verifies every payload. Selected native-archive streams are bounded, cancelable, and report CRC/length failures before successful EOF. Compressed sequential/solid members may require decoding a preceding prefix for a distant read; evicted earlier ranges can require replay, and no complete decoded temporary file is created. No application archive parser or download cache is added to Play. Whole-archive copying remains the explicit offline-Favorite operation.
