#[cfg(any(target_os = "android", test))]
mod grid;

#[cfg(target_os = "android")]
mod android;

#[cfg(test)]
mod corners;

#[cfg(any(target_os = "android", test))]
mod window;

#[cfg(any(target_os = "android", test))]
mod visibility;

#[cfg(any(target_os = "android", test))]
mod widget_geometry;

#[cfg(any(target_os = "android", test))]
mod phone_catalogue;

#[cfg(any(target_os = "android", test))]
mod app_library;
