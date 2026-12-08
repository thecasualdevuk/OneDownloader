# OneDownloader — Codebase Documentation

_Last updated: 2026-12-08 · Describes the `1.0.0` codebase (versionCode 10000)._

OneDownloader is a single-module Android app that downloads public media from
social platforms. Instagram, Twitter/X and TikTok have bespoke flows (public web
helpers plus optional saved accounts); Snapchat, Facebook, Reddit, Pinterest,
YouTube, Vimeo, Twitch, Tumblr and Dailymotion go through one shared cobalt path.
Bluesky uses the public AT Protocol API. Downloads run in a foreground service
and are written either to a default `Downloads/OneDownloader` folder or to a
user-picked SAF folder.

This document is a map of the code: how the pieces fit, which file owns what, and
where to change things safely.

---

## 1. Tech stack

| Item | Value |
|---|---|
| Language | Kotlin 2.0.0 |
| UI | Jetpack Compose (BOM 2024.02.00, Material 3) |
| Build | AGP 8.5.0, Gradle 8.7 (wrapper) |
| SDK | `compileSdk`/`targetSdk` 34, `minSdk` 24 |
| Java/JVM target | 17 |
| Serialization | `kotlinx-serialization-json` 1.6.3 |
| HTTP | OkHttp 4.12.0 (+ logging interceptor) |
| Images | Coil 2.6.0 |
| Storage | `androidx.documentfile` 1.0.0 + MediaStore |
| Tests | JUnit 4.13.2 (JVM unit tests) |

Application ID / namespace: `io.github.thecasualdevuk.onedownloader`.

---

## 2. Project layout

```
OneDownloader/
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/io/github/thecasualdevuk/onedownloader/
│       │   │   ├── App.kt                 # Application + manual DI graph
│       │   │   ├── MainActivity.kt        # Compose host, deep links, permissions
│       │   │   ├── model/                 # Pure data + URL detection
│       │   │   ├── network/               # HTTP clients, parsers, WebView bridges
│       │   │   ├── repository/            # Per-platform fetch orchestration
│       │   │   ├── download/              # Foreground service + storage backends
│       │   │   ├── ui/                    # Compose screen, ViewModel, WebView activities
│       │   │   └── util/                  # File-size formatting
│       │   └── res/                       # Strings, themes, icons
│       └── test/java/io/github/thecasualdevuk/onedownloader/  # 26 JVM test files
└── gradle/wrapper/
```

No Hilt/Koin: `App.kt` builds every dependency lazily and `MainActivity`
assembles the ViewModel by hand.

---

## 3. Startup and dependency graph

`App` (`App.kt`) is the composition root:

```
App
├── cookieManager / twitterCookieManager        # WebView cookie persistence
├── okHttpClient / json                         # shared HTTP + JSON
├── apiClient (Instagram) / twitterApiClient
├── blueskyApiClient / tikTokApiClient
├── settingsRepository                          # SharedPreferences wrapper
├── cobaltClient / fastDlClient / snapTikClient
├── tikTokFallbackClient / tikTokLinkResolver
├── mediaSizeProbe
├── mediaRepository            (Instagram)
├── twitterMediaRepository     (Twitter/X)
├── tikTokMediaRepository      (TikTok)
├── blueskyMediaRepository     (Bluesky)
├── cobaltMediaSources         (Map<Platform, MediaSource>)
└── downloadStarter
```

`cobaltMediaSources` is built from `CobaltPlatformProfiles.platforms`, so adding
a cobalt-only platform requires no change in `App` or the ViewModel.

`MainActivity` hosts Compose, registers the deep-link entry point, requests
notification (API 33+) and legacy storage (API ≤ 28) permissions, and creates
`MainViewModel` through a `viewModelFactory`.

### Manifest entry points

- `MainActivity` — launcher + `VIEW` filters for Instagram, Twitter/X, TikTok,
  Bluesky, Snapchat, Facebook, Reddit, Pinterest, YouTube, Vimeo, Twitch,
  Tumblr and Dailymotion hosts.
- `LoginActivity` — optional Instagram sign-in WebView.
- `TwitterLoginActivity` — optional X sign-in WebView.
- `FastDlWebViewActivity` — drives fastdl.app for Instagram public fetches.
- `SnapTikWebViewActivity` — drives snaptik.app for TikTok fetches.
- `CobaltSessionWebViewActivity` — mints the Cloudflare Turnstile session JWT
  used by `CobaltClient`.
- `DownloadService` — foreground `dataSync` service.

---

## 4. Core models

`model/AppModels.kt`

- `MediaType` — `IMAGE, VIDEO, CAROUSEL, STORY, REEL`.
- `DownloadStatus` — `PENDING, DOWNLOADING, COMPLETED, FAILED, PAUSED`.
- `FetchState` — `IDLE, LOADING, SUCCESS, ERROR`.
- `MediaItem` (`@Serializable`) — the unit shown in the list:
  `id`, `type`, `previewUrl`, `downloadUrl`, optional `proxyUrl`, dimensions,
  `ownerHandle`, `timestamp`, `index`, `extension`, `sizeBytes` (nullable),
  selection/download progress fields. `sizeBytes` has a default, so previously
  serialized payloads stay compatible.
- `AppSettings` — the snapshot passed to the UI: theme, folder, notifications,
  debug flags, TikTok fallback, `downloadMode`, `pasteAndFetch`,
  `showFileSizes`, `blockAdsAndTrackers`.
- `FetchResult` — `Success(items, ownerHandle, ownerIsAccount)`,
  `Error(message)`, `Cancelled`, `ProfileChoiceRequired(profileUrl, username)`.
  `ownerIsAccount` is false when the handle is a post id standing in for an
  account, so the header shows the platform name instead of a fake `@handle`.

`model/Platform.kt`

- `Platform` enum holds on-disk `folder`, HTTP `referer`, display `label`,
  accepted hosts (plus an optional regex for regional Pinterest domains).
- `matchesHost` accepts the bare host or any subdomain, never look-alikes
  (`netflix.com` does not match `x.com`).
- `PlatformDetector.detect()` parses the URL host (tolerating missing schemes)
  and returns the first matching platform; `supportedLabels()` builds the
  "…, … and …" error text.

---

## 5. URL routing

`MainViewModel.fetchMedia()` is the single entry point:

```
urlInput
  └─ PlatformDetector.detect(url)
       ├─ null                         → "Unsupported URL format…"
       ├─ in cobaltMediaSources map    → CobaltMediaRepository.fetch()
       ├─ INSTAGRAM                    → MediaRepository.fetchMedia(mode)
       ├─ TWITTER_X                    → TwitterMediaRepository.fetchTwitterMedia()
       ├─ TIKTOK                       → TikTokMediaRepository.fetchTikTokMedia()
       ├─ BLUESKY                      → BlueskyMediaRepository.fetchBlueskyMedia()
       └─ else                         → "Unsupported URL format."
```

Results are applied only if `urlInput` still equals the URL that started the
request, which prevents a slow fetch from overwriting a newer one.

On success the ViewModel stores items/handle, resets `DownloadBus`, and (for
Twitter/X only) starts the size probe. On error it may expose
`privateRetryAvailable` when a saved account could help; `retryWithAccount()`
then re-runs the fetch with the account forced.

Instagram profile links are special: the repository returns
`FetchResult.ProfileChoiceRequired`, the UI shows a bottom sheet, and the user
chooses **Profile Photo** or **Stories**. Profile photos are public-only in every
mode.

---

## 6. Platform fetch flows

### 6.1 Summary matrix

| Platform | Primary flow | Secondary / fallback | Account used? |
|---|---|---|---|
| Instagram | fastdl.app WebView (public) | Instagram API (saved session) per `DownloadMode` | Optional |
| Twitter/X | Public syndication endpoint | cobalt, or saved-session GraphQL per `DownloadMode` | Optional |
| TikTok | snaptik.app WebView | Public downloader (opt-in, "TikTok only") | Never |
| Bluesky | Public AT Protocol API | cobalt | Never |
| Snapchat | cobalt | — | Never |
| Facebook | cobalt | — | Never |
| Reddit | cobalt | — | Never |
| Pinterest | cobalt | — | Never |
| YouTube | cobalt | — | Never |
| Vimeo | cobalt | — | Never |
| Twitch | cobalt (clips only) | — | Never |
| Tumblr | cobalt | — | Never |
| Dailymotion | cobalt | — | Never |

### 6.2 Instagram — `MediaRepository` + `FastDlClient`

- **Public path (always available):** `FastDlClient` launches
  `FastDlWebViewActivity` through `FastDlWebBridge`, loads the link on
  fastdl.app, and reads the signed `media.fastdl.app` URLs from the page
  (`FastDlResultParser`). No Instagram API or cookie is involved. This covers
  public posts, reels, carousels and public stories.
- **Account path:** `InstagramApiClient` calls Instagram's private endpoints with
  the cookies saved by `LoginActivity` (`CookieManager`). It handles private
  stories and profile media.
- `DownloadMode` decides:
  - `NON_LOGIN` — public only, never touches the account.
  - `USE_LOGIN` — account API only.
  - `NON_LOGIN_WITH_FALLBACK` — public first; account only if public fails.
- Public profile photos use the public path in **every** mode; the account is
  never used to widen profile-photo access.
- Failures are mapped to user-facing messages (private, not found, rate limit,
  network) rather than raw exceptions.

### 6.3 Twitter/X — `TwitterMediaRepository`

- `NON_LOGIN`: public `cdn.syndication.twimg.com` payload first; if that fails,
  cobalt. No cookies.
- `USE_LOGIN`: saved session (`auth_token` + `ct0` from
  `TwitterLoginActivity` / `TwitterCookieManager`) with the GraphQL
  `TweetResultByRestId` query only.
- `NON_LOGIN_WITH_FALLBACK`: public first, then the saved session.
- `TwitterApiClient` extracts the tweet ID, prefers the highest-bitrate MP4
  variant, and upgrades JPEG photos to `?format=jpg&name=orig`.
- Cobalt results are normalised by `CobaltResultMapper` (handles `picker`,
  `tunnel`, `redirect` and `local-processing` responses).

### 6.4 TikTok — `TikTokMediaRepository`

1. `TikTokLinkResolver` expands share links (`vt.tiktok.com`, `vm.tiktok.com`,
   `tiktok.com/t/…`) to the canonical `/@user/video/<id>` URL, dropping tracking
   query parameters. On failure it returns the original link unchanged.
2. **Primary:** `SnapTikClient` drives snaptik.app in
   `SnapTikWebViewActivity` and parses the result (`TikTokResultParser`).
3. **Optional fallback:** `TikTokFallbackClient` calls a public, account-free
   downloader (`TikTokFallbackParser`). It is used only when the user enables
   **TikTok public fallback** and the primary flow fails. Requests are
   serialised and throttled (≥1.1 s apart) with one retry on rate-limit.
   No TikTok cookies or session are ever sent.

The setting's description is explicit that the fallback is **TikTok only**.

### 6.5 Bluesky — `BlueskyMediaRepository`

- **Tier 1:** public AT Protocol API (`BlueskyApiClient`): resolve the handle,
  resolve the PDS from the DID document, fetch the post record, and read the
  original image/video blobs (`BlueskyResultParser`). Blob records include exact
  sizes, so Bluesky items need no size probe.
- **Tier 2:** cobalt if the native lookup fails.
- Private/blocked posts are unsupported by design.

### 6.6 Cobalt-only platforms — `CobaltMediaRepository`

All behaviour lives in one class; per-site differences are data in
`CobaltPlatformProfiles`:

- `invalidUrlMessage`, `emptyMessage`, `notFoundMessage`, `fallbackMessage`,
  optional `privateMessage`, optional `unsupportedMessage`, optional
  `extraValidation`.
- **Owner name:** cobalt returns a title-only `filename`, never the account, so
  `network/OwnerResolver` supplies the name in three best-effort steps — the
  pasted link (Reddit `/r/`, Tumblr blog, Twitch channel, YouTube `@handle`,
  Dailymotion/Vimeo channel, Facebook username), then the platform's public
  oEmbed `author_name` (YouTube, Vimeo, Dailymotion, Pinterest, Reddit), then the
  post id. The oEmbed GET runs concurrently with the cobalt request and never
  blocks a download. Unresolved names are flagged (`ownerIsAccount = false`), so
  the header shows the platform label rather than `@<post id>`.
- Registered: Snapchat, Facebook, Reddit, Pinterest, YouTube, Vimeo, Twitch,
  Tumblr, Dailymotion.
- **Instances** (`CobaltInstanceConfig`): the public defaults are
  `https://cobalt-api.meowing.de` then `https://cobalt-backend.canine.tools`. A
  self-hosted address saved in Settings is tried first, without a session; the
  public hosts stay as a fallback. Requests always go to the API host; the
  matching frontend (`cobalt.meowing.de` / `cobalt.canine.tools`) is loaded only
  to solve Turnstile. A failure (network, 5xx, empty body, session mint) retries on
  the next instance, except for content errors (private, age, unsupported) where a
  different instance cannot help.
- Session JWTs are **per host**. `CobaltClient` caches one per API host, retries
  once on an auth failure, and re-mints a token when switching to the fallback.
  `CobaltSessionWebViewActivity` receives the frontend and `/session` URLs as
  intent extras.
- **Quality:** `videoQuality = "max"`, `audioBitrate = "320"`.
- **Errors:** cobalt 11.8 returns `error.code` plus a `context` object. The parser
  keeps the code and reads `context` defensively; `CobaltErrorMapper` maps codes
  to wording. `youtube.login` is YouTube's bot check, not a private video, and is
  retried on the other instance. Private/age/live/too-long/unsupported are not
  retried.
- **Local processing:** some instances force the client to merge streams. A
  `local-processing` response with `type: "merge"` carries two tunnels (video
  first, audio second). The parser keeps both (`CobaltMedia.audioUrl`), and
  `DownloadService` downloads them to the cache and remuxes with
  `download/MediaMuxerMerger.kt` (`MediaExtractor` + `MediaMuxer`, no
  re-encoding). MP4 (h264/hevc + AAC) and WebM (VP8/VP9/AV1 + Opus/Vorbis) are
  supported; other pairs fail with a specific message. `isHLS`, `audio` and
  `gif` responses are rejected rather than producing a broken file.
- **Tunnel lifetime:** `/tunnel` URLs carry an absolute `exp` (default lifespan
  90 s). `CobaltTunnelUrls` parses it, and `MainViewModel.startDownload()`
  re-resolves the link only when a selected tunnel is expired or about to expire.
- Media-type reality:
  - **Reddit** — video (`reddit_video`, including merge) and GIF links only.
    Images and galleries return an empty result.
  - **Tumblr** — video and audio posts only; photo/text posts are unsupported.
  - **Pinterest** — image and video pins are both supported (verified on device);
    `/ideas/…` category pages are not pins and fail.
  - **Twitch** — both `clips.twitch.tv/<slug>` and `twitch.tv/<channel>/clip/<slug>`.
- Link restrictions:
  - **Snapchat** — Spotlight links only (`/spotlight/…`); stories/private need
    an account.
  - **Facebook** — public videos, reels and `fb.watch` links only.
  - **Twitch** — clips only (`clips.twitch.tv` or `/clip/…`); live/VOD rejected.

### 6.7 Adding a cobalt platform

1. Add the enum entry + hosts in `model/Platform.kt`.
2. Add a `CobaltPlatformProfile` in `CobaltPlatformProfiles`.
3. Add the icon/string resources and the manifest `VIEW` filter.

No ViewModel or DI change is needed; `cobaltMediaSources` picks it up.

---

## 7. Settings

Stored in SharedPreferences `onedownloader_settings`
(`repository/SettingsRepository.kt`). Synchronous getters exist for paths that
must decide inside a fetch.

| Key | Default | Meaning |
|---|---|---|
| `theme_mode` | `DARK` | `DARK`, `LIGHT`, `SYSTEM`, `AMOLED` |
| `download_directory` | `OneDownloader` | Display name of the destination |
| `download_tree_uri` | `""` | SAF tree URI; empty = default MediaStore folder |
| `show_notifications` | `true` | Download progress/finished notifications |
| `debug_webview_visible` | `false` | Show the WebView debug overlay |
| `save_debug_logs` | `false` | Verbose logs + daily debug file |
| `tiktok_public_fallback` | `false` | Allow the TikTok-only public fallback |
| `download_mode` | `NON_LOGIN` | Shared Instagram/X strategy |
| `paste_and_fetch` | `false` | Paste button also starts the fetch |
| `show_file_sizes` | `true` | Show size labels and header total |
| `block_ads_and_trackers` | `false` | Block ad/tracker hosts in public WebViews |

`twitter_fetch_mode` is the legacy key for `download_mode`. Reads fall back to
it, and the next `updateDownloadMode()` removes it.

### UI grouping (`SettingsDialog` in `MainScreen.kt`)

- **Accounts** — Instagram/X sign-in with an account-risk warning and
  "Continue without signing in".
- **Download method** — the shared `DownloadMode` selector.
- **Paste and fetch**, **TikTok public fallback**, **Download folder**,
  **Notifications**.
- **Advanced** (collapsed by default, at the bottom):
  **Show file sizes**, **Block ads and trackers**, **Save debug logs**,
  **Show WebView debug overlay**, and the sequential-download note.

Every toggle is wired end to end: UI → `MainViewModel` updater →
`SettingsRepository` → consumer.

---

## 8. Download pipeline

### 8.1 From selection to payload

`MainViewModel.startDownload()`:

1. Cancels any running size probe.
2. Requires at least one selected item.
3. If a selected cobalt URL is an expired/soon-expiring `/tunnel` link, resolves
   the source link again (`refreshExpiredCobaltLinks`) and swaps in the fresh
   URL/audio URL by media id. This makes no extra call in the normal case.
4. Maps selected `MediaItem`s to `DownloadEntry(id, url, proxyUrl, index,
   extension, audioUrl)` — `index` is 1-based for the `-NN` filename suffix;
   `audioUrl` is set only for a cobalt `merge`.
5. Builds `DownloadPayload(treeUri, handle, platform.folder, timestampMs,
   showNotifications, referer, items)`.
6. Marks selected items `PENDING`, resets `DownloadBus`, calls
   `DownloadStarter.start()`.

`DownloadService` runs one sequential batch per payload. A second start while a
batch is active is ignored (and reported via notification). The service always
enters the foreground so backgrounding the app cannot silently kill the batch.

### 8.2 Transfer

`downloadToFile()`:

- URL choice: `entry.proxyUrl` when non-blank, else `entry.url`.
- Headers: mobile CDN User-Agent, the platform `Referer`, `Accept: */*`.
- Streams the body in 64 KB buffers, updating `DownloadBus` and the notification
  every ~150 ms; progress is `written / Content-Length` when known.
- Failed items are retried up to 3 attempts (with a growing delay); a
  failed/aborted target is cleaned up before retrying. Vimeo 4xx refusals are
  the exception: they raise `DownloadHttpErrors.PermanentDownloadException`,
  which stops the retry loop immediately, because re-requesting a refused file
  cannot succeed and only adds hits to an address Vimeo may already have
  flagged. `408`/`429` and 5xx stay retryable.
- **Merge items** (`entry.audioUrl != null`): download video and audio to
  `cacheDir/cobalt-mux`, remux with `MediaMuxerMerger`, then copy the merged file
  through the normal storage path. Progress is split video 55 % / audio 25 % /
  mux 12 % / copy 8 %. Temporary files are deleted on success, failure and
  cancellation, so a failed mux never leaves a partial video in the gallery.

### 8.3 Storage backends

`DownloadStorage` abstracts the destination:

- `MediaStoreStorage` (default) — `Downloads/OneDownloader` via MediaStore on
  API 29+, public Downloads + `WRITE_EXTERNAL_STORAGE` on API 24–28.
- `SafStorage` — a user-picked tree URI persisted with
  `takePersistableUriPermission`; throws a friendly error if the folder is gone.
- `DownloadTarget` — `Document`, `MediaStore` or `LegacyFile`.
- Both backends create the platform subfolder (`Instagram/`, `twitter-X/`, …).
- MIME type comes from the extension (`DownloadStorage.mimeTypeFor`).

### 8.4 File naming — `FileNameBuilder`

```
{handle}_{platform}_{yyyyMMdd_HHmmss}-{NN}.{ext}
e.g. f1_Instagram_20261123_123015-01.jpeg
```

- Handle is lowercased/sanitised; platform keeps its casing
  (`TWITTER_X` → `twitter-X`). A handle that sanitises to nothing becomes
  `unknown`.
- For cobalt-only platforms the handle is resolved by `OwnerResolver` (account in
  the link → oEmbed author → post id), so it is a real account name when one is
  published and the post id otherwise (`863362136_Vimeo_…`).
- When the sanitised handle equals the platform name the segment is dropped
  (`Vimeo_20261123_123015-01.mp4`), so a filename can never repeat the platform.
- The timestamp is captured once per batch, so every item shares it.
- Name collisions get `-2`, `-3`, … before the extension.

### 8.5 Progress bridge

`DownloadBus` is an in-process `StateFlow` object: the service publishes item
and overall progress, failures and completion; the ViewModel mirrors it into
`MediaItem` state. `retryFailed()` re-submits only the failed entries.

---

## 9. File-size labels

- `Show file sizes` defaults **ON** and controls every size label, including
  the selection header total (`3 items selected · 58.4 MB`,
  `40.1 MB+` when some selected sizes are unknown).
- When OFF, no probe runs at all.
- **Bluesky** sizes come free from the blob record.
- **Twitter/X** sizes come from `MediaSizeProbe`:
  - one `HEAD` request, with a 1-byte `Range` fallback for hosts that reject
    HEAD but expose `Content-Range`;
  - 3-second timeout, 3 concurrent probes, in-memory cache (200 URLs);
  - uses `downloadUrl` + the platform `Referer`, no cookies;
  - results stream into the visible list as they arrive.
- Instagram, TikTok and cobalt platforms show no sizes: their URLs are proxied
  or would stall the lookup.
- `FileSizeFormatter` uses **decimal** units (1 KB = 1000 B, 1 MB = 1,000,000 B)
  to match Android's own Files/Downloads display, with a rounding-promotion
  guard (e.g. 999,950 B → `1 MB`, never `1000 KB`).

---

## 10. Ads and tracker blocking

- `Block ads and trackers` defaults **OFF**; users can support public sites or
  enable it for privacy and less lag.
- It applies **only** to `FastDlWebViewActivity` and `SnapTikWebViewActivity`.
- The flag is read in the ViewModel, passed through `FastDlWebBridge` /
  `SnapTikWebBridge` as `EXTRA_BLOCK_ADS`, and gates `isBlockedHost` /
  `BLOCKED_HOSTS` in the activities.
- Sign-in WebViews (`LoginActivity`, `TwitterLoginActivity`) and the Turnstile
  WebView (`CobaltSessionWebViewActivity`) are never affected.
- The **app interface itself has no ads**; the setting exists because the public
  pages loaded in those WebViews can carry third-party ads and trackers. User
  facing wording must keep that distinction (see the About dialog's Ads note).

---

## 11. UI structure

`ui/MainScreen.kt`:

- `MainScreen` — scaffold, app bar, settings entry, snackbars.
- `UrlInputSection` — URL field, paste button, fetch action.
- `MediaListSection` — selection header, select all/none, size total.
- `MediaItemCard` — preview, type badge, size label, checkbox, per-item status.
- `DownloadProgressSection` — overall progress, retry/cancel actions.
- `LoadingDialog`, `ProfileChoiceBottomSheet` (Instagram profile photo vs
  stories).
- `SettingsDialog` — all settings groups described in §7.
- Helpers: `PlatformInfoRow`, `AdvancedSettingsHeader`, `AccountRow`,
  `formatMediaItem`, `formatTimestamp`.

`ui/theme/Theme.kt` provides `DARK`, `LIGHT`, `SYSTEM` and a true-black `AMOLED`
scheme (black background/surface, slightly lifted variants for cards/dialogs).

`MainViewModel` exposes Compose `mutableStateOf` properties and updater
functions; there is no separate UiState class. `MainActivity` observes login
state via `refreshLoginState()` after the login activities return.

---

## 12. Debug logging

`network/DebugLogger.kt` writes one file per day:

```
Download/OneDownloader/debug_YYYYMMDD.log
```

All fetches append to the same daily file. Logging is off unless **Save debug
logs** is enabled. On Android 10+ the entry is written through MediaStore
(scoped storage); older devices append to a plain file, with the app-specific
folder as the last resort. The same flag turns on OkHttp BASIC request logging.

---

## 13. Tests

23 JVM test files under `app/src/test/java/io/github/thecasualdevuk/onedownloader/`, 157 tests.
They cover pure logic and parsers — no Android framework or MockWebServer:

- `util/FileSizeFormatterTest` — decimal units, rounding promotion.
- `download/FileNameBuilderTest` — sanitising, collisions, extensions.
- `model/PlatformDetectorTest`, `DownloadModeTest`, `InstagramModelsTest`.
- `network/` — `BlueskyResultParser`, `CobaltResponseParser` (merge/HLS/error
  context), `CobaltResultMapper` (audio tunnel), `CobaltQuality` (max quality
  params), `CobaltTunnelUrls` (expiry), `FastDlResultParser`,
  `InstagramApiClient`, `MediaSizeProbe` (header parsing), `OwnerResolver`
  (link/oEmbed/post-id names), `Snapchat`, `TikTokApiClient`,
  `TikTokFallbackParser`, `TikTokLinkResolver`, `TikTokResultParser`,
  `TwitterApiClient`.
- `repository/` — `CobaltPlatformProfiles`, `CobaltErrorMapper` (bot check vs
  private), `Facebook`, `MediaRepositoryMode`.

Run them with the build command below (`testDebugUnitTest`).

---

## 14. Build and run

From the repository root (PowerShell does not accept `&&`):

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest --offline
```

Output APK:

```
app\build\outputs\apk\debug\app-debug.apk
```

The `--offline` flag works when the Gradle distribution and all dependencies
are already cached locally; drop it on a fresh machine. Existing renamed APK
copies (for example `OneDownloader_v1.05.apk`) are not build outputs and should
be left alone.

---

## 15. Design constraints worth preserving

- **Public means public.** Non-login mode never sends account cookies. Account
  cookies are used only when the user selects `USE_LOGIN` /
  `NON_LOGIN_WITH_FALLBACK` or taps "Try with my account".
- **Cobalt hosts are configurable, quality is fixed.** `CobaltInstanceConfig`
  holds the public defaults (`cobalt-api.meowing.de`, then
  `cobalt-backend.canine.tools`); a user-supplied instance is tried first and
  the public ones stay as a quiet fallback. `videoQuality = "max"` and
  `audioBitrate = "320"` stay fixed. Relative URLs must be resolved
  against the instance that answered (`CobaltResponseParser.parse(baseUrl)`).
- **Snapchat is Spotlight-only**, **Facebook is cobalt-only**, **Twitch is
  clips-only**, and **Instagram profile photos are public-only in every mode**.
- **Size probing stays cheap.** Only Bluesky (free metadata) and X (one HEAD)
  report sizes. Do not add probes that download bodies or send cookies.
- **Ads blocking is opt-in** and limited to the two public downloader WebViews.
- **Settings wiring is end to end.** A new setting needs a pref key + sync
  getter, an `AppSettings` field, a ViewModel state/updater, and the UI control.

---

## 16. Known limitations / validation notes

- X size probing and ads blocking are covered by unit tests and header parsing,
  but still deserve a real-device pass on Android 10+ (the CDN can change
  headers or rate-limit HEAD requests).
- If a probe fails, the size is simply omitted; the UI degrades safely.
- Instagram/TikTok/cobalt sizes are intentionally not shown because accurate
  values would require extra requests or are unavailable behind proxies.
- Public flows depend on third-party pages (fastdl.app, snaptik.app, the cobalt
  instance). When those change, the corresponding parser/client is the place to
  fix, not the UI.
- **Vimeo is partly upstream, partly per-IP.** Vimeo's signed
  `progressive_redirect` URL answers `403` with an `x-banned-ip` header for some
  videos from some networks (the same request succeeds for other videos from the
  same address), and its HLS fallback for DRM-protected videos is SAMPLE-AES
  encrypted, so no client can download it. `player.vimeo.com`/`vimeocdn.com`
  refusals are therefore reported with Vimeo-specific wording
  (`DownloadHttpErrors`) instead of a bare status code, and are not retried.
  Dailymotion fails at its OAuth/GraphQL/CDN layer. The app's wording and
  instance failover help, but the fix (if any) belongs to cobalt/upstream.
- **YouTube/Reddit on these instances need local processing.** The forced
  `merge` path is handled by the on-device muxer; WebM/Opus pairs are supported,
  but unusual codec pairs return a clear "can't combine" error.
- `MediaMuxerMerger` cannot run in a plain JVM test (Android media APIs). It is
  covered by parser/mapper tests plus a real-device YouTube + Reddit check.

---

## 17. Quick file index

| Concern | File |
|---|---|
| DI graph | `App.kt` |
| Compose host / permissions / deep links | `MainActivity.kt` |
| Screen + settings UI | `ui/MainScreen.kt` |
| State, fetch routing, size probe, downloads | `ui/MainViewModel.kt` |
| Data models + URL detection | `model/AppModels.kt`, `model/Platform.kt` |
| Settings persistence | `repository/SettingsRepository.kt` |
| Instagram fetch | `repository/MediaRepository.kt`, `network/FastDlClient.kt` |
| Twitter/X fetch | `repository/TwitterMediaRepository.kt`, `network/TwitterApiClient.kt` |
| TikTok fetch | `repository/TikTokMediaRepository.kt`, `network/SnapTikClient.kt` |
| Bluesky fetch | `repository/BlueskyMediaRepository.kt`, `network/BlueskyApiClient.kt` |
| Cobalt platforms | `repository/CobaltMediaRepository.kt`, `repository/CobaltPlatformProfile.kt`, `repository/CobaltErrorMapper.kt`, `network/CobaltClient.kt` |
| Cobalt merge + tunnel refresh | `download/MediaMuxerMerger.kt`, `network/CobaltTunnelUrls.kt` |
| Download service | `download/DownloadService.kt` |
| Storage backends | `download/MediaStoreStorage.kt`, `download/SafStorage.kt` |
| Naming | `download/FileNameBuilder.kt` |
| Size probing/formatting | `network/MediaSizeProbe.kt`, `util/FileSizeFormatter.kt` |
| Ads blocking | `ui/FastDlWebViewActivity.kt`, `ui/SnapTikWebViewActivity.kt` |
| Logging | `network/DebugLogger.kt` |
