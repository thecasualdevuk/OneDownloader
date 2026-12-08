# Contributing to OneDownloader

Thanks for taking a look. Bug reports and small, focused pull requests are
welcome. This is a hobby project, so please keep changes tight and explain the
problem they solve.

## Before you start

- Check the [existing issues](https://github.com/thecasualdevuk/OneDownloader/issues)
  so work is not duplicated.
- For anything larger than a bug fix (new site, new setting, new dependency),
  open an issue first. A short discussion beats a rejected patch.
- Never send account cookies, session tokens or personal links in an issue. Logs
  from Settings → Save Debug Logs contain hosts and URLs; trim them before
  posting.

## Building

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest
```

Requirements: JDK 17, Android SDK platform 34 and build tools 34. The unit tests
run on the JVM, so no device or emulator is needed.

Release builds are unsigned unless a `keystore.properties` file exists in the
repository root. Do not commit a keystore or its passwords; `keystore.properties`
and `*.jks` are gitignored.

## Code conventions

- Kotlin only, with the style already used in the codebase. No new libraries
  without discussion.
- Keep the app public-first. Anything that needs an account belongs behind the
  optional Login mode.
- `videoQuality = "max"` and `audioBitrate = "320"` are deliberate. Do not lower
  them to save bandwidth.
- Network parsing must tolerate missing fields and undocumented changes; sites
  break and the app should degrade instead of crashing.
- Add a unit test for pure logic (parsers, mappers, filename building, URL
  detection). UI and WebView flows are checked by hand.

## Commits and pull requests

- One concern per commit, written in the imperative mood: `Fix tunnel URL
  expiry`, not `fixed stuff`.
- Update `CHANGELOG.md` under an "Unreleased" heading when behaviour changes.
- Update `DOCUMENTATION.md` when you add, move or rename a file that it
  describes.
- Say which device and Android version you tested on in the pull request.

## Releases

- `versionCode` is `major * 10000 + minor * 100 + patch`, so `1.0.0` is `10000`
  and `1.2.3` is `10203`. `versionName` stays in step.
- Add a matching `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`
  (500 characters max) and a `CHANGELOG.md` entry.
- Release builds are made from a clean tag, unsigned by default; the maintainer
  signs the published APK locally with a keystore that is never committed.

## Licence

OneDownloader is licensed under GPL-3.0-or-later. By contributing you agree that
your work is released under the same licence. There is no copyright assignment
and no CLA.
