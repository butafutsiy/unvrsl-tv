# Unified widget glass and news providers

All Dashboard cards now share the same adaptive material. Calendar and Media
no longer add a second opaque tint. Settings use one consistent local vector
icon column, including the Dock title toggle, wallpaper choices and info rows.

News sources are selectable with the remote:
**Launcher settings → Widgets → News → Source**. Left/right cycle Habr, Lenta,
DTF and vc.ru. Each source retains at most six headlines and one selected
feed's article artwork. News uses the publisher's own HTTPS RSS; no article
HTML is persisted, no login or scraping is required, and no placeholder
headlines or artwork are fabricated. Missing/unavailable previews fall back
to text. Source selection is fixed above the dynamically refreshed headlines.

The first article's optional preview is decoded off-thread to 192×108, only
from a verified publisher CDN (no redirect, credentials, third-party URL).
One atomic private cache file stores the exact feed/article/image key and
20,736 ARGB pixels; shared preferences hold bounded per-source metadata only.
No cumulative image downloads or history. Changes to source discard mismatched
art. Preview/hidden widgets do not request article images; UI receives pixels
once per changed key.

Verified public feeds and first preview URLs (Dec 28):
- https://habr.com/ru/rss/news/?fl=ru — 6 parsed, 5 preview URLs
- https://lenta.ru/rss/news — 6 parsed, 4 preview URLs
- https://dtf.ru/rss — 6 parsed, 6 preview URLs
- https://vc.ru/rss — 6 parsed, 6 preview URLs

All four initial publisher image requests returned HTTP 200 (JPEG/PNG). These
are availability observations, not a guarantee of future access on a TV.

Tests (Java 17+):
- Existing DashboardPolicyTest (with source cycling and URL allowlist cases).
- DashboardNewsDataTest: production parser, synthetic RSS incl. escaped/CDATA
  and nested descriptions, enclosure, no/invalid/wrong-source URLs, max6,
  duplicate rejection. Uses Maven org.json:json:20240303 and kxml2:kxml2:2.3.0
  (group `net.sf.kxml`; SHA256
  `f264dd9f79a1fde10ce5ecc53221eff24be4c9331c830b7d52f2f08a7b633de2`).
  Optional arguments are four locally captured real official RSS files in
  Habr/Lenta/DTF/vc.ru order. No real article copy is committed.
- `python3 scripts/NewsVisualContractTest.py` checks source contracts.
- `qa/glass_news_checks.py:check_glass_and_news(globals())` is a helper for
  native release QA on a disposable Android emulator at 720p/1080p. It compares
  material on equivalent note/calendar slots with robust pixel sampling,
  verifies menu icon strokes and source switching by D-pad, and exercises
  a visibly synthetic cached vc.ru preview without network dependence.
  It does not imply real-device testing or live provider image access on the
  actual TCL. Run after normal migration/smoke tests and before final logs.
