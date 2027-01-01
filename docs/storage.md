# Storage and media

All browsing uses `libinfiniselect` with a stable `infiniplay` client ID. Selection preserves the authoritative source reference and reads through the current content URI. Sibling media resolves through InfiniSelect's literal-filename API (`resolveRelativeFile`), preserving bracketed names and URI punctuation. There is no application-owned network/archive/filesystem implementation and no required companion application.

Import and existing library reads share cartridge-extension detection. Unambiguous extensions override the selected/stored system; `.md`, `.gen` and `.smd` select Mega Drive/Genesis. Existing entries retain their IDs and files when their system is corrected, so reimport is unnecessary. Generic `.bin` and disc formats keep the selected system.

InfiniSelect hosts the complete Folder browser and delegates collection writes to Folder; InfiniPlay has no broad storage permissions. Shared links live at `Internal storage/infini/play/{recents,favorites}/<system>/`; see [browser](browser.md) for permissions and deduplication. Source identities remain in links; native working files and saves remain private.

Games are staged under `files/games/<UUID>/`, with their source identity stored in `games.json`. A manifest imports every referenced sibling recursively (M3U → CUE → BIN/WAV); order and relative subdirectories are retained. Absolute/network paths, parent traversal, nested M3U files and malformed/empty manifests are rejected. Limits: 512 referenced files, three nesting levels, 1 MiB manifest, 4 GiB individual media (8 GiB for PS2/Xbox) and 8 GiB complete set. Import failure removes its staged game directory. `.part` files never become catalog entries. Independent CD audio can be absent at launch. Data files needing siblings must be selected from a provider/directory granting access to those files; use InfiniFolder when SAF only grants one file. Import never writes back to selected sources.

FDS content selects FCEUmm/FDS and requires `firmware/fceumm_fds/disksys.rom` (8,192 bytes). gpSP requires `gba_bios.bin` (16,384). Legacy melonDS requires `bios7.bin` (16,384), `bios9.bin` (4,096), `firmware.bin` (131,072/262,144/524,288). PCSX-ReARMed requires a selected 512 KiB regional BIOS (`scph5500.bin`, `scph5501.bin` or `scph5502.bin`) rather than relying on HLE fallback. The first bundle also declares the [Lynx/CD/Neo Geo firmware requirements](systems.md). Neo Geo BIOS archives must contain the required files for the chosen USA AES/MVS profile. Other profiles declare no mandatory firmware; additional core/game requirements remain core-specific. Byte-size checks catch empty/truncated files; they do not authenticate firmware. The user supplies these files; no console BIOS is included.

Firmware slots may use safe relative subdirectories, including Dreamcast `dc/` and Xbox `xemu/`; absolute paths and dot/parent segments are rejected. Missing or invalid firmware triggers a prompt at launch, selected through InfiniSelect and validated as a candidate before replacing its canonical copy. The pending game is launched only after all requirements pass; cancelling aborts that launch.

External cores are privately staged under `codeCacheDir/cores/`, checked as little-endian ELF64 ARM64 and marked read-only. Android may clear code cache after updates; launch then requests a fresh import. Imported native code runs with app privileges. Only select cores from a source you trust. Core IDs select a compatibility profile, not cryptographic verification.

Save memory is `saves/<gameUUID>/<coreID>/save.srm`; the manual state slot is `slot.state`. Automatic snapshots use the core's standard Libretro serialized-state bytes, with the `.state` extension. This format is tied to the exact core and its version; the filename includes the ROM identity and core ID, so snapshots are not treated as cross-core saves. InfiniFolder stores them at `Internal storage/infini/play/snapshot/<system>/<rom snapshot file>` through InfiniSelect's bounded atomic collection API. InfiniPlay also keeps an atomic private copy and uses it when Folder is absent or its installed collection API cannot publish the file; Folder-backed snapshots remain available as a fallback after app data is cleared. InfiniPlay reloads a compatible snapshot when starting the item and captures one when leaving or backgrounding the session. Capture and restore occur on the emulation thread; file publication and reads run on a worker. Manual slot files and SRAM remain separate. FDS writes use the core's save-memory representation in this separate directory. There is no source-file replacement or disk commit action. Save/BIOS export and app backup are not implemented in this initial version.

GBA, Pocket/Color and WonderSwan/Color imports use the same private staging and
authoritative-source identity rules. Their bundled profiles require no external
BIOS; mGBA uses its built-in HLE implementation. The imported gpSP profile still
requires `gba_bios.bin`. Pocket flash is captured as a private whole-cartridge
SRAM snapshot (`save.srm`) through the app adapter, so changes persist through
the existing background save path as well as NeoPop's normal unload path. This
private snapshot is not the portable NeoPop `.ngf` format. WonderSwan SRAM and
mGBA save memory use their normal Libretro interfaces. Saves stay per game/core,
and no selected ROM is rewritten. Actual background/restart and retail-game
save compatibility still require device confirmation.


PPSSPP's shipped open-source core data (including replacement fonts) is copied
from APK assets into `firmware/ppsspp/PPSSPP/` on the import worker. Individual
files are atomically replaced and a pinned-revision marker is written last;
interrupted installation retries on the next launch. Selected source files and
user saves are not replaced by this data preparation. PPSSPP's Memory Stick
files use the existing private per-game/core save directory. Citra is explicitly
configured to use its `Citra/` subdirectory of that same save directory. Both
cores write their own native save formats there; ordinary SRAM and manual states
continue through the host where supported. 3DS content is limited to decrypted
cartridges/executables and homebrew, without a CIA installation or key-management
workflow. The individual-file bound is 4 GiB to accommodate larger 3DS cartridges;
the existing 8 GiB complete-import bound remains in place.

Archive entry selection, NRG CD normalization, native/positional CD audio and negotiated
positional access are described in [media import](media-import.md). All source
handles come through InfiniSelect and remain read-only.

Archive navigation uses InfiniSelect listings and opaque resolved entry handles
throughout. Production Play does not open/decompress outer archives; Folder's
storage backend owns them. See [compatibility and limits](media-import.md#gateway-compatibility-056).

CloneCD CCD/IMG/SUB companions follow the same InfiniSelect reads and private
staging rules; Vault supplies the metadata adapter described in [media import](media-import.md#clonecd-ccdimgsub-sets-0510).

[Media-region detection](media-regions.md) selects the matching Sega CD profile,
Saturn area and regional PlayStation BIOS requirement before launch. Unknown
headers use a remembered per-game choice; source access stays in InfiniSelect.

Confirmed [numbered ISO/MP3 sets](media-import.md#numbered-isomp3-sets-without-descriptors-0512)
write estimated CUE metadata only inside private imports. Directory discovery
uses InfiniSelect's relative-location and Folder listing APIs.

Vectrex: VecX software renderer, `.vec` cartridges (or `.bin` with system choice), analog joystick and buttons 1–4. Requires a user-supplied 8,192-byte `vecx.bin` system ROM through the standard firmware prompt. The app-generated VecX source view removes upstream embedded BIOS arrays and reads this file instead; upstream sources remain unchanged. Color overlays and 3D accessories are not integrated. Vectrex playback was confirmed by the user on 2026-12-04.

All external media and each CUE/TOC/CCD/M3U companion resolve and read through InfiniSelect; cores receive private descriptor paths backed by InfiniSelect random-access handles. Archive traversal remains Folder-owned. Recents retain the opened source/archive identity and original filename. Offline Favorites target the complete on-device copy, retaining the archive as a whole when an archive was selected. Old links resolve fresh source metadata before import. Engine choices persist per authoritative source in Play-owned `item-cores.json` across Recents/Favorites and can be changed with the file menu’s **Change emulation engine…** action; system defaults apply to items without a saved choice. Saves remain separated by core.

Offline Favorites are copied to `Internal storage/infini/play/media/favorites/<id>/` through InfiniSelect’s caller-scoped media publication API and InfiniFolder. Every CUE/TOC/CCD/M3U reference is resolved through InfiniSelect and copied before the favorite link is created. Archives are copied whole for Favorites; the normal game-import archive traversal remains Folder-owned. If Folder is absent, the same gateway uses Play-private storage; no shared-storage permission or direct external filesystem backend is added. A matching current Folder build is required for shared publication.

For a supported single-BIN Mode-1/CDDA disc descriptor, adding a Favorite offers **FLAC ZIP**, **MP3 ZIP**, or **Keep original**. The ZIP contains ISO data, one encoded audio file per track and a rewritten CUE with rebased indices. FLAC preserves audio samples; MP3 is lossy (320 kbit/s) with encoder-delay/padding metadata. Unsupported layouts, including Mode-2 data that cannot safely become ISO, retain the original set. Source media is never rewritten. Removing a favorite only removes its link; copied media remains manageable in Folder. Engine choices are keyed by original source identity, including its offline-copy alias.

Conversion choices are hidden for layouts already known to be unsupported. If validation or encoding discovers an incompatibility during conversion, Play shows a notification and publishes the complete original set instead; cancellation still cancels the operation. Failed conversion scratch is removed before that fallback.

## On-demand CD source access

New CD imports keep CUE/TOC/CCD/M3U metadata locally and store authoritative leaf references in `.remote-media-v1.json`. Sparse private path scaffolds preserve the existing metadata parser/path contract; only explicitly required header metadata can be present, never a complete copied disc payload. Before core creation, the CD VFS maps referenced data paths to a Java read callback that calls libinfiniselect `StorageAccess.openRandomAccess().readAt()` directly. Reference-backed data tracks are read on demand and never extracted. Other local and generated PCM paths retain their descriptor-backed views. Region checks request only the required header sectors through the same gateway. Sources that cannot supply positional handles fail explicitly.

Vault supplies metadata-only TOC track windows (retaining MOTOROLA audio byte order) and NRG CUE text/track extents. Play passes these windows to InfiniSelect; it does not download normalized track files. CloneCD still reads its SUB metadata to recover indices and requests only the needed IMG mode headers. Sound owns decoded PCM caching and receives source ranges through InfiniSelect. Audio decoding and any needed duration scan run after playback requests the track.

Folder/Vault owns archive metadata, native ranges and bounded decompression range caches. RAR catalog listing no longer verifies every payload. Selected native-archive streams are bounded, cancelable, and report CRC/length failures before successful EOF. Compressed sequential/solid members may require decoding a preceding prefix for a distant read; evicted earlier ranges can require replay, and no complete decoded temporary file is created. No application archive parser or download cache is added to Play. Whole-archive copying remains the explicit offline-Favorite operation.
