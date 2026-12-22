# sukhi (Kotlin / Jetpack Compose)

A native rewrite of the sukhi.social shell. The screens are drawn with Compose from the
Mastodon-compatible API (`https://sukhi.social/api/v1`), so scrolling, fling and rendering are
Android's own. Independent of the Blitz-based shell on the other branches.

- Login: Mastodon OAuth in the system browser; the app registers itself once, redirect
  `social.sukhi.shell://callback`.
- Screens: today, home, rooms (conversations), notifications, thread, compose.
- Same application id (`social.sukhi.shell`) as the Blitz shell, so it installs over it.

Build: `./gradlew :app:assembleDebug` (JDK 17+, Android SDK 34; set `sdk.dir` in `local.properties`).

## Install and update with Obtainium

In [Obtainium](https://github.com/ImranR98/Obtainium), add this app URL:

    https://github.com/sukhi-social/sukhi-app

Moving `release` and pushing it publishes a signed APK to GitHub Releases, and Obtainium picks it up.
A copy built with a debug key has to be uninstalled once before the released one installs.

## Branches

`compose` is the trunk. `release` only points at the commit on `compose` that is being shipped.
Work branches are `kind/topic` (lowercase, hyphens), deleted once merged:

| Name | For | Branches from |
|---|---|---|
| `feat/topic` | a new feature | `compose` |
| `fix/topic` | a bug fix | `compose` |
| `chore/topic` | build, CI, docs | `compose` |
| `hotfix/topic` | urgent fix to the shipped build | `release` |

`claude/*` names come from cloud agent sessions and stay as they are.

### With jj

Ship what is on `compose`:

    jj git fetch
    jj bookmark set release -r compose@origin
    jj git push -b release

Hotfix when `compose` can't ship yet:

    jj new release
    # fix, then jj describe
    jj bookmark set release -r @
    jj git push -b release
    jj duplicate @ --onto compose

After a hotfix, moving `release` back onto `compose` needs `--allow-backwards`.

To keep shipped commits from being rewritten, run `jj config edit --repo` and add:

    [revset-aliases]
    "immutable_heads()" = "builtin_immutable_heads() | release@origin"
