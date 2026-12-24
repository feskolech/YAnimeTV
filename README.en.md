<p align="center"><a href="README.md">Русский</a> · <b>English</b></p>
<p align="center"><img src="docs/img/banner-en.webp" alt="YAnimeTV: anime on Android TV"></p>
<p align="center"><b>Anime on your TV: new episodes, catalog, schedule, and resume from where you stopped.</b><br>Built for a regular remote. No news, no comments, no extra screens.</p>
<p align="center"><a href="https://github.com/feskolech/YAnimeTV/releases/latest"><img src="docs/img/btn-en.png" width="250" alt="Download APK"></a></p>
<p align="center"><img src="https://img.shields.io/github/v/release/feskolech/YAnimeTV?style=flat-square&label=version&color=4A1220" alt="Version"> <img src="https://img.shields.io/badge/Android%20TV-7%2B-3DDC84?style=flat-square&logo=androidtv&logoColor=white" alt="Android TV 7+"></p>
<p align="center"><a href="#features">Features</a> · <a href="#installation">Installation</a> · <a href="#remote-control">Remote control</a> · <a href="#faq">FAQ</a></p>

> [!IMPORTANT]
> The app interface, descriptions, dubs and subtitles are in Russian. This page is in English so you can see what the project is and build on it.

## One app, two styles
<p align="center"><img src="docs/img/styles.webp" alt="Switching between the Manga and Cinema styles"></p>

**Cinema** (Кинозал) is dark and calm: the background follows the poster color, and the picture gets all the attention. **Manga** (Манга) is the opposite: slanted panels, halftone, huge numbers and speed lines. You switch styles in the settings, and your favorites and history stay in place.

<table><tr><th>Cinema</th><th>Manga</th></tr><tr><td width="50%"><img src="docs/img/k_home.webp" alt="Home, Cinema style"></td><td width="50%"><img src="docs/img/m_home.webp" alt="Home, Manga style"></td></tr><tr><td width="50%"><img src="docs/img/k_title.webp" alt="Title page, Cinema style"></td><td width="50%"><img src="docs/img/m_title.webp" alt="Title page, Manga style"></td></tr><tr><td width="50%"><img src="docs/img/k_sched.webp" alt="Schedule, Cinema style"></td><td width="50%"><img src="docs/img/m_sched.webp" alt="Schedule, Manga style"></td></tr></table>

<p align="center"><sub>Cinema themes: Poster color, Velvet, Night, OLED black, Morning.<br>Manga themes: Magazine, Pink volume, Mint volume, Night issue.</sub></p>

## Features
<table><tr><td width="33%" align="center" valign="top"><img src="docs/img/ic-sync.png" width="48" alt=""><br><b>Synced with the site</b><br><sub>Favorites and history shared with YummyAnime, usable offline</sub></td><td width="33%" align="center" valign="top"><img src="docs/img/ic-hd.png" width="48" alt=""><br><b>1080p and above</b><br><sub>Picks the source itself and works around dead servers</sub></td><td width="33%" align="center" valign="top"><img src="docs/img/ic-voice.png" width="48" alt=""><br><b>Voice search</b><br><sub>Or an on-screen Russian and English keyboard</sub></td></tr><tr><td width="33%" align="center" valign="top"><img src="docs/img/ic-cal.png" width="48" alt=""><br><b>Schedule</b><br><sub>What airs today and this week</sub></td><td width="33%" align="center" valign="top"><img src="docs/img/ic-skip.png" width="48" alt=""><br><b>Opening skip</b><br><sub>Plus autoplay of the next episode</sub></td><td width="33%" align="center" valign="top"><img src="docs/img/ic-up.png" width="48" alt=""><br><b>Built-in updates</b><br><sub>New versions install from the app</sub></td></tr></table>

<p align="center"><img src="docs/img/k_play.webp" width="80%" alt="Player"></p>

**Player**
- Choose the dub, quality, speed (0.75× to 2×) and episode without leaving the video.
- Kodik, CVH and Aksor sources. The app takes the one that has the quality you want and moves to another if a server goes silent.
- Dubs that exist only on Alloha open in its own player but use the same controls.
- Openings and endings are skipped with a button or automatically, and the next episode starts after a countdown.
- Remembers where you stopped and which dub you chose for each title.
- Unfinished episodes appear in the "Play Next" row on the TV home screen: press one and it starts right away.

**Home and title page**
- New episodes, "Continue watching", new in favorites, what airs today, and recommendations based on your favorite genres.
- All episodes in one grid: watched ones are filled in, and the current one fills up as you watch.
- Filler and recap episodes are marked with a dot, and the app can skip them if you like. Not every title has this data.
- Watch order for seasons and movies, similar titles, and the date of the next episode.

**Catalog and search**
- Ready-made picks such as "For a couple of evenings", "Movie night" and "For a laugh". Can't decide? Press "I'm feeling lucky".
- Your own filter: genres to include or exclude, exact year, length, rating and status. You can save a good set.
- Search by voice or with the on-screen keyboard.

**Schedule, announcements and profile**
- A week ahead by day and hour, plus a list of announced titles you can mark as awaited.
- Signing in to YummyAnime shares your favorites and history with the site. Offline changes are queued and sent later.
- Statistics: episodes and hours watched, and the genres you watch most.

**Make it yours**
- Four interface sizes, a menu with labels or icons only, and an on-screen clock.
- Default quality, seek step, speed and skip behavior.

## Installation
You need a TV or a box with Android TV or Google TV, Android 7 or newer. Pick whichever way suits you:

| Method | When it helps |
|---|---|
| [Downloader](#downloader) | You only have the TV |
| [Browser on the TV](#tv-browser) | A browser is already installed |
| [From your phone](#from-phone) | You'd rather not type an address with the remote |
| [USB drive](#usb-drive) | The TV has slow internet or no app store |
| [ADB](#adb) | You know what it is |

<a name="downloader"></a>
<details open>
<summary><b>Downloader</b></summary>

1. Install the **Downloader** app from Google Play on the TV.
2. Enter the address `yanimetv.feskolech.com/apk`.
3. Allow Downloader to install apps and press "Install".
</details>
<a name="tv-browser"></a>
<details>
<summary><b>Browser on the TV</b></summary>

1. Open any browser, for example **TV Bro**.
2. Go to `yanimetv.feskolech.com/apk` to download the latest version.
3. Open the downloaded file, allow the browser to install apps, and confirm.
</details>
<a name="from-phone"></a>
<details>
<summary><b>From your phone</b></summary>

1. Download the APK to your phone [from the release page](https://github.com/feskolech/YAnimeTV/releases/latest).
2. Install the same file transfer app on the phone and the TV, for example **Send files to TV** or **LocalSend**. Both devices must be on the same network.
3. Send the file to the TV, open it there and confirm the installation.
</details>
<a name="usb-drive"></a>
<details>
<summary><b>USB drive</b></summary>

1. Download the APK to a computer [from the release page](https://github.com/feskolech/YAnimeTV/releases/latest) and copy it to a USB drive.
2. Plug the drive into the TV and open the file with any file manager, for example **X-plore** or **File Commander**.
3. Allow the file manager to install apps and confirm.
</details>
<a name="adb"></a>
<details>
<summary><b>ADB</b></summary>

Turn on developer mode on the TV: Settings → About, then press the build number seven times. Allow network debugging. On your computer:

```
adb connect TV_ADDRESS
adb install -r YAnimeTV.apk
```
</details>

> [!TIP]
> Does the TV say that installing from unknown sources is blocked? That is normal for apps from outside the store. The permission goes to the program that opens the file: Downloader, the browser or the file manager. It is usually in Settings → Apps → Security & restrictions → Unknown sources.

You only do this once. After that YAnimeTV tells you about new versions and installs them, keeping your favorites and history.

## Remote control
| Button | In lists | During video |
|---|---|---|
| **OK** | Open | Pause and show the controls |
| **Hold OK** | Quick menu: watch, add to favorites, open the title page | |
| **◀ ▶** | Move to the next card | Seek; the longer you hold, the faster it goes |
| **▲** | Up | Show the controls |
| **▼** | Down | Go to episodes, dub and quality |
| **Channel + / −** | | Next and previous episode |
| **Back** | Back; twice on the home screen to exit | Hide the controls or leave |

## FAQ
<details>
<summary><b>Can I switch the interface to English?</b></summary>

Not yet. If you need it, say so in [Issues](https://github.com/feskolech/YAnimeTV/issues).
</details>
<details>
<summary><b>Why isn't it 1080p?</b></summary>

Not every dub has 1080p. The app picks a source for the quality you chose, and if there is none, uses the closest lower one. The quality button in the player shows what is available.
</details>
<details>
<summary><b>Why won't a title open?</b></summary>

Try again or choose another dub: the server may not have answered. A few rare titles exist only in players the app doesn't support.
</details>
<details>
<summary><b>What is the "Указатель" (Pointer) button in the player?</b></summary>

It appears for dubs from Alloha. That is an embedded third-party player, and it may show ads or its own menu. The button turns on a dot on the screen: arrows move it, OK clicks, Back returns the normal controls. The quality of these dubs is changed there too, under the gear icon.
</details>
<details>
<summary><b>Do I need an account?</b></summary>

No, you can watch right away. Signing in to YummyAnime is only needed to share favorites and history with the site.
</details>
<details>
<summary><b>Where is my data stored?</b></summary>

Favorites, history and settings are stored on the TV. Your password is not saved, only a sign-in token. The app has no analytics and no ads of its own: it talks to YummyAnime, the video players, the open Tenrai database for filler marks, and GitHub for updates.
</details>
<details>
<summary><b>It won't install over the old version</b></summary>

This happens with builds that were shared as files before the first release: they have a different signing key. Remove the old version and install the new one. If you were signed in, your favorites and history come back after you sign in again.
</details>
<details>
<summary><b>Does it work on phones?</b></summary>

Not yet: the interface is made for a remote and a big screen. If enough people want it, I'll make a phone version too. Tell me in [Issues](https://github.com/feskolech/YAnimeTV/issues) or add a 👍 to an existing request, so I can see how many of you need it.
</details>
<details>
<summary><b>I found a bug or have an idea</b></summary>

Write in [Issues](https://github.com/feskolech/YAnimeTV/issues), in English or Russian: your TV or box model, the app version, and what happened. A photo of the screen helps a lot.
</details>

## For developers
Kotlin, Jetpack Compose, Media3. You need JDK 21 and Android SDK 36. Copy `.env.example` to `.env` and put in the public token of your YummyAnime application.

```
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Release with your own key: `./gradlew :app:assembleRelease -PsigningProperties=/path/signing.properties`.

<p align="center"><sub>Data and video: YummyAnime. This is an unofficial app, not affiliated with the site.</sub></p>
