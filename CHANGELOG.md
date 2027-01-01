# Changelog

Changes Neovio makes on top of [NuvioTV](https://github.com/NuvioMedia/NuvioTV).

## Unreleased

Based on NuvioTV 1.2.0 ([`0c6704a`](https://github.com/NuvioMedia/NuvioTV/commit/0c6704a1760bdb2508e5fb62b9cef907fead1364)). Changes made on 1 January 2027.

### Added

- **Connect Torbox with an API key.** The Torbox dialog has a new **Use API key** button next to the device sign-in. The key is checked with Torbox before it is saved.
- **Sources of your own.** Import a source list by link, or connect Jackett or Prowlarr, and every title fills with what they find and Torbox can play right away. Links can be pasted on your phone by scanning a code. Neovio comes without any source.
- **Files already in your Torbox** are listed on their movie or episode, also when no source is added.

### Changed

- **Add a source to play** opens the new Sources page instead of Addons, and connecting Torbox for the first time leads there.
- **Neovio has its own look.** New icon, TV banner, logo, and launch animation, in all six icon colors.
- The app, its web pages, and the names it gives to Plex, Jellyfin, Emby, and MDBList now say Neovio.
- The app ID is now `com.neovio.tv`. Neovio installs next to NuvioTV and next to older Neovio builds, and its settings start empty.
- The built-in updater looks for Neovio releases.
- Collections are exported as `neovio-collections.json`. Files exported from NuvioTV can still be imported.

### Removed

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
