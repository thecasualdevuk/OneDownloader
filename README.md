# OneDownloader

A free, open-source Android app that saves public media from the sites you link
to. No account required. The app shows no ads of its own and has no analytics or
tracking of its own.

OneDownloader 1.0.0 is the first public release. It is licensed under the
GNU General Public License v3.0 or later.

## What it does

- Paste a link (or share one to the app) and it finds the media for you.
- Downloads run one at a time in a foreground service, so they survive leaving
  the app, and land in `Download/OneDownloader` or a folder you pick.
- Photos, carousels, videos and audio are handled in the quality the source
  offers: cobalt is asked for `max` video quality and a 320 kbps audio track.
- Optional saved accounts for Instagram and X/Twitter, only for content that a
  public request cannot reach.

## Supported sites

| Site | What works | Account |
| --- | --- | --- |
| Instagram | Public posts, reels, carousels and public stories | Optional, for private stories |
| X / Twitter | Public posts | Optional, for age-restricted posts |
| TikTok | Public videos and photo posts | Not supported |
| YouTube | Public videos and Shorts | Never used |
| Snapchat | Public Spotlight videos only | Not supported |
| Facebook | Public videos, reels and `fb.watch` links | Not supported |
| Reddit | Public video and GIF posts | Not supported |
| Pinterest | Public image and video pins | Not supported |
| Tumblr | Public video and audio posts | Not supported |
| Twitch | Public clips only | Not supported |
| Dailymotion | Public videos | Not supported |
| Vimeo | Public videos, subject to Vimeo's own network blocks | Not supported |
| Bluesky | Public posts | Not supported |

Private, age-restricted, members-only and login-only content is not supported
except where an optional saved account is listed above. Instagram profile photos
are public-only in every mode.

## Install

1. Download the APK from [Releases](https://github.com/thecasualdevuk/OneDownloader/releases/latest).
2. Allow installation from this source when Android asks.
3. Open the app and paste a link.

Android 7.0 (API 24) or newer is required. There is no Google Play build. For
automatic updates, add `https://github.com/thecasualdevuk/OneDownloader` in
[Obtainium](https://github.com/ImranR98/Obtainium). Support for F-Droid may be
explored in the future if there is sufficient user demand.

The application ID is `io.github.thecasualdevuk.onedownloader`. Builds from
earlier private versions used a different ID, so they install side by side and
their settings are not carried over.

## Build from source

You need JDK 17 and the Android SDK (platform 34, build tools 34).

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest
```

The debug APK is written to `app\build\outputs\apk\debug\app-debug.apk`. The
unit test suite runs on the JVM and does not need a device.

Release builds are unsigned unless you add a `keystore.properties` file next to
`settings.gradle.kts`; copy `keystore.properties.example` and fill it in. The
file is gitignored, so contributors and F-Droid can always build.

## Custom cobalt instance

Downloads are handled by [cobalt](https://github.com/imputnet/cobalt). The app
ships with two public instances and tries them in order. If you run your own
cobalt, open Settings, then Advanced Settings, and save its address
(`https://cobalt.example.com`). It is tried first and the public instances stay
as a fallback, so a server that is down never breaks a download. Clear the field
to go back to the defaults.

## Privacy

The app has no analytics or crash reporting of its own, no advertising SDK and
no Google Play services. A link is sent only to the download service that
fetches it and to the site it came from. Settings and saved sessions stay in the
app's private storage on your device. Nothing is uploaded anywhere else.

OneDownloader does not display its own ads, and the app interface stays ad-free.
Some downloads load a public downloader page in a hidden built-in browser; those
external pages may contain third-party ads or trackers unless **Block Ads and
Trackers** is turned on in Advanced Settings. Sign-in pages are never affected.

## Licence

Copyright © 2026 TheCasualDevUK.

OneDownloader is free software: you can redistribute it and/or modify it under
the terms of the GNU General Public License as published by the Free Software
Foundation, either version 3 of the License, or (at your option) any later
version.

This program is distributed in the hope that it will be useful, but WITHOUT ANY
WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
PARTICULAR PURPOSE. See the [GNU General Public License](LICENSE) for more
details.

## Disclaimer

OneDownloader is not affiliated with, endorsed by, or sponsored by Instagram,
X/Twitter, TikTok, YouTube, Snapchat, Facebook, Reddit, Pinterest, Tumblr,
Twitch, Dailymotion, Vimeo, Bluesky or cobalt. All trademarks belong to their
owners.

Users are solely responsible for ensuring they have the rights or permission to
download and use any media, as OneDownloader does not host content or grant
copyright permissions. Downloading content may also breach a site's terms of
service, so only save what you are allowed to keep.

If this is useful to you, you can [buy me a coffee on Ko-Fi](https://ko-fi.com/thecasualdevuk).
