# CD loading diagnostics

Debug builds use the supplied bug button in the library or loading screen, and
**Offload debug information** in the pause/error menus. Tap prepares the report;
if no dump directory is configured, InfiniSelect’s directory chooser opens
directly. Long-press the bug button to set or change the destination. The shared
libinfinibug composer accepts extra text and allows excluding logs or screenshots
before saving separate JSON/log/PNG files or sharing a ZIP. No GitHub account,
OAuth registration or automatic submission is used. Release has no report actions.

For a failed game, reproduce it and export immediately. After an emulator crash,
return to the library and use its bug button; persistent core messages remain.
The app supplies disc/firmware diagnostics through the library’s public contributor
API, independent of the import worker and GL thread. Error dialogs remain open
behind report preparation. See [shared debug actions](debug-actions.md).

## Included information

- App/Android versions, device model, process memory and available disk space.
- The selected system/core, core options, entry filename and source access mode.
- Archive selection, copy byte counts/timings, NRG track tables and import errors.
- A launch ID links selection, shortcut resolution, prepared-disc reuse, process
  startup and the first rendered frame. Debug logs identify Open, Recents,
  Favorites and Android handoffs and include a source fingerprint so comparisons
  can confirm that both launches used the same physical source.
- Working-file sizes, CUE/M3U references, missing files, track modes, indices and
  pregaps. Small probes at the declared data index report sector alignment and
  Sega CD/Saturn boot-signature presence without attaching game data.
- Required firmware filenames, expected/actual sizes and MD5/SHA-256 hashes.
  Size checks alone do not establish that the correct regional BIOS was selected.
- Persistent app/core messages and best-effort recent Android messages for this
  app's UID. Reports distinguish native audio, positional PCM and duration scans.

URI locations, credentials and common token/password fields are redacted. Game
images and BIOS files are not attached; filenames and diagnostic messages remain
visible. Reports are app-private until saved to the chosen directory or shared. Each generated diagnostic text file is capped
at 2 MiB; five recent report files are retained in cache. App and native logs
rotate and native message rates are limited. Android may clear cached reports.

## Large discs and compatibility changes

Saturn and PC Engine CD explicitly disable complete-image RAM caching. Normal
core file access and on-demand CHD decoding are retained. CUE/M3U boot descriptors
use short, flat private filenames because Genesis Plus GX's CUE reader has
128-byte line and 256-byte path buffers and builds subsequent FILE paths from the
previous filename. Private symbolic links avoid copying large payloads again;
a bounded copy is used only if links are unavailable. Original descriptors stay
intact, and M3U display labels retain the original disc names.

Old v2 imports can reuse retained encoded tracks and create new short descriptors
without downloading/copying the disc again. Game IDs and saves remain unchanged.
See [audio and archive import](media-import.md) for the current playback policy.

## Track-count import failure (0.5.4)

The reported 0.5.3 failure occurred while copying a CD companion, before audio
preparation or core launch: `Too many open storage handles`. Play retained each
completed track's positional descriptor until the entire import ended, exhausting
Folder's 32 concurrent source slots. Version 0.5.4 closes each copied track and
releases normalization-only handles in a per-file finalizer. Folder's limit and
InfiniSelect source routing are unchanged. `source.closed` messages include the
remaining retained-handle count for future reports.


## Relocation and asynchronous readiness (0.5.5)

The next device report confirmed successful track copying and a valid data boot
signature, then failed before core launch with `Missing or unsafe CD track`.
Refreshing an old cached game had moved its prepared directory while its
absolute generated links still referenced the removed staging UUID. New links
are relative; the session safely repairs affected old aliases against the exact
relocated UUID without reimporting payloads. Saved game identity and save files
remain unchanged.

Reports now distinguish `data-ready`, pending/materialized/failed track counts,
source transfer failures and asynchronous audio failures. Missing independent
audio can be expected while the queue runs; the disc layout is already known.
See [shared loading and its startup requirements](cd-loading.md).

Version 0.5.6 records `source.resolve.begin/done`, `container.list.begin/done`,
`container.selected` and `container.entry.resolve` to distinguish a blocked
source-resolution call from directory listing, entry opening or copying.
The 2026-12-03 0.5.5 report confirms cached Sonic CD alias repair and subsequent
core frames, but its latest Ys RAR import has no terminal event. A later report
contains frozen/dead remote Binder replies from the embedded accessibility
hierarchy. These observations do not prove an archive parser or browser lifetime failure.
The user reported a dropped SFTP server; connection recovery belongs in Store
behind InfiniSelect. Folder 0.1.15 includes bounded stream/range reconnection,
with byte-offset resumption and source size/mtime checks.

## Recent-event retention (0.5.7)

The previous exporter read the latest 128 KiB of each persistent log and then
head-truncated that section to 64 KiB, dropping its newest events. Reports now
preserve each full bounded tail and place persistent messages before potentially
large media inventories. The shared collector also includes recent own-process
exit reasons on Android 11+ and an independent tail of app/core logs.

The later 2026-12-03 report (14:33 local, 0.5.6) contains a partially copied
YsBookI&II.bin, stale session snapshots and frozen/dead embedded accessibility
Binder replies. It has no current terminal import error. This evidence does not
establish whether an SFTP disconnect, cancellation or process termination ended
the copy; collect a new report with this exporter before attributing a cause.

## Exported 0.5.8 reports and fixes in 0.5.9

The report triples supplied in the project checkout confirm successful JSON,
log and PNG export. They identify three application/gateway issues: literal
brackets rejected during companion URI resolution, a cdrdao TOC named `.cue`
rejected as CUE syntax, and a raw PCE CD BIN launched through the core's
cartridge loader (with roughly 797 MB native allocation). The supplied 43-track
metadata ends exactly at byte 767377632. The updated selector and Vault parser
handle those cases; see [media import](media-import.md#cdrdao-toc-descriptors-059).

The latest report also records a cached main-process exit for excessive Binder
traffic, plus a browser screenshot with no embedded frames. The gateway now
closes hidden sessions and reconnects on visibility restoration; this requires
on-device confirmation. Earlier remote reads additionally failed with
`UnknownHostException` for an SFTP hostname. A missing network hostname is distinct
from disc parsing; no report proves that the server was reachable during failure.
Logs now include companion-resolution and TOC-normalization stages, plus gateway
connection/visibility events to distinguish these paths in the next report.

## Ecco CloneCD archive

The supplied archive contains IMG (668071488 bytes), CCD and SUB (27268224
bytes). The CCD declares 17 tracks and lead-out sector 284044, matching both
companion sizes. The previous selector chose IMG and lost the table. Offline
inspection confirmed a raw Mode 1 Sega CD first-sector signature and European
security marker; the user report selected the USA profile. Preparation must
preserve the table and the chosen BIOS must match the disc's region.

The supplied SUB also contains irregular Q records and nonzero R-W data.
`CloneCd.prepare` surfaces these counts for the explicit Sega CD conversion mode;
source files remain unchanged. Manual metadata inspection used the supplied
CCD/SUB plus a generated sparse header-only image, without executing a retail
game or adding game payloads to fixtures. Tests use generated sectors and Q data.

Since 0.5.11, `media.region` records detected/selected regions and the detection
source; the launch snapshot includes the region and detail. Reports enumerate
all supported regional BIOS filenames. [Media-region detection](media-regions.md)
now selects CD Europe for this header before requesting missing firmware.

In 0.5.13, Sega CD core logs include `InfiniPlay CD machine`: the actual console
region, video standard, version register, loader BIOS-slot region tag and BIOS CRC32.
The report's firmware inventory includes SHA-1 and CRC32 of the private file.
Compare the two CRCs before attributing a boot-time region error to the selected
file. Requested options alone do not establish which machine/BIOS actually ran.
A failed `.local` hostname lookup is a name-resolution failure; keep-alive traffic
cannot restore a hostname the network resolver cannot currently resolve.

Startup diagnostics begin in the Application before Activity construction. The play screen shows status and the standard debug action before validating media/firmware or loading native code. Invalid library records, mismatched engines and missing firmware stay visible as startup errors. If the emulator process exits without a normal Activity return, the library shows a startup-failure notice with debug export instead of silently returning to browsing. These paths require handset verification for process-start failures.

The isolated session process now uses `:play_session` rather than the former `:emulator` identity. The user confirmed that startup worked after this change on 2026-12-05, following repeated ten-second launches canceled before any emulator Application startup. The exported reports do not establish the Android-side cause. Process attachment is logged before Application.onCreate and Activity construction.

Loading windows wait 250 ms before appearing to avoid flashes during fast preparation/startup steps. Step text and byte progress update immediately; repeated updates retain the original deadline, and completion or Activity pause cancels a pending window. The inline session preparation status and debug action remain available immediately.

Startup reports distinguish process attachment from core initialization. Ten-second Android cancellations without a session attachment can use a single guarded compatibility retry in the existing Play process. Acknowledged startups and reported Java/native crashes or ANRs are excluded. Debug APK launcher ordering keeps ordinary InfiniPlay preferred over the separate InfiniPlay Debug entry.

The 2026-12-05 handset report records the compatibility retry followed by successful PC Engine CD startup, confirmed by the user. A subsequent MP3 Favorite attempt correctly selected conversion but rejected the app-private output because its trusted base used an Android path alias; the host now canonicalizes that base before constructing the session output, without relaxing the converter’s symlink checks.
