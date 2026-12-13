# UNVRSL TV 2.0 — Clean Engine

New native Java foundation, based on the MIT-licensed [CleanYourTV launcher](https://github.com/Gathin23/cleanyourtv/tree/1c3254d68d3f0e530de8d31e0076d179cd578ab9/launcher), pinned at `1c3254d68d3f0e530de8d31e0076d179cd578ab9`. Copyright (c) 2026 Gathin. The import preserves the upstream LICENSE and font/icon notices.

The original UNVRSL TV 1.x remains on `liquid-experience`. This branch is deliberately independent of its Glass Home implementation. Only the launcher source and build files are imported; no debloat scripts or automated system launcher disabling.

## Alpha 1
- Original native app catalog, dock/grid, D-pad focus, settings and performance engine.
- UNVRSL TV identity; separate application ID `com.unvrsl.tv.next` to avoid signing/package conflicts with earlier versions.
- Native settings entry and glass dock enabled by default.
- Android 8+; shrunk release build, unit tests, lint and APK signature verification in CI.

## Next stages (not implemented in alpha 1)
1. Full-screen vertical lower page for weather, notes, currencies and quick controls.
2. Cinema, Studio Left/Right, Compact, Ambient and OLED; independently configurable widget positions.
3. Shared adaptive glass, local photo picker, configurable clock fonts and wallpaper depth.
4. Authenticated phone control and optional data providers, separated from cold-start path.
5. Stable signing key, migration, and real-device navigation/performance testing.

The alpha APK is debug-signed; do not assume future CI builds can update it in place. Keep stock Home available until the new launcher is verified. No stock launcher is disabled by this workflow.

## Alpha 2: lower page and local panel profiles
Native two-page navigation, using the existing home activity. Down from the single-row dock (or last grid row) opens a separate lower page; Up from its first row and Back return to the same focused app. Weather, notes, currencies can be enabled independently per local panel profile. Notes persist offline. Weather requires a configured city, FX requires explicit enablement, and both refresh only when the page is opened; previous successful values remain cached. No BUSIK code, images or fonts are copied. The ideas of independent scene/clock parameters, profiles and control panel were independently implemented after inspecting the supplied APK. Full home-scene customization and authenticated phone remote are still future work.

## Alpha 3 — Free My TV-inspired improvements
Based on inspection of https://github.com/simbasjungles/free-my-tv (MIT): preserve a cached lower page, add hourly and five-day forecast with sunrise/sunset in a single weather request, and an allowlisted JSON export/import through Android's document picker. No upstream code copied. Export excludes notes, city, cache, secrets and device-specific remote mappings. Source providers run only on opening the lower page. No self-ADB, stock launcher disabling, or automatic firmware modifications. Other ideas (adaptive sunset theme, idle OLED protection, watch history, per-remote mapping) remain planned.

## Alpha 4
Independent native clock presentation: classic plus Cinema, Studio Left/Right, Compact, Ambient and OLED clock presets, six system font families, clock size/alignment and lower-page glass strength. OLED preset shifts clock pixels while visible; this is not comprehensive panel burn-in protection. Existing grid and app focus remain unchanged. Fixed profile flag/cache key collisions and kept the wallpaper stationary during the page transition. Studio presets currently vary clock placement, not full widget layouts. Full scene editor, adaptive wallpaper blur, phone control and real-device visual testing remain outstanding.

## Alpha 5 — independent widget placement
Each active profile assigns each widget to one zone: automatic preset, left, right, beneath clock, lower page, or hidden. Default remains lower page. Three styles: bare, translucent and solid. Weather and FX remain opt-in; refresh on lower-page entry includes home widgets; cached information is observed by the home scene without polling. Widget content can be edited in settings even when its card is not in the lower page. The native app grid remains unchanged. Export includes scene and placement settings, not notes, location, cache or credentials. OLED shift applies only to the clock box, not the page translation. Full real-device layout verification and phone remote remain outstanding.

## Alpha 6 — adaptive wallpaper glass
A 64×36 center-cropped, box-blurred texture is prepared once per decoded wallpaper and sampled by screen position in the dock and glass widgets. No per-frame blur or external graphics dependency. Native document picker imports JPEG/PNG or other Android-decodable images into app-private storage (bounded file size and decoded resolution); imported wallpapers join the existing picker. Existing sky background uses a translucent fallback. This is lightweight frosted glass, not optical refraction or a foreground segmentation engine. No physical TV test yet.

### Layout baseline agreed for UNVRSL TV
Default Cinema; large central clock, full-width wallpaper, compact horizontal glass dock. Weather, notes and exchange rates default to the completely hidden lower page. Down from the dock enters it, Up/Back returns. Main network/input pills and redundant focused-app title are off by default; the native settings shortcut stays available. Studio Left/Right and Compact can place each widget independently on the home screen with bare/glass/solid styles. This is a layout specification and source-level adjustment, not a physical-TV rendering verification. Depth masks and phone pairing remain unimplemented.

## Alpha 7
Optional conservative landscape skyline clock occlusion (Cinema only), prepared from a small thumbnail once per wallpaper, disabled for ambiguous photos and excessive coverage. No general AI segmentation. Tests cover flat and clear horizon images.

## Alpha 8 — phone remote
User-started local HTTP browser remote, private IPv4 Wi-Fi/Ethernet interface, random 128-bit session token in URL fragment, bounded request parser, exact Host/Origin checks and 30-minute expiry. Stops on leaving Home. Only launcher D-pad/OK/Back/Home/lower page commands, no accessibility injection or global volume/keyboard/APK installation. Use only a trusted LAN: HTTP is unencrypted. No automatic server at startup. Manual link pairing, not QR yet. Device integration test remains outstanding.

## Alpha 9 — authenticated mobile design editor
The optional LAN session now serves a separate mobile HTML asset with a native remote and editable scene, font, clock size/position, glass intensity, depth, active profile, widget zones/styles, city, notes and FX opt-in. The TV updates the current scene without rebuilding its app catalog. A schematic preview is not a screen mirror. Each POST is same-origin and authenticated, bounded to 8192 bytes and validated against explicit choices; only the currently active local session is accepted. No global input or background access. HTTP remains unencrypted; use a trusted network only. Physical-TV and phone browser tests remain required.

## Alpha 10 — QR pairing and reproducible build
The pairing dialog shows a locally generated QR for the existing session URL. The dock caches glass strength and updates it only when settings change. CI checks out the exact requested commit (no branch-head races), saves its own dependency cache, retries temporary Maven network errors, verifies APK signatures and records SHA-256. Persistent signing is optional and requires all four repository Actions secrets: UNVRSL_KEYSTORE_B64, UNVRSL_STORE_PASSWORD, UNVRSL_KEY_ALIAS, UNVRSL_KEY_PASSWORD. No private key is in source. Without secrets, the artifact is explicitly labeled TEST; a SIGNED APK may require uninstalling an earlier test APK because Android signatures must match. Back up appearance first and keep the original TV Home available. No key is created or uploaded automatically.

## Alpha 11 — stability and VPN access
Lower page shows actual Android network and VPN transport status, and allows choosing an installed launchable app as a VPN client (including non-TV apps). Opens the selected client or Android VPN settings; never claims to toggle arbitrary third-party VPNs. Restores the actual previously focused tile when possible, and deduplicates concurrent widget refreshes. Phone requests use route-specific payload bounds and exact origin checks; stale profile saves are rejected. The original factory launcher is not disabled. Tests cover request paths, bounds and origin policy. Physical device verification remains necessary.

## Alpha 12 — foreground refresh and OLED cleanup
Visible home widgets refresh after a 20-second foreground delay and then check freshness every minute; weather/FX retain their existing cache TTL and opt-in. The lower page updates the current data text without recreating the focusable layout on network completion. Requests are deduplicated and failures throttled for one minute. Opening transition ignores repeated remote input until settled. OLED uses a black background and dimmer clock/date, plus existing clock pixel shift; app banners are unchanged and burn-in prevention is not guaranteed. The phone session can be explicitly terminated or rotated from its pairing button. Network refresh stops scheduling when Home is paused; an already-running bounded request may finish into cache. Physical TV test remains required.

## Alpha 13 — unified menu styling and remote shortcuts
Settings are grouped by appearance, dock, wallpaper, performance and system controls. Neutral blue-gray focus surfaces and native dialog theme replace the upstream green selection color. Additional physical remote keys can be captured in settings and assigned to the lower page, library, VPN panel, settings or a launchable app; only while Home is focused, no extra accessibility grant. Standard navigation and safety keys are excluded. Firmware-intercepted keys cannot be remapped. Actual television testing remains required.

## Alpha 14 — recent apps
Optional local launch history, capped at 20, showing up to eight installed launchable apps. Records dock, library and user shortcut launches. Clear or disable at any time. No usage-access permission or external app monitoring. Not playback history or a task manager. Inspired by inspected Free My TV Recent and CleanMyTV Recent implementations.

## Alpha 15 — scheduled appearance
Optional fixed-time or sunrise/sunset switching chooses Ambient/OLED at night without overwriting the manual daytime layout. Sunrise/sunset uses the original offline WallpaperMood/Sun engine and configured coordinates, with documented 07:00/18:30 fallback when unavailable. The phone editor and backup continue to use the base daytime layout. Source inspiration: inspected CleanMyTV DayNight. Schedule itself is not in the backup yet. Physical TV test remains required.

## Alpha 16 — recovery and Watch Next
Separate UNVRSL Recovery launcher entry with explicit confirmation; reset only appearance, schedule and widget placement, preserve notes, photos and app ordering. Safe preset disables wallpaper, scene depth and animation, and hides widgets. System launcher and Android settings are untouched. Optional read-only Android TV Watch Next uses READ_TV_LISTINGS only when granted; bounded list, maximum two entries per app, skip watchlist and hidden entries. A deep link is reconstructed within the originating app, without arbitrary extras or grants; fallback opens the app with notice. No access to private streaming history or Plex credentials. Backup now includes day/night schedule. Device testing remains required.

## Alpha 17 — local phone transfers
Authenticated same-origin QR session adds bounded raw-body uploads (images 32 MiB, APK 128 MiB), streaming to private cache, 90-second deadline, session cancellation, image decode/resize and APK metadata validation. One pending image and APK, each replaces the previous pending file of its type; no arbitrary filename or shared storage. TV-side Files from phone menu explicitly applies wallpaper or opens Android package installer with a read-only FileProvider grant. Unknown-source permission must be granted by the user; no silent install. Applying wallpaper recreates Home and ends the session. Device testing remains required. HTTP is for a trusted LAN only.

## Alpha 18 — built-in looks and manual depth
Six lightweight look presets change scene, font, clock scale, glass and app tile style while retaining wallpaper, widget content and app order. Applying a preset turns off the schedule; independent icon style uses the upstream uniform-tile renderer, not external icon packs. Manual five-point skyline editor previews the selected configured wallpaper, stores a line per local file identity, and interpolates it for Cinema clock clipping. Automatic clipping safeguards remain; manual curves are local, not exported, and are not arbitrary object segmentation. Reset all manual lines from Appearance. Device testing remains required.

## Alpha 19 — file confirmation hardening and preview
Pending transfers are atomically moved to unique review snapshots before confirmation. Later uploads cannot replace a reviewed APK or photo. Only approved unique APKs are exposed through a narrowly scoped FileProvider; review and installer cache entries older than 24h are pruned on review. Cancel returns the reviewed file only if no newer pending file exists. Phone upload shows progress and processing status, and previews the selected local photo (not a live TV mirror). Server closes accepted sockets on session termination, rejects duplicate Content-Length, and bounds header time. Manual depth curves are cached per wallpaper and edit revision rather than parsed every draw. On-device transfer/installer and remote tests still required.

## Alpha 20 — configurable dock and personal looks
Dock card scale 70–100% changes the native tile geometry consistently in adapter and grid layout, preserving cell width and navigation. Three panel shapes and glass/solid/floating surfaces, also editable live through the phone. Tile scale remains TV-only and takes effect when the settings activity returns to Home. Cached wallpaper luminance controls dark tint and a soft sheen is applied to widget glass without per-frame blur. No optical refraction claimed. Three personal appearance snapshots use the existing validated backup format, excluding wallpaper files, notes and app history; can be restored or deleted with confirmation. Backup and recovery include Dock preferences. Physical TV geometry, interaction and visual quality still require verification.

## Alpha 21 — performance and mobile app launching
Three performance modes: normal (default), auto using Android low-RAM classification, and light. Light disables advanced animation/glow/hero art and depth, caps wallpaper decode target at 1920×1080, and skips frost/depth generation; stored style preferences remain unchanged. Recovery also selects light mode. On-demand diagnostics report process PSS, device RAM and measured onCreate-to-first-draw interval, not cold launch or frame-rate benchmarks. Authenticated phone app tab lists up to 150 installed launchable packages, excludes self, home launchers and configured hidden/library-excluded packages, and launches only a package from that inventory via its normal launcher intent. No uninstall or global remote control. The session ends when Home pauses. Device testing remains required.

## Alpha 22 — custom rates
Separate per-profile selector: 12 fiat currencies and five crypto assets. Defaults USD, EUR, CNY, TON, BTC, SOL. Fiat is RUB per unit from CBR daily XML (six-hour refresh), crypto is USD spot from Kraken public Ticker (five-minute refresh), independent caches and source/date labels in detail. Both providers fetch only when a configured visible widget needs data; disabled widget retains selections. Missing or stale data is indicated, no fabricated quotes. Mobile editor and appearance backup include currency selections. Live provider connectivity and display on actual TV need verification.

## Alpha 23 — quick VPN and phone controls
Single tap in Hub dispatches a supported direct VPN command after selecting a client. Long press opens configuration. v2rayNG uses exported Tasker receiver with Default profile; Happ Play/GitHub variants use community-documented widget broadcast only if an exported receiver is available; WireGuard uses documented up/down broadcasts with explicit tunnel name and granted CONTROL_TUNNELS permission, plus remote control enabled in client. Initial VPN setup and system consent remain in client. No root, Shizuku, dummy VPN or force-stop. Network status is Android's overall VPN transport, not proof of selected tunnel or internet routing; poll after sending, never mark connected optimistically. Phone adds VPN status/toggle and media volume. Unsupported clients retain manual setup. References: https://github.com/2dust/v2rayNG ; https://github.com/WireGuard/wireguard-android ; https://github.com/pathetixx/autovpn-trigger ; https://github.com/sogonov/anubis (Happ community API only). Actual TV/client compatibility not tested.

## Alpha 24 — mobile control centre
Organized phone design tabs (screen, dock, widgets, schedule, system, files). Added clock format, dock size/columns/tile style, automatic schedule and performance controls. Structural changes are saved with revision bump, and an explicit restart action applies them; a new QR is needed after activity recreation. Order editor reorders only the exact current movable tile set using existing atomic Order storage, preserves dock fill, and rejects stale or altered lists. On-demand current wallpaper preview is sampled JPEG only, never screen capture. Optional keep-paired mode retains the 30-minute session when another app opens, if Android keeps the process/activity alive. Outside Home only read-only status/settings, volume and supported VPN commands work; no global arrows/Home injection, no background service. On pause active transfer socket closes; on destruction/expiry all sockets close. Device testing remains required.

## Alpha 25 — mobile feedback fixes
Horizontal phone navigation explicitly focuses the next native app tile; app order reload restores focus. Phone wallpaper upload explicitly applies the decoded photo to the active wallpaper renderer, with no activity recreation; a failed live apply retains the photo in the local library. Authenticated on-demand launcher-window PixelCopy snapshot shows actual placement; no system-wide capture, no background streaming. State reports effective scheduled scene and widget positions in addition to saved settings. Phone app list loads current order automatically and offers drag or arrow reordering. Device-specific image formats, iOS browser and real TV integration still need testing.

Alpha 25 follow-up: horizontal navigation skips empty slots in the single-row dock, phone key taps queue (bounded), and browser-decodable non-JPEG/PNG/WebP photos are converted before upload. HEIC still depends on browser or Android decoder support. Actual snapshot refreshes on opening Design; the separate draft may differ before applying settings.
