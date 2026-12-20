# Abdii TV Pro Plus
Android TV IPTV application source.

Features added:
- XMLTV EPG parsing and current programme label; EPG URL dialog and now-on display.
- Favourite channels, stored preferences; favourite category and star toggles.
- Channel search (names, groups, current programme titles).
- Sorting: default, alphabetic, group, favourites-first.
- Automatic logo retrieval from M3U tvg-logo metadata.
- M3U import by URL or file.
- Xtream Codes API login using server URL + username + password.
- Loads live streams, VOD movies, and series separately; resolves category IDs through the provider's category endpoints when available.
- Series cards open the provider's series-info API and list playable episodes.
- ExoPlayer playback and remote/back navigation.
- Arabic UI with supplied brand logo/banner.

Build: open in Android Studio, Gradle sync, Build > Build APK(s).
This is source, not a compiled APK. Provider-specific authentication/header requirements may need adaptation. The source was reviewed and updated, but an APK build still needs to be run in GitHub Actions to verify compilation and test against the provider's server. Only use IPTV services and playlists authorized for you.


## Build APK in cloud (GitHub Actions)
1. Create a GitHub repository and upload this project folder's contents.
2. Open the repository's Actions tab.
3. Run `Build Abdii TV APK` (or push to main/master).
4. Download the `AbdiiTV-debug-apk` artifact from the completed workflow.

The workflow is included at `.github/workflows/android-apk.yml`. This environment has no Android SDK/Gradle installation, so APK compilation cannot be performed locally in this session.
