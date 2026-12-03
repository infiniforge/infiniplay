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
its recursively referenced files are copied, retaining relative paths. The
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

The emulator requires local paths, so chosen ROMs, discs and required companions
still have private working copies. WAV generation uses random writes to finish
RIFF headers and CD-sector padding. Selected source media is always opened
read-only; writable provider capability never authorizes modifying a ROM/archive.

Import bounds are 512 media/generated files, three reference levels, 1 MiB per
CUE/M3U, 4 GiB per ordinary imported file or stream-only outer archive, and 8 GiB
per complete staged set, including retained compressed audio/NRG and converted
tracks. A directly seekable outer archive need not fit the staging bound.
Seekable NRG tracks are limited by the complete set budget. Archive catalogs are
limited to 200,000 members and 512 descriptors (8 MiB combined descriptor data). Free-space checks and cancellation
remove incomplete working files; no partial game enters the library.

## CD audio

CUE `BINARY` files are preserved byte-for-byte, including interleaved data/audio.
Other CUE audio FILE types go through Sound's installed decoder registry rather
than an application extension whitelist. This includes ordinary WAVE, MP3, FLAC,
AIFF, AAC/M4A, Ogg/Opus and other formats accepted by its portable, Android or
libVLC fallback handlers. Runtime codec availability and valid input still apply;
unsupported or corrupt audio fails explicitly. `MOTOROLA` audio is decoded as
big-endian raw CD PCM; MOTOROLA data tracks are rejected.

Sound writes 44,100 Hz, two-channel, signed 16-bit PCM WAVE and zero-pads the end
to a 588-frame CD sector. Only the private CUE FILE lines change to the converted
WAVE locations. TRACK, INDEX and pregap timing stays intact. Each whole audio file
is converted once, including files containing multiple indexed tracks. Encoded
files containing data tracks are rejected. No silent substitute audio is used.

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

Old cached NRG/archive and pre-conversion CUE/M3U imports are refreshed into a new
private subdirectory while retaining their game ID, authoritative source, saves
and settings. Original private cached media is retained. A private import revision
marker prevents repeated conversions; no metadata is written into selected media.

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
