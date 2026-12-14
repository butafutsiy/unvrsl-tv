# UNVRSL UI Kit – design system
## Design decisions
- Preserve the native Android Java/XML launcher and the local HTML remote. No React, Tailwind, remote CDN, external runtime or shader dependency.
- Use graphite material (#111113 / #202024 / #2d2d32), neutral near-white focus, blue accent only for interaction, green for enabled switches.
- Use 8dp spacing rhythm, 13–14dp control radius, 20–22dp cards, 26dp panels. TV and phone are intentionally scaled separately.
- Separate default, focused, pressed, selected and disabled states. D-pad navigation must not require touch or long press for basic traversal.
- Mobile controls use native form inputs; labeled switch roles, visible keyboard focus, 44px minimum navigation targets, reduced-motion and non-blur fallback.
- Preview is not an authoritative screenshot. Preserve the existing actual-TV capture action.
## Reference map
- Apple HIG Materials and Focus: layered materials and directional focus, used as design guidance only (https://developer.apple.com/design/human-interface-guidelines/materials and https://developer.apple.com/design/human-interface-guidelines/focus-and-selection/).
- Android TV design and focus system: directional navigation, distinct states, distance readability (https://developer.android.com/design/ui/tv/guides/styles/focus-system).
- shadcn/ui: grouping settings into clear panels, semantic controls and component-state patterns (https://ui.shadcn.com/docs/components).
- Uiverse: CSS control micro-interactions, implemented independently (https://uiverse.io/).
- Lucide: five selected SVG icons adapted to native Android vectors and matching mobile directional/media controls. Full upstream license retained in app/src/main/assets/licenses/lucide.txt. Other references (LiquidGlass.js, JetStream, CleanMyTV, Plume, Penpot kits) remain candidates for future review; no source or assets from them copied.
## Native widget refinements
- Forecast uses original outline vectors, section dividers, neutral panels and accessible weather descriptions. No emoji font dependency.
- Spotify uses native local media-session state, elapsed/remaining duration and vector transport controls. No extra account integration.
- Frosted surfaces preserve a stronger contrast floor on bright images and disable decorative highlights in low-power mode.
## TV refinement
- Settings: transparent inactive navigation, persistent selected category, compact 52dp content rows and separate focus state.
- Quick deck: contained neutral glass surface, labeled shortcuts (icons only at very short heights).
- Dock: restrained neutral sheen and edge, unchanged application ordering and layout geometry.
- All native effects have a low-power fallback; no per-frame blur or external dependency.
## Release checks
Android build, unit tests and release lint; mobile JS syntax validation; on-device D-pad focus traversal; 320/375/430px browser layout, light/dark mode, reduced motion; verify actual wallpaper depth and no lost settings.
No claim of usability testing or performance statistics without device measurements.

## OTA delivery policy
- Publish each completed TV update to `clean-engine-2` after updating versionCode and versionName. No separate user confirmation is needed.
- The production branch automatically publishes only a successful release build with the expected permanent signing certificate. A different APK must increase versionCode.
- The optional Depth 2.0 artwork ZIP is independently validated when present; its absence must not prevent a code/UI release. The built-in legacy pack and ZIP import remain available.
- Confirm OTA job success and the published manifest before describing an update as available on a television.

## Alpha43: native material consistency
TvGlass defines shared native panel and focus surfaces; lower control screen, quick deck, forecast and app library use the same neutral glass hierarchy. Standard alert-dialog buttons and list states inherit the TV theme. Active connectivity is green, not a blue wash. System/vendor-owned settings are outside this theme. Wallpaper-aware sampling is used when a Home root is available; standalone windows use a matching translucent graphite material. No new runtime dependencies.
