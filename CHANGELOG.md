# Changelog

Changes Neovio makes on top of [NuvioTV](https://github.com/NuvioMedia/NuvioTV).

## Unreleased

Based on NuvioTV 1.2.0 ([`0c6704a`](https://github.com/NuvioMedia/NuvioTV/commit/0c6704a1760bdb2508e5fb62b9cef907fead1364)). Changes made on 1 January 2027.

### Added

- A notice in **About** and the README: Neovio supplies no content and is for content you have the right to watch.
- **Connect Torbox with an API key.** The Torbox dialog has a new **Use API key** button next to the device sign-in. The key is checked with Torbox before it is saved.
- **Sources of your own.** Import a source list by link, or connect Jackett or Prowlarr, and every title fills with what they find and Torbox can play right away. Links can be pasted on your phone by scanning a code. Neovio comes without any source.
- **Files already in your Torbox** are listed on their movie or episode, also when no source is added.

### Changed

- OpenSubtitles is only asked when you choose **Search online** in the subtitle menu of the player, and no longer each time a video starts. Subtitles inside the video still load by themselves.
- **Add a source to play** opens the new Sources page instead of Addons, and connecting Torbox for the first time leads there.
- Services such as Plex, Jellyfin, Trakt, and the MDBList rating sources are shown by name instead of by logo. TMDB's logo stays on the credits screen, because TMDB asks for it.
- Plugins run on the official QuickJS library instead of Nuvio's modified build.
- **Neovio has its own look.** New icon, TV banner, logo, and launch animation, in all six icon colors.
- The app, its web pages, and the names it gives to Plex, Jellyfin, Emby, and MDBList now say Neovio.
- The app ID is now `com.neovio.tv`. Neovio installs next to NuvioTV and next to older Neovio builds, and its settings start empty.
- The built-in updater looks for Neovio releases.
- Collections are exported as `neovio-collections.json`. Files exported from NuvioTV can still be imported.

### Privacy

Nothing you watch is reported to Nuvio or to a service you did not choose.

- Crash reporting (Sentry) and playback issue reports are removed from the app.
- Online skip times and the parental guide are off until you turn them on. Both tell another service which title is playing.
- Trailers no longer play by themselves, so YouTube is contacted only when you play one. You can turn autoplay back on.
- The Android TV home screen no longer shows what you are watching unless you allow it under **Settings > Advanced**.
- Addons that ask for play events get them only after you accept that addon's tracking notice.
- **P2P is hidden and off at every launch.** To show it, press OK seven times on the version number in **Settings > About**, then turn it on in **Settings > Playback**. A red **P2P on** badge stays on screen while it is on, and turning it off or closing Neovio stops all torrent traffic.
- **Settings > Advanced > Outside services** has a separate switch for each addon, media server, and service, and says what each one sees.
- Plex, Jellyfin, Emby, and Silo each get a different device ID, so they cannot match your device by it.
- A stream's login headers are no longer passed across service boundaries, including a transport downgrade or a port change. Local HTTP playback remains supported, and fixed public service APIs use HTTPS.
- Home's shared HTTP cache no longer retains private, no-store, or credentialed catalog responses. The old cache is retired on upgrade; eligible public rows still load quickly.
- Automatic subtitle sync asks OpenSubtitles only while its addon is installed and on.
- TMDB is not contacted when the build has no TMDB key.
- Release builds no longer write debug logs, which could name titles.

Your addons, Torbox, and any account you connect still see the titles or files you ask them for.

### Removed

- The bundled MPEG-H audio decoder, because its license is not compatible with the GPL. MPEG-H audio tracks now play only on devices that can decode them.
- IMDb ratings, the IMDb logo, and the episode ratings lookup, because IMDb allows its data only for non-commercial use. Ratings from TMDB, Trakt, MDBList's other providers, and your own media server stay, shown with a plain star. Titles keep their IMDb-style IDs, which addons need.
- The separate renderer for styled ASS/SSA subtitles, because its authors state no license. These subtitles still show, with simpler styling. The mpv player still shows them in full.
- One anime tracker from the built-in torrent tracker list.
- The Nuvio donation page and privacy policy link in **About**. NuvioTV is credited there and under **Licenses & Attribution**.

### Improved

**Opening the app**

- Home shows the last saved copy of each catalog right away and updates it when the addon answers. If the addon fails, the saved copy stays on screen.
- If an update would reorder the row you are on, it waits until you move to another row.
- Ready catalogs wait at most 1 second for Continue Watching, down from 5.
- The launch animation ends as soon as Home is ready.
- Builds without a crash reporting key no longer wait for crash reporting at startup.

**Scrolling Home (Modern layout)**

- Posters are loaded for a screen's width of cards in the next two rows, or one row on low-memory devices. Before, only one poster in the next row was loaded.
- Loading starts sooner after you stop moving: 120 ms, down from 240 ms.

**Starting a video**

- The 120 ms pause before playback now applies only when another player has just closed.

### Testing

- The Home, catalog, player, and Torbox tests pass, and the app installs and opens in an Android emulator.
- Not tested yet: a real TV device, video playback, and a real Torbox account. The speed changes have not been timed.
