<img src="./ic_launcher.svg" width="48" alt="Theme Store icon"> Theme Store
=========
Theme Store by crDroid Team brings fonts, emoji, clocks and system styles together in one place,
built with Material 3 Expressive.

Most styles come from the [crDroid Theme Repository][1], so new ones arrive without a system
update. Each can be installed right away, or downloaded first and installed later without a
connection.

Features
---------
- **Fonts** from the system, your own `.ttf` or `.otf` file, or 1,800+ free fonts from
  Google Fonts, previewed in full before installing
- **Emoji** styles from the repository or your own emoji font, with a reset for apps that ship
  their own emoji
- **Lock screen clocks** with font, color, size, height, opacity and AOD animation options
- **Icon packs** for quick settings, the status bar and Settings
- **Status bar icons**: signal and Wi-Fi icon styles and battery icon themes
- **Charging animations** shown when the device is plugged in
- **Back gesture arrows** shown while swiping back
- **Fingerprint icons and animations** for in-display fingerprint sensors, with a preview of
  every animation that plays once it's downloaded

Style pickers show what's applied, what's installed and what's available online, and an
installed style can be removed by touching and holding it.

Building
---------
Theme Store is built as part of crDroid with `Android.bp`. It is a privileged system app
(`com.crdroid.themestore`), signed with the platform key, and is opened from crDroid Settings.
It installs styles as runtime resource overlays and needs crDroid's framework support to apply
them.

To add content, see the [crDroid Theme Repository][1].

License
---------
This work is licensed under the Apache 2.0 License.

[1]: https://github.com/crdroidandroid/android_vendor_themes
