# Browser, recents and favorites

The home screen has a top-left hamburger setup menu and Recents, Favorites and Open buttons. Recents/Favorites browse `Internal storage/infini/play/recents/<system>/` and `Internal storage/infini/play/favorites/<system>/`; their top levels list systems. System folder names are lowercase enum IDs, e.g. `nes`, `sg1000`, `mastersystem`, `megadrive`, with the established `3DO` and `3DS` labels for those consoles. Open starts at Virtual root until a location is saved. Tap **Open** while already on the Open page to save the current Folder location and complete breadcrumb/scroll trail. Returning to Open restores that named location, including across app restarts; browse back to Virtual root and tap Open again to restore the root default. A failed capture preserves the previous default and shows a retry message. The embedded InfiniSelect View hosts Folder's complete browser surface. Folder owns its file list, breadcrumbs, directory navigation, gestures, file menus and thumbnails in its own process; Play and InfiniSelect do not render or maintain a second file viewer.

Selecting a game immediately stages necessary core working content and starts playback after missing firmware/core prompts. Extensions and bounded cartridge signatures detect known systems. Ambiguous files request a console once, retained in link metadata; there is no persistent system chooser. ACTION_VIEW and single-file ACTION_SEND use the same .iflink resolution, import/deduplication, recent-link and launch pipeline. Core choices persist per item, with system-wide defaults for new items.

During selection resolution, content staging and launch, a full-window loading
scrim blocks taps on the embedded Folder surface and the launcher controls.
It uses 50% black in Android dark mode or 50% white in light mode, with a large
animated spinner and Opening/Preparing/Starting text. A separate modal window
covers Folder's topmost SurfaceView. The emulator keeps the indicator visible
until its first rendered frame. The launch gate also rejects repeat callbacks
and queued View/Share launches wait until the current launch returns.
System/core/firmware prompts remain interactive without the loading scrim;
other game selections remain blocked until that launch completes or is cancelled.
Errors and cancellation release the gate. Rotation refreshes the overlay's colors;
backgrounding hides it and resuming restores it if work is still running.

The old private library is seeded into shared recent links on first collection setup; game IDs, working copies and saves are kept.

Opened sources get version-1 `.iflink` files in their system's recent directory. Repeated opens reuse the same source link and update its modification time. Recent links target the opened source; Favorite links target its complete on-device copy. Neither uses an expiring access relay or stores ROM bytes inside the link. Existing user-named links are reused too. Long-press any game file or game shortcut for **Open in emulator**, including ISO images and ZIP archives. This returns the whole selected file to Play's normal source-resolution, system/core selection, recent-link, firmware and launch pipeline. A normal tap on a browsable container still enters it in Folder. The long-press menu also offers Add to favorites, or Remove favorite on the Favorites page. InfiniPlay supplies these actions through the reusable InfiniSelect `fileActions`/`onFileAction` hooks; Folder renders the menu and the gateway returns the action ID. The floating game picker receives the same Open in emulator and Add to favorites actions. The firmware picker offers **Use as firmware**, so a BIOS ZIP or disk-image filename can be selected as a whole file without entering it. Firmware selection continues through size/archive validation; it never launches as a game. Adding a Favorite copies its complete media set to the device before publishing its link; it does not launch the game. Removing a Favorite removes its link and preserves the copied media. Removing a favorite deletes only its link. Cyclic, oversized or over-deep links fail visibly.

InfiniPlay declares no shared-storage or all-files permissions and shows no storage permission prompt. InfiniSelect embeds Folder and requests collection writes from it, which uses its existing access. No Folder tree grant is required. The verified caller package scopes writes to infini/play. If Folder is absent, Android file selection/granted SAF sources remain available and collections are app-private; they switch to shared storage when Folder is available. An old installed Folder must be upgraded to support this API.

The breadcrumb trail and list/icon toggle are Folder's actual toolbar, shared with its floating selector. Setup asks Folder to hide/show the toolbar. Android Back forwards to Folder when a parent is available. Folder handles clickable ancestors, source changes, archives, link resolution, pull-to-refresh and pinch sizing. In-app embedding requires updated Folder on Android 11+; otherwise the gateway offers ordinary InfiniSelect/Android selection. No substitute directory UI is constructed.

Tests cover system dispatch and durable link deduplication. Touch UI, directory relay/paging and selected-file grants, incoming grants and firmware-assisted immediate launch need device validation.

Future caller actions can look up extended metadata, box art or thumbnails through the same hook. No online metadata/artwork service is implemented in this change.

InfiniPlay 0.2.4 pins InfiniSelect 0.2.1. Its embedded callback crosses the app
boundary as Android's plain ResultReceiver, preventing Folder from trying to
load a private InfiniPlay callback class during Bundle unmarshalling. Protocol
version 1 and Folder-owned browsing remain unchanged.

In 0.2.5, Recents and Favorites set InfiniSelect's `lockToDirectory` option for
their collection directories. Folder keeps breadcrumbs, Back and restored
surface state inside that navigation root, including load-error recovery. Open
clears the lock and starts at Virtual root. The gateway places the embedded
surface above the host window for real touch input, and Folder removes its
floating-frame elevation/insets when embedded.

Version 0.2.6 uses the general .iflink model from InfiniSelect 0.2.3. Links can
point to directories, network resources and arbitrary absolute URIs. Folder
resolves targets before routing them, wherever the shortcut is stored. A regular
game target can still return its original .iflink to preserve system hints. A
directory link delivered directly to Play opens the Folder-owned browser at
that directory. Directory targets do not enter Play's game Favorites workflow.
URI handlers and all browsing remain Folder responsibilities.

Version 0.2.7 pins InfiniSelect 0.2.4 so .iflink targets with legacy raw spaces
or other Android resource path characters survive parsing and JSON round trips.
Folder 0.1.12 emits correctly encoded SFTP URIs for newly listed files. Display
filenames keep their spaces; URI serialization and resource access stay distinct.

Version 0.2.8 adds these explicit whole-file actions using the existing selector
contract; it does not change Folder or introduce a second file browser. ZIPs
remain intact when staged. The selected core must support their contents:
Geolith still requires `.neo` Neo Geo cartridges, and this change does not add
MAME/FinalBurn ZIP ROM-set emulation.


InfiniSelect 0.2.5 restores an embedded session when Play refreshes the browser
on returning to the foreground after a game. If the Folder Binder died while
the emulator was in front, the gateway leaves its fallback available and
reconnects on refresh. A failed refresh gets one reconnect attempt before Play
shows an error.

Version 0.5.9 pins gateway visibility handling: hiding/stopping the host closes
its remote session and removes the embedded accessibility hierarchy. Becoming
visible reconnects and restores Folder's opaque navigation snapshot. Renderer
death can also trigger foreground reconnection. This addresses a report showing
Android terminating cached Play for excessive Binder traffic. Connection and
visibility events are recorded in own-UID diagnostics; device acceptance remains
required. Folder remains the complete renderer; Play adds no replacement browser.

All external media and each CUE/TOC/CCD/M3U companion resolve and read through InfiniSelect; cores receive app-private prepared files only. Archive traversal remains Folder-owned. Recents retain the opened source/archive identity and original filename. Offline Favorites target the complete on-device copy, retaining the archive as a whole when an archive was selected. Old links resolve fresh source metadata before import. Engine choices persist per authoritative source in Play-owned `item-cores.json` across Recents/Favorites and can be changed with the file menu’s **Change emulation engine…** action; system defaults apply to items without a saved choice. Saves remain separated by core.

CD import/preparation updates the modal indicator for source/companion resolution, archive-directory and descriptor reads, each data-file copy, NRG/TOC/CloneCD normalization and disc finalization. Known-length copies show a per-file byte total and percentage; stages without a measurable total use an indeterminate indicator. Updates are throttled during copying.

Offline Favorites are copied to `Internal storage/infini/play/media/favorites/<id>/` through InfiniSelect’s caller-scoped media publication API and InfiniFolder. Every CUE/TOC/CCD/M3U reference is resolved through InfiniSelect and copied before the favorite link is created. Archives are copied whole for Favorites; the normal game-import archive traversal remains Folder-owned. If Folder is absent, the same gateway uses Play-private storage; no shared-storage permission or direct external filesystem backend is added. A matching current Folder build is required for shared publication.

For a supported single-BIN Mode-1/CDDA disc descriptor, adding a Favorite offers **FLAC ZIP**, **MP3 ZIP**, or **Keep original**. The ZIP contains ISO data, one encoded audio file per track and a rewritten CUE with rebased indices. FLAC preserves audio samples; MP3 is lossy (320 kbit/s) with encoder-delay/padding metadata. Unsupported layouts, including Mode-2 data that cannot safely become ISO, retain the original set. Source media is never rewritten. Removing a favorite only removes its link; copied media remains manageable in Folder. Engine choices are keyed by original source identity, including its offline-copy alias.

Conversion choices are hidden for layouts already known to be unsupported. If validation or encoding discovers an incompatibility during conversion, Play shows a notification and publishes the complete original set instead; cancellation still cancels the operation. Failed conversion scratch is removed before that fallback.

Favorites and Recents select whole archives as emulator media when tapped. Open retains archive navigation. A per-item engine override can be changed from the file action menu; it is consumed when a session starts. After 120 rendered frames the session records the last successful core and system, shared across original and offline Favorite identities. Failed attempts do not replace this record. Collection links refresh their system artwork metadata after success while preserving custom embedded icons. The 3DO and 3DS collection directories are `3DO` and `3DS`; legacy `threedo`, `threeds`, `threedx`, and lowercase `3ds` profiles migrate without overwriting existing links.

Recent/Favorite shortcut documents requested by Play return directly from the embedded selector before Folder resolves or navigates their target. Play resolves the durable target through InfiniSelect and uses its normal Open launch pipeline. Directory links explicitly handled by Play restore Open archive-browsing policy. CD VFS registration belongs to its session: late teardown of an earlier session cannot clear the newer session’s mappings.

Favorites inspect CD descriptors and source lengths before copying payloads, including archive entries resolved by InfiniSelect. Eligible monolithic BIN sets offer Copy as MP3 ZIP, Copy as FLAC ZIP, or Keep original. Conversion reads bounded positional track ranges through InfiniSelect and reports Reading track N of T followed by Encoding track N of T (or Extracting ISO track N of T), then packaging and publication. Only one unencoded raw track is staged at a time. Source handles remain open across tracks so InfiniSelect can reuse its archive-entry range cache; all are closed after conversion or failure. Original archives are copied intact only after Keep original is selected or conversion falls back; unsupported sets do not offer conversion.

Conversion eligibility follows the descriptor track layout and source extents, not a `.bin` filename: raw mixed-track images named `.iso` are supported, while ordinary data-only ISO images still have no audio conversion. Re-adding a CD Favorite inspects the source again so a previously saved original copy does not suppress the format choice. If the original source is unavailable, the existing offline media may supply this inspection.

Favorites preparation, copying and conversion expose Cancel in the progress window. Cancellation interrupts track reads/encoding and ZIP creation, closes source handles, and removes every private scratch root and the operation’s UUID destination through InfiniSelect. A synchronous Folder publication may finish its current file before rollback removes the session. The final successful link/settings commit is noncancelable. Existing favorites and source media are preserved. Folder must support the caller-scoped `discard-media` contract; cleanup failures remain visible.

Progress windows show the selected media filename without its final extension above the current step, track counter and per-track byte progress. The counter includes all data and audio tracks, for example Reading track 3 of 43 and Encoding track 3 of 43.

Favorite transfer/conversion now runs in Play’s foreground data-sync service. An inline, nonmodal status card leaves browsing and game launch available, preserves filename/step/count/byte progress and offers Cancel. Data tracks are read and extracted before audio. Launch enables once all data outputs and the complete CUE timeline are ready; “Audio may be missing until the audio files are ready” sits beneath it. Audio publishes atomically; the shared playback queue returns silence for missing audio and begins serving decoded samples after each file completes. The service survives navigating into the isolated emulator Activity. Playback media remains in the normal private game cache after successful publication; cancellation/failure removes the job’s newly created media and restores its previous game record. Original-copy jobs enable Launch after their complete media set publishes. Android controls notification visibility and data-sync service time limits. Service/notification/navigation acceptance still requires handset testing.

Open, Recents and Favorites use InfiniSelect positional access for seekable shortcuts, disc descriptors and disc data. Play reuses a prepared layout for each physical source of a disc, including its offline Favorite, and records Recents after the core runs.

The Recents long-press menu includes **Remove from Recents**. This removes the
selected history link through InfiniSelect. Games can be reopened from their
source or Favorites.

Play disables InfiniMedia queue actions through the embedded-browser public
mediaQueueEnabled option. The updated Folder host applies this menu preference.

Open location persistence uses InfiniSelect’s named opaque navigation snapshots. Play stores no reconstructed path or breadcrumb list; Folder supplies and validates the complete trail through its existing embedded close/reconnect contract.
