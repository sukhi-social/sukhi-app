# sukhi (Kotlin / Jetpack Compose)

A native rewrite of the sukhi.social shell. The screens are drawn with Compose from the
Mastodon-compatible API (`https://sukhi.social/api/v1`), so scrolling, fling and rendering are
Android's own. Independent of the Blitz-based shell on the other branches.

- Login: Mastodon OAuth in the system browser; the app registers itself once, redirect
  `social.sukhi.shell://callback`.
- Screens: today, home, rooms (conversations), notifications, thread, compose.
- Same application id (`social.sukhi.shell`) as the Blitz shell, so it installs over it.

Build: `./gradlew :app:assembleDebug` (JDK 17+, Android SDK 34; set `sdk.dir` in `local.properties`).
