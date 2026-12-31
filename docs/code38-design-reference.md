# UNVRSL TV 3.9.0 (code38) design references and checks

Design route: UNVRSL DESIGN (native TV, remote focus and constrained graphics first), existing Slint/Rust/Java and shared code37 optical shader retained.

References reviewed for ideas, not used as source/assets/dependencies:
- Slint [native weather demo](https://github.com/slint-ui/slint/tree/master/demos/weather-demo) ([demo](https://slint.dev/demos/weather-demo/)): composables and forecast layout for real weather.
- Apple [Widgets HIG](https://developer.apple.com/design/human-interface-guidelines/widgets) and [WWDC widget principles](https://developer.apple.com/videos/play/wwdc2020/10103/): the size determines content density, not merely font scale.
- [Breezy Weather](https://github.com/breezy-weather/breezy-weather): hierarchy between current temperature and forecast.
- [Lawnchair](https://github.com/LawnchairLauncher/lawnchair): widget editing and app search/favorites concepts; intentionally adapted to remote input rather than copying Android mobile UI.
- [Gridstack](https://github.com/gridstack/gridstack.js): collision/resize and reversible grid-edit interactions; no web runtime or JavaScript dependency.
- [Arc Launcher](https://github.com/meddouribadis/arclauncher): TV D-pad interaction patterns.
- Android [app widget samples](https://github.com/android/platform-samples/tree/main/samples/user-interface/appwidgets): responsive layout concepts only; no Glance dependency.

Design choices: adaptive content using real cached provider data with explicit format overrides, direct remote editing and named immutable snapshots, visual pickers with actual global preview, category/search projection that doesn't mutate persisted order, limited interruptible motion and no added rendering framework. Screenshots, signed upgrade, remote workflows, and source tests are required before any OTA.
