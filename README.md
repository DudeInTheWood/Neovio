<img src="assets/brand/app_logo_mark.png" alt="" width="96" />

# Neovio

An open-source media app for Android TV. Neovio is a modified version of [NuvioTV](https://github.com/NuvioMedia/NuvioTV) that focuses on getting you to your Home screen and your video with less waiting.

Bring your own sources. Neovio turns them into a library with artwork, ratings, subtitles, and your place saved.

> Neovio is an independent project. It is not made, supported, or endorsed by the Nuvio team.

> **Content:** Neovio is a player. It does not host, sell, or supply any movies, shows, or other content, and it comes with no sources for them. You add your own, and you are responsible for using Neovio only with content you have the right to watch.

## What's different from NuvioTV

Neovio starts from NuvioTV 1.2.0 ([`0c6704a`](https://github.com/NuvioMedia/NuvioTV/commit/0c6704a1760bdb2508e5fb62b9cef907fead1364)) and changes the following.

| Area | NuvioTV 1.2.0 | Neovio |
| --- | --- | --- |
| **Torbox** | Connect by device sign-in | Connect by device sign-in or with your API key |
| **Finding something to play** | Needs a stream addon, a plugin, or a media server | Also searches sources you add yourself: Jackett, Prowlarr, or a source list you import by link, from your phone if you like |
| **Files in your Torbox** | Only in the cloud library | Also listed on their movie or episode |
| **Opening the app** | Home waits for your addons to answer | Home shows your last eligible saved rows, then updates them |
| **Continue Watching** | Can hold Home back for up to 5 seconds | Holds ready rows back for at most 1 second |
| **Launch animation** | Plays to the end | Ends as soon as Home is ready |
| **Scrolling Home** (Modern layout) | Loads one poster, one row ahead | Loads a screen's width of posters, two rows ahead (one on low-memory devices) |
| **Privacy** | Crash and playback reports, and lookups that name what you play, are built in | Reports are removed, and those lookups are off until you turn them on |
| **Starting a video** | Always pauses for 120 ms first | Pauses only if another player has just closed |

The first launch has no saved rows yet, so the faster start applies from the second launch on. Private and no-store catalogs are not saved to the device-wide HTTP cache.

The speed changes come from reading the code and removing waits. They have not been timed on a TV yet, so this page gives no speed figures. See the [changelog](./CHANGELOG.md) for the details.

## Everything else from NuvioTV

Neovio keeps NuvioTV's features, including:

- Addon catalogs and streams
- Torbox and Premiumize
- Plex, Jellyfin, and Emby libraries
- Torrent and Usenet playback
- Trakt, Simkl, and MDBList

Some of these services need their own keys at build time. See [Build from source](#build-from-source).

## Connect Torbox with an API key

1. Copy your API key from your Torbox account settings.
2. In Neovio, open **Settings > Integrations > Connected Services > Torbox**.
3. Choose **Use API key** and enter the key.

Neovio checks the key with Torbox before saving it.

## Add sources

Torbox plays what a source finds. Neovio comes without any, and does not suggest any: you add your own, once.

1. Open **Settings > Integrations > Connected Services > Sources**. Connecting Torbox for the first time takes you there.
2. Choose **Add from your phone** and scan the code.
3. Paste a link to your source list, a single source, or a stream addon. Everything in a list is added at once. Or enter the address and API key of your Jackett or Prowlarr.

Open a title, and the list fills with what your sources find and Torbox can play right away. Searches go only to the sources you added, and to Torbox to ask what it has ready. Sources and their keys are stored encrypted on the device and are not synced.

Source lists use the same YAML format as [Debrify](https://github.com/varunsalian/debrify)'s search engines.

## Known limitations

- Neovio can't read settings from NuvioTV. To move your collections over, export them in NuvioTV and import the file in Neovio.
- Signing in to a Nuvio account needs keys that this repository does not include.

## Build from source

You need JDK 17 and the Android SDK (platform 36), with NDK 29.0.14206865 and CMake 3.22.1. Neovio runs on Android 7.0 or later.

```bash
git clone https://github.com/DudeInTheWood/Neovio.git
cd Neovio
cp local.example.properties local.properties
```

Edit `local.properties` and replace the placeholder values with your own service keys, or leave them empty. Features that depend on a missing key won't work.

To build an APK for your own device, sign it with your own key:

```bash
export NUVIO_RELEASE_STORE_FILE=/path/to/your.jks
export NUVIO_RELEASE_KEY_ALIAS=your_alias
export NUVIO_RELEASE_KEY_PASSWORD=your_key_password
export NUVIO_RELEASE_STORE_PASSWORD=your_store_password
./gradlew :app:assembleFullRelease
```

The APKs are written to `app/build/outputs/apk/full/release/`. Most newer TV boxes use the `arm64-v8a` one, and older ones use `armeabi-v7a`. Keep your signing key, because updates only install over an app signed with the same key.

## Planned

- Smarter source picking: press play, get the best working source, and fall back automatically if it fails

## Credits

Neovio is built on [NuvioTV](https://github.com/NuvioMedia/NuvioTV) by the Nuvio team and its contributors, starting from commit [`0c6704a`](https://github.com/NuvioMedia/NuvioTV/commit/0c6704a1760bdb2508e5fb62b9cef907fead1364) and modified since 1 January 2027. [AUTHORS.md](./AUTHORS.md) names everyone who wrote it, and the [NuvioTV commit history](https://github.com/NuvioMedia/NuvioTV/commits/0c6704a1760bdb2508e5fb62b9cef907fead1364) shows who wrote what. If you like the app, consider [supporting Nuvio](https://nuvio.tv/support).

The search of Jackett, Prowlarr, and imported sources is ported from [Debrify](https://github.com/varunsalian/debrify), copyright © 2025–2026 Varun Salian and contributors.

## License

[GNU General Public License v3.0](./LICENSE), the same as NuvioTV.

The files ported from Debrify, `SearchDefinition.kt` and `IndexerManagerClient.kt` in [`core/searchsources`](./app/src/main/java/com/nuvio/tv/core/searchsources), are under the [GNU Affero General Public License v3.0 only](./app/src/main/assets/licenses/AGPL-3.0.txt), which section 13 of both licenses allows to be combined with the rest.

The libraries, fonts, and prebuilt files it includes keep their own licenses. See [third-party notices](./app/src/main/assets/licenses/THIRD_PARTY_NOTICES.md).

Names of other services belong to their owners. They are used only to show which service a feature works with. The one logo included is TMDB's, on the **Licenses & Attribution** screen, because TMDB asks apps to show it there.
