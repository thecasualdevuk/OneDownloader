# AGENTS.md

Notes for coding agents and new contributors. Read
[DOCUMENTATION.md](DOCUMENTATION.md) for the full architecture; this file covers
the rules that are easy to break by accident.

## Ground rules

- Public-first. A public request is the default path; saved accounts are opt-in
  through the Login mode and never used silently.
- Do not change `videoQuality = "max"` or `audioBitrate = "320"`.
- Do not add analytics, crash reporting, advertising SDKs or Google Play
  services. F-Droid compatibility is a hard requirement.
- No cleartext HTTP: custom cobalt instances must be `https`.
- Keep platform wording specific and accurate. Do not say "private downloads"
  where the app only handles public content.
- Do not call the app simply "ad-free": the app interface has no ads, but the
  hidden browser's external pages can carry third-party ads or trackers unless
  Block Ads and Trackers is on. Use the qualified wording from the About dialog.

## Layout

- `app/src/main/java/io/github/thecasualdevuk/onedownloader/`
  - `model/` – pure data, URL detection, settings models
  - `network/` – HTTP clients, parsers, WebView bridges, cobalt instances
  - `repository/` – per-platform fetch decisions and error mapping
  - `download/` – foreground service, storage backends, file naming, muxing
  - `ui/` – Compose screen, ViewModel, WebView activities
- Tests live in `app/src/test/java/io/github/thecasualdevuk/onedownloader/`.

## Build and test

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest
```

Do not commit `local.properties`, `keystore.properties`, build output or logs.

## Adding a setting

A setting needs all of: a preference key and synchronous getter in
`SettingsRepository`, a field in `AppSettings`, ViewModel state plus an updater,
the control in `SettingsDialog`, and a line in `DOCUMENTATION.md` if the
behaviour is documented.

## Adding a site

1. Register the platform in `model/` (detection and label).
2. Add a cobalt profile or a dedicated client under `network/`.
3. Map errors precisely in `repository/` where a generic message would mislead.
4. Add the note string and the settings entry so the UI stays honest about what
   is supported.
5. Cover parsing with a unit test and do a real-device check.
