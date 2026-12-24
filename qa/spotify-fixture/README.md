# Synthetic QA Spotify session fixture (emulator only)

This is **not Spotify**. The harmless fixture uses Spotify TV's expected Android package ID solely to test the production allowlist without a real subscription or user data. Install only on a fresh disposable emulator with no actual Spotify installed. Never distribute, publish, replace or uninstall any real app with this fixture. It generates no audio and has no network permission.

Compile the provided source against Android SDK 35, package with `aapt2`, `d8`, zipalign and a throwaway debug signing key. Launch:

`adb shell am start -n com.spotify.tv.android/.FixtureActivity`

Use launcher entrypoint (explicit start Universal TV, or HOME if set by QA) without closing fixture Activity; it creates an actual framework MediaSession. Default starts in synthetic playing state. Optional extras `--ez paused true` or `--ez restricted true` test initial paused state or missing previous/next/pause capabilities. Relaunch after force-stopping fixture to apply extras.

Test sequence:
1. Without widget enabled or notification access granted, no title appears; UI displays opt-in. Confirm system access screen only after selecting Permission, user grants explicitly on test emulator.
2. With enabled launcher in foreground, synthetic title and artist appear, controls reflect capabilities.
3. D-pad select pause, next, prev, play; after each real callback inspect `adb shell run-as com.spotify.tv.android cat shared_prefs/qa.xml` or observe updated native widget. Callback writes only synthetic command and state. No ADB input substitutes for actual launcher action.
4. Force-stop fixture, launcher reports no session; revoke permission through system settings, title gone; disable widget, no metadata polling.
5. For unrelated session filtering, build same fixture under a different package ID (manifest only, source package can stay unchanged if activity uses fully qualified class name). Test no metadata or controls of unrelated session displayed.
6. Verify system permission never requested automatically, widget controls never issue global media keys, non-foreground/disabled states clear cached metadata.

Real Spotify and actual TV/OEM NotificationListener support remain unverified.
