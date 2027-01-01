# Changelog

Changes Neovio makes on top of [NuvioTV](https://github.com/NuvioMedia/NuvioTV).

## Unreleased

Based on NuvioTV 1.2.0 ([`0c6704a`](https://github.com/NuvioMedia/NuvioTV/commit/0c6704a1760bdb2508e5fb62b9cef907fead1364)). Changes made on 1 January 2027.

### Added

- **Connect Torbox with an API key.** The Torbox dialog has a new **Use API key** button next to the device sign-in. The key is checked with Torbox before it is saved.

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
