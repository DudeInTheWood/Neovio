# Third-party notices

Neovio is a modified version of NuvioTV (https://github.com/NuvioMedia/NuvioTV),
commit 0c6704a1760bdb2508e5fb62b9cef907fead1364, modified since 1 January 2027.
Both are licensed under the GNU General Public License v3.0 (`GPL-3.0.txt`).
Source code: https://github.com/DudeInTheWood/Neovio. There is no warranty.

The parts below keep their own licenses. License texts in this folder:
`GPL-3.0.txt`, `LGPL-2.1.txt`, `fonts_OFL-1.1.txt`, and `audio_sync_NOTICE.md`
(which includes the Apache License 2.0). The Usenet engine's notices are
packaged beside this folder; in the repository they are in `native/usenet/licenses`.

## Prebuilt files in the repository

These were built by the NuvioTV project, not by Neovio. "Origin" is what the
NuvioTV commit history or the file itself says. Where no exact source commit is
given, that history does not record one.

| File | License | Origin |
| --- | --- | --- |
| `lib-common`, `lib-datasource`, `lib-datasource-okhttp`, `lib-exoplayer`, `lib-exoplayer-hls`, `lib-extractor`, `lib-ui` | Apache-2.0 | AndroidX Media3 1.8.0, modified. Fork: https://github.com/halibiram/media (`lib-datasource` partly rebuilt from 7da81855e). Original: https://github.com/androidx/media |
| `lib-decoder-av1` | Apache-2.0 | Media3 AV1 extension with libgav1 (https://chromium.googlesource.com/codecs/libgav1) |
| `lib-decoder-ffmpeg` | GPL-3.0 (wrapper), LGPL-2.1-or-later (FFmpeg) | Built from `ffmpeg-decoder-downmix` in this repository with FFmpeg 7.0.2 (https://ffmpeg.org). Includes code adapted from Kodi; see `ffmpeg-decoder-downmix/NOTICE.md` |
| `lib-decoder-iamf` | Apache-2.0 (wrapper), BSD-3-Clause-Clear (libiamf) | Media3 IAMF extension with libiamf (https://github.com/AOMediaCodec/libiamf) |
| `lib-nuvio-engine-android` 0.1.9 | GPL-3.0 | https://github.com/NuvioMedia/nuvio-engine. Contains libtorrent 2.0.12 (BSD-3-Clause, https://libtorrent.org) |
| `nextlib-mediainfo-local` | GPL-3.0 | Modified build of https://github.com/anilbeesetti/nextlib with FFmpeg linked in |
| `nuvio-libass` | No license stated by its repository | https://github.com/NuvioMedia/nuvio-libass. Based on Plezy (GPL-3.0, https://github.com/edde746/plezy) and libass-android (MIT, https://github.com/peerless2012/libass-android); contains libass (ISC) |
| `quickjs-kt-android` 1.0.5-nuvio | Apache-2.0 (wrapper), MIT (QuickJS) | Modified build of https://github.com/dokar3/quickjs-kt using quickjs-ng |
| `DV7/libdovi` | MIT | https://github.com/quietvoid/dovi_tool |
| `native/usenet/prebuilt` | GPL-3.0 | https://github.com/NuvioMedia/nuvio-usenet-engine at the commit in `native/usenet/engine-source.json` |

NuvioTV also includes an MPEG-H decoder made from Fraunhofer software. Neovio
removed it because that license is not compatible with the GPL.

## Libraries downloaded by the build

| Library | License |
| --- | --- |
| CloudStream library, NiceHttp | GPL-3.0 |
| mpv-android-lib | MIT (wrapper). The mpv and FFmpeg libraries inside are built as GPL-3.0-or-later |
| sherpa-onnx | Apache-2.0, see `audio_sync_NOTICE.md` |
| AndroidX, Jetpack Compose, Media3, Kotlin, kotlinx, Ktor, Hilt, Guava, Retrofit, OkHttp, Moshi, Gson, Jackson, Coil, Lottie, Haze, Conscrypt, ZXing | Apache-2.0 |
| Markdown renderer | Apache-2.0 |
| Supabase Kotlin, jsoup, crypto-js, Sentry for Android | MIT |
| NanoHTTPD, RE2/J | BSD-3-Clause |

## Code and data inside the app

| Part | Origin |
| --- | --- |
| `core/player/dvmkv` | Adapted from AndroidX Media3, Apache-2.0. Notices are kept in each file |
| Audio subtitle sync, Silero VAD weights | See `audio_sync_NOTICE.md` |
| `CustomDefaultTrackNameProvider` | Ported from Just (Video) Player (https://github.com/moneytoo/Player), Unlicense |
| `StackBlur` in `BlurTransformation` | Based on the stack blur algorithm by Mario Klingemann |
| Inter, DM Sans, Open Sans | SIL Open Font License 1.1, see `fonts_OFL-1.1.txt` |
| IMDb ratings | IMDb Non-Commercial Datasets, for personal and non-commercial use only |

## Trademarks

Plex, Jellyfin, Emby, Silo, Trakt, Simkl, TMDB, IMDb, MDBList, Letterboxd,
MyAnimeList, Rotten Tomatoes, Metacritic, Premiumize, TorBox, and other names
and logos belong to their owners. Silo and the Silo mark are trademarks of Silo
Media L.L.C. Neovio uses them only to show which service a feature works with
and is not endorsed by any of them, or by the Nuvio team.
