# UNVRSL TV

UNVRSL TV 3.2.0 candidate is a **modified fork of altvOS 0.4.0** for Android TV (API 26+). The original native Rust/Slint launcher and UI belong to the upstream contributors. [altvOS](https://github.com/glukhsergey/altvOS) by glukhsergey and contributors, pinned at [82fa26608c78eb4310a859229f3d7a7054543474](https://github.com/glukhsergey/altvOS/tree/82fa26608c78eb4310a859229f3d7a7054543474), remains the basis. This is not Apple tvOS and is not affiliated with Apple, Google, or upstream.

- **Changes:** app label, wordmark, Android identity, independent signed OTA, a compact favorite Dock and full app catalogue, optional central clock and local dashboard widgets, simplified Control Center and settings, and opt-in same-LAN phone companion. The native Rust/Slint/Skia renderer, original material and interaction system remain the upstream foundation.
- **Package:** `com.unvrsl.tv.universal`; version code 25. Install and confirm updates in Android. The altvOS 3.0.0 fork settings remain on-device; legacy Universal TV 2.x preferences remain separate and are not interpreted.
- **Requirements:** Android 8.0+; ARMv7, ARM64, x86 or x86_64. Device/firmware and graphics compatibility may vary.
- **Download:** [UNVRSL release page](https://github.com/butafutsiy/unvrsl-tv/releases). The prior launchers and upstream releases remain independent.

## Source and build

The complete corresponding fork source, Cargo.lock, vendored Slint changes and their license notices are in this repository. For each binary distribution, use the matching Git commit/tag attached to its immutable release; no binary is published without matching source. Upstream documentation is preserved in [English](docs/UPSTREAM-README.md) and [Russian](docs/UPSTREAM-README.ru.md). The upstream image assets remain unchanged except for the separate new launcher wordmark banner.

Install JDK 17, Gradle 8.11.1, Android SDK 35, build-tools 35.0.0, NDK 27.3.13750724, stable Rust and cargo-ndk 4.1.2. Add Rust targets `aarch64-linux-android armv7-linux-androideabi i686-linux-android x86_64-linux-android`. Then run `gradle --no-daemon -PallApks=true :app:assembleRelease` to build unsigned APKs from source. Candidate CI records the toolchain versions and verifies the native architectures, then signs on a separate runner. The permanent release key is never distributed.

## License and attribution

GNU General Public License v3.0, see [LICENSE](LICENSE). No warranty. Retain the original copyright and notices. Vendored Slint source and notices are under `vendor/*/LICENSES/`; Slint is used under the GPL option. The new banner uses Noto Sans outlines (SIL Open Font License 1.1; no font file is redistributed). The phone QR encoder is Project Nayuki QR Code generator (MIT; notice in app/src/main/assets/licenses/QR-Code-generator-MIT.txt). Third-party dependencies and their versions are listed in Cargo.lock. Source distributions preserve upstream authorship and do not claim new authorship over the original project.

## Local services

Optional phone companion requires explicit TV approval and a trusted private Wi-Fi/Ethernet LAN. It uses local unencrypted HTTP, short-lived memory-only tokens and user-controlled revocation; no cloud endpoint or Android-wide input injection. Notes stay on the TV. Weather (manual city, Open-Meteo) and rates (CBR XML / attributed CBR mirror, Kraken public ticker) are read-only cached public data; news shows linked Habr RSS headlines. No fabricated data. Open-Meteo free endpoint is intended for non-commercial usage; review the provider terms for broader commercial deployment.

[Русский](README.ru.md)
