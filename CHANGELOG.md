# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project uses
[Semantic Versioning](https://semver.org/spec/v2.0.0.html) for release numbers.

## [1.0.0] - 2026-12-08

First public release. OneDownloader was developed privately until this point;
this entry describes the app as it ships rather than a diff against a previous
public version.

### Added

- Public downloads from Instagram, X/Twitter, TikTok, YouTube, Snapchat
  Spotlight, Facebook, Reddit, Pinterest, Tumblr, Twitch clips, Dailymotion,
  Vimeo and Bluesky.
- Optional saved accounts for Instagram (private stories) and X/Twitter
  (age-restricted posts), with a public-first download mode.
- Foreground download service with a progress notification and sequential
  queueing.
- Writes to `Download/OneDownloader` through MediaStore, or to a folder picked
  with the system file picker.
- On-device merging of separate video and audio streams for sites that cobalt
  answers with a `merge` response, such as YouTube and Reddit.
- Configurable cobalt instance: a self-hosted server is tried first, with the
  public instances as fallback.
- Account names in filenames, resolved from the pasted link, the platform's
  oEmbed endpoint, or the post id, so `f1_Instagram_…` replaces `vimeo_Vimeo_…`.
- Filenames keep non-Latin account names; unrelated glyphs and separators are
  folded to `_`.
- About screen with version, licence, source link, Ko-Fi link, third-party
  notices, privacy statement and disclaimer.
- Themes: system, light, dark and AMOLED black.

### Notes

- The app interface shows no ads of its own. Some downloads load a public
  downloader page in a hidden built-in browser, and those external pages may
  carry third-party ads or trackers; Block Ads and Trackers in Advanced Settings
  turns them off.

### Fixed

- cobalt session tokens are cached per host and re-minted when a request is
  rejected, instead of reusing a token from another instance.
- A failed public instance quietly falls over to the next one for network,
  session and server errors, but content errors (private, age, region,
  unsupported) are reported straight away.
- cobalt error codes map to specific wording instead of a generic failure,
  including Vimeo's per-network blocks and DRM-protected videos.
- Expired tunnel download URLs are refreshed instead of failing the download.
- Instagram profile photos stay public-only in every mode.
