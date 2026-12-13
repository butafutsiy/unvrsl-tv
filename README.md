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
