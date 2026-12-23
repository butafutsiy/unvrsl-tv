# Alpha 45 • Atelier (candidate)
Visual surface ported from UNVRSL’s Android tvOS-based preview at 11380c5ccd5588ca787b22ab9c5f0e93339d44c4, not the Apple operating system. MainActivity remains the same HOME activity. The old surface and the independent Recovery entry are retained. The candidate branch cannot publish an OTA update.

**Local data:** Notes, task lists, city, saved forecast, chosen currencies and cached rates use the original active Alpha HubData profile. Pinning uses the existing Alpha library; app launches use Alpha Smart VPN and recent history policy. No data migration writes on first open.

**Rollback:** Settings → System → Classic interface (or Recovery → Классический экран · без сброса). Recovery → Включить новый экран Atelier re-enables it. Neither choice clears notes, weather settings or profiles. Advanced launcher settings and input selection open the existing native Alpha tools. Remote/input/volume behavior on physical sets still requires a TV test.
