<div align="center">

<img src="docs/assets/3-wavr-banner.jpg" alt="wavr: all the music, none of the noise" width="100%" />

# wavr

**Your music. Your wave.**

A free, open-source music player for **Android, Android TV and Windows**.
Your Spotify library with no ads, word-synced lyrics, and lossless / Hi-Res
playback — in a black-silver interface.

<a href="https://github.com/flamex111/wavr/releases/latest"><img src="https://img.shields.io/github/v/release/flamex111/wavr?style=for-the-badge&color=d6c39a&labelColor=0a0a0a&label=RELEASE" alt="Latest release" /></a>
<a href="https://github.com/flamex111/wavr/releases"><img src="https://img.shields.io/github/downloads/flamex111/wavr/total?style=for-the-badge&color=d6c39a&labelColor=0a0a0a&label=DOWNLOADS" alt="Downloads" /></a>
<img src="https://img.shields.io/badge/PLATFORM-ANDROID%20%7C%20TV%20%7C%20WINDOWS-d6c39a?style=for-the-badge&labelColor=0a0a0a" alt="Android, TV and Windows" />
<a href="LICENSE"><img src="https://img.shields.io/badge/LICENSE-GPL--3.0-8a8578?style=for-the-badge&labelColor=0a0a0a" alt="GPL-3.0" /></a>
<a href="https://discord.gg/s6CJGHwfEP"><img src="https://img.shields.io/badge/DISCORD-JOIN-d6c39a?style=for-the-badge&labelColor=0a0a0a" alt="Join the Discord" /></a>

<a href="https://flamex111.github.io/wavr/">Website</a> &nbsp;·&nbsp; <a href="#download">Download</a> &nbsp;·&nbsp; <a href="#screenshots">Screenshots</a> &nbsp;·&nbsp; <a href="#features">Features</a> &nbsp;·&nbsp; <a href="#whats-new">What's new</a> &nbsp;·&nbsp; <a href="#faq">FAQ</a> &nbsp;·&nbsp; <a href="https://discord.gg/s6CJGHwfEP">Discord</a> &nbsp;·&nbsp; <a href="#licence">Licence</a>

</div>

---

<a id="download"></a>

## ⬇️ Download

| Platform | Download | Version | Notes |
| --- | --- | --- | --- |
| 📱 **Android phone** | [**wavr-mobile-v1.11.78.apk**](https://github.com/flamex111/wavr/releases/download/v1.11.78/wavr-mobile-v1.11.78.apk) | [1.11.78](https://github.com/flamex111/wavr/releases/tag/v1.11.78) | Android 8.0+, about 103 MB |
| 📺 **Android TV** | [**wavr-tv-v1.11.78.apk**](https://github.com/flamex111/wavr/releases/download/v1.11.78/wavr-tv-v1.11.78.apk) | [1.11.78](https://github.com/flamex111/wavr/releases/tag/v1.11.78) | Sideload on Android TV, about 91 MB |
| 🪟 **Windows** | [**wavr-1.0.163.msi**](https://github.com/flamex111/wavr/releases/download/desktop-build-163/wavr-1.0.163.msi) · [wavr-1.0.163.exe](https://github.com/flamex111/wavr/releases/download/desktop-build-163/wavr-1.0.163.exe) | [1.0.163](https://github.com/flamex111/wavr/releases/tag/desktop-build-163) | About 661 MB, installs over older wavr |

All builds: [Releases](https://github.com/flamex111/wavr/releases) · Website with QR code: [flamex111.github.io/wavr](https://flamex111.github.io/wavr/)

### Install

**Android**
1. Download the APK above.
2. Open it and allow **"Install unknown apps"** for your browser or file manager when asked.
3. Done — updates arrive in-app after that. (Builds are CI-signed; a build signed with a different key must be installed fresh.)

**Android TV**
1. Download the TV APK and sideload it (USB drive or a file-transfer app).
2. Open wavr from the TV launcher — it has its own banner, splash and D-pad player controls.

**Windows**
1. Download the **MSI** (recommended) or EXE.
2. Installers are unsigned, so SmartScreen may warn: **More info → Run anyway**.
3. Close wavr before installing over an older version. The playback engine is bundled — nothing extra to install. Mac is coming.

---

<a id="screenshots"></a>

## 📸 Screenshots

Real captures straight off the phone — nothing here is a mock-up.

<div align="center">
<table>
<tr>
<td align="center"><img src="docs/assets/shots/home-1.11.jpg" width="200" alt="Home" /><br /><sub><b>Home</b> — circular Liquid Glass bar</sub></td>
<td align="center"><img src="docs/assets/shots/lossless.jpg" width="200" alt="Now playing in Hi-Res Lossless" /><br /><sub><b>Now playing</b> — Hi-Res Lossless</sub></td>
<td align="center"><img src="docs/assets/shots/lyrics.jpg" width="200" alt="Synced lyrics" /><br /><sub><b>Lyrics</b> — word-synced</sub></td>
</tr>
<tr>
<td align="center"><img src="docs/assets/shots/lockscreen.jpg" width="200" alt="Lock screen player" /><br /><sub><b>Lock screen</b> — synced lyric line</sub></td>
<td align="center"><img src="docs/assets/shots/playlist.jpg" width="200" alt="Playlist" /><br /><sub><b>Playlist</b> — Spotify import</sub></td>
<td align="center"><img src="docs/assets/shots/album.jpg" width="200" alt="Album page" /><br /><sub><b>Album page</b></sub></td>
</tr>
<tr>
<td align="center"><img src="docs/assets/shots/listen.jpg" width="200" alt="Listen together" /><br /><sub><b>Listen Together</b></sub></td>
<td align="center" colspan="2"><sub>Fresh Wrapped, Connect and Windows screenshots coming with the next captures.</sub></td>
</tr>
</table>
</div>

---

<a id="features"></a>

## ✨ Features

### 🎧 Lossless — Tidal & Qobuz
- Turn on **Tidal** or **Qobuz** in *Settings → Sources*, verify **once**, and matching tracks play in **Lossless / Hi-Res** quality automatically — in seconds, with a standard-quality fallback.
- Sessions are saved and renew quietly on their own; no repeated verification.
- Honest labels: wavr only shows "Lossless" or "Hi-Res" when the stream really is.

### 🎤 Lyrics that keep up
- **Word-synced lyrics** that load almost instantly, with translation and romanization.
- The current line follows you to the **lock screen**, the TV player and the Windows side panel.
- Share a lyric card as a story image.

### 🎁 Wrapped — your year in music, 3 styles
- **Spotify style** — a full-screen story: minutes count-up, genres, sound status, top-songs countdown, trading-card top artists, share card.
- **Apple Music style** — a clean Replay reel: milestone medals, top artist by month, All Time dashboard, highlight cards to share.
- **wavr style** — Obsidian black, champagne gold, frosted glass and SF type. The premium one, and the default.
- Built from your real listening stats. Nothing invented.

### 📱➡️🪟 Wavr Connect
- Play on Windows from your phone: open **Connect** on Windows for a code, enter it from the phone player's menu, and the song + queue jump across.
- Your phone becomes the remote — play/pause, next/previous, Windows volume.

### 📻 Smart Radio & Automix
- **Smart Radio** keeps similar songs coming when the queue ends — automatically, like the big apps, with lossless substitution.
- **Automix** blends track changes like a DJ, with an art transition to match.

### 🎬 Video that follows the song
- **Convert to video** switches to the real music video fast — full landscape on Windows — with synced lyrics on top.
- Animated album art (canvas) where a song has it, Best Part clips, and a Song/Video switch.

### 🪟 Windows desktop
- Krishna's own desktop app and theme: Obsidian dark / Bone light, frosted-glass panels and menus, phone-style art transitions.
- Side synced-lyrics panel, queue drawer, 3-dot track menu with every option, sleep timer with fade-out, Best Part, local files import, block artist/song, backup export/import, earbud EQ profiles.
- Player engine choice (FFmpeg default, mpv, JavaFX), robust in-app updates with retry/resume, keyboard shortcuts.

### 📺 Android TV
- Its own app: wavr logo, launcher banner and splash, visible previous/play/next D-pad controls, lyrics ready when Now Playing opens.

### 🧰 And the rest
- Spotify sign-in: your playlists and Liked Songs inside wavr, with lossless playback where a matching source is available.
- Search songs, videos, albums and artists in one list, no ads. Local files beside the online catalogue.
- Listen Together, equalizer, offline + liked auto-download, gapless/crossfade, sleep timer, widget, Chromecast, scrobbling, Drive backup.
- Liquid Glass circular bottom bar by default; an optional Apple-style lock-screen player with a big clock and working seek bar.

---

<a id="whats-new"></a>

## 🆕 What's new

### Android / TV 1.11.78
- **Lossless from the first note, direct opening** — a tap now resolves lossless / Hi-Res before the first note even for a cached track, so Monochrome FLAC plays instead of a cached standard-quality copy taking over mid-song (the first note may wait a few seconds while the lossless source is resolved). The static splash wordmark is gone: launch goes straight to the animated opening. Listening minutes and the Spotify device type are reworked again. Device test pending — none of this is confirmed until it is tested on a real phone.

### Android / TV 1.11.77
- **Spotishit process, opening and extensions** — the opening now writes the centred silver wavr wordmark with no white strip and no golden splash, a tap resolves and plays FLAC directly (the first note may wait a few seconds while the lossless source is resolved, the same trade Spotishit makes), convert-to-video shows the official video frame or a clean cover fallback (official lyrics video only if no official music video exists, else nothing), listening minutes count with Spotify showing the web/laptop-type device, and Extensions add to sources without verify or link prompts. Extensions that need a separate server link (NoteBurner/Ak1ra/Cyan type) still wait on that link, which is not part of the Spotishit code. Device test pending — none of this is confirmed until it is tested on a real phone.

### Android / TV 1.11.76
- **New opening, black-silver look** — the app opens with the centred cursive wavr wordmark being written, with a soft writing sound, and the whole app moves to a black-silver colour scheme. This round also targets listening minutes counting in the app and on Spotify, the convert-to-video frame and quality list, lossless Hi-Res actually playing with Monochrome visible, and Extensions doing real work. Device test pending — none of this is confirmed until it is tested on a real phone.

### Android / TV 1.11.75
- **Convert-to-video stream, working Extensions, winter icon** — convert-to-video now fetches the picture straight from the player endpoint the way Spotishit does (credit to Spotishit by obeliskbots, with permission; behaviour reimplemented), with the full quality list, keeping the official-video-only rule (official lyrics video only if no official music video exists, else nothing). Extensions rows are wired for real: SoundCloud is built in as a search source, SpotiFLAC / Lossless FLAC / FLAC Bridge Multi switch the lossless sources they name, and Lyrics Romanizer, Never Play, Blocks Demo (Poster player), Sunset Look, Fresh Home, Live Radio autoplay and Downloads Wi-Fi-only are real switches, while extensions wavr does not bundle (Sidify, Melzo, Culture, Ak1ra, Cyan) honestly say Add link. Listening history text is readable again, flipping the Discord "Spotify card" toggle re-sends the card at once with a matching preview, the winter snow falls heavier and smoother, and the launcher icon gets a winter version. Device test pending — none of this is confirmed until it is tested on a real phone.

### Android / TV 1.11.74
- **Listening history, Extensions, winter theme** — a Listening history page (Stats, Top artists, Top tracks and a timed History log) in the side panel and Library, an Extensions menu with Discover/Lossless/Search/Installed tabs and the important sources pre-installed, and a default-on winter snow and festive-lights theme (Settings > Appearance > Winter theme to turn it off). Search now waits out Spotify rate limits and retries instead of showing a busy error, the Discord card shows the real Spotify card by default with a toggle to bring back the wavr card, convert-to-video restores the video frame and quality button, mixing is checked across songs, and the back button returns to the previous song. Device test pending — none of this is confirmed until it is tested on a real phone.

### Android / TV 1.11.73
- **Spotishit process, end to end** — playback now follows the Spotishit process (from the friend's repo, with permission and credit): the Spotify track id is resolved before the Recents mirror runs, the mirror device registers the way Spotishit's does so Spotify shows the laptop/web-type device and the play counts, the Discord card button opens the exact Spotify track instead of a search, and convert-to-video resolves and plays the official video frame (official lyrics video only if no official music video exists, else nothing). Device test pending — check Jackpot in Spotify Recents with its count, the laptop icon, the Discord exact-track button, the convert-to-video frame, and that 52 Bars, Mood lyrics and search "52" still work.

### Android / TV 1.11.72
- **Recents count, convert frame, Discord logo** — the Spotify Recents mirror now runs off the Connect snapshot every second and starts as soon as the Spotify id resolves (before, it was only told on play/pause, skipped once with no id, and was never asked again, so no count landed); convert-to-video rejects square cover / art-track twins during resolve so the real official music video is picked, else the official lyrics video, else nothing; the Discord card small logo (wavr or Spotify, per the toggle) now comes from hosts Discord can fetch so the badge actually shows. App text and release notes are in English. Device test pending.

### Android / TV 1.11.71
- **Mirror back, search fixed, instant album art** — the Spotify Recents mirror option and its on-play wiring are restored (they were missing in 1.11.70, so the count never ran), search runs one cached/single-flight request with the official song first instead of duplicate requests tripping Spotify rate limits into empty results, convert-to-video retries stream resolves while keeping the official-video-only rule, the image cache survives updates so album art appears right away, and Discord settings gain a "Spotify logo on card" toggle (wavr badge by default). Whether each fix lands is confirmed only by device test — check Spotify Recents with the "mirror landed" log line, search "52" for 52 Bars first, the Winning Speech convert frame, instant art, and the Discord logo toggle both ways.

### Android / TV 1.11.70
- **Spotify Recents count, instant Home shelves** — plays now also count on Spotify with the Spotishit-style system (from the friend's repo, with permission and credit): a hidden Spotify Web Player page plays the song on command at barely-there muted volume, skips ads, pauses in step and retries up to three times, so Spotify Recents should show the played count like Spotishit. Home shelves come from a snapshot so Home opens instantly. Whether the count lands is confirmed only by device test — check Spotify Recents and the "mirror landed" log line.

### Android / TV 1.11.68
- **Discord login, Connect and video frame rework** — Discord login is reworked to land straight on your account with the playing card, Spotify Connect stays active alongside playback, convert-to-video shows the official video frame instead of stuck album art, Home opens faster with your Spotify profile photo, and album pages retry quietly instead of showing a timeout error.

### Android / TV 1.11.67
- **Discord login fixed, faster start** — Discord login now goes straight to your account and the playing card shows with album art, progress and a Play on Spotify button. Convert-to-video only plays the official music video (or official lyrics video), playlists show instantly from cache instead of a busy wait, Recently played shows when you listened, and the Explore tab is gone so the bottom bar responds right away.

### Windows 1.0.163
- The latest Windows build; desktop Spotify login is still sp_dc paste in Settings.
- Installs over an older wavr; close wavr first. Unsigned, so SmartScreen may warn.

### Android / TV 1.11.54
- **Lossless actually gets asked, artist pages open fast** — Spotify-matched songs no longer skip the Qobuz/Tidal/Monochrome lookup, sources are asked wherever they sit in your order, and the log now shows the direct lookup. Artist pages load in parallel with Albums / Singles & EPs / Compilations shelves, Recently played fills on Home and in its box, Spotify rate limits pace and retry instead of showing raw errors, and Discord's Listen on Spotify opens the exact track.

### Windows 1.0.146
- The same 1.11.54 updates on desktop, in wavr's own Obsidian theme; desktop Spotify login is still sp_dc paste in Settings.
- Installs over an older wavr; close wavr first. Unsigned, so SmartScreen may warn.

### Android / TV 1.11.52
- **Discord presence stays, 429s retry** — the Discord card no longer cancels when the quality line changes; artist pages and search wait out Spotify rate limits and retry instead of going empty. Tidal/Qobuz sessions renew silently instead of asking to verify, Getting things ready shows honest ticks, and the login sheet stays wavr black-gold.

### Windows 1.0.144
- The same 1.11.52 updates on desktop, in wavr's own Obsidian theme; desktop Spotify login is still sp_dc paste in Settings.
- Installs over an older wavr; close wavr first. Unsigned, so SmartScreen may warn.

### Android / TV 1.11.47
- **Premium Connect Spotify login** — real album art orbiting the wavr ring in SF Pro, bottom-sheet sign-in (email & password, email code on Spotify's own page; sign in once, no name page, no background popup), Spotify connected account row, Almost there toggles, then Getting things ready with honest source states and a soft Japanese zen flute loop (mute on the login screen).
- **Spotify catalogue that fills in** — live search as you type, Home and Explore shelves (Recently played, Charts, New releases, Trending and categories), your playlists and Liked Songs as a normal playlist. Official video only — no extra login anywhere. Sources show FLAC Bridge Multi, Qobuz, Tidal and Monochrome with Hi-Res badges; downloads happen only when you press download.

### Windows 1.0.137
- The same Spotify catalogue, search and Home/Explore updates on desktop, official video only; desktop Spotify login is still sp_dc paste in Settings.
- Installs over an older wavr; close wavr first. Unsigned, so SmartScreen may warn.

### Android / TV 1.11.46
- **Connect Spotify** — welcome is name, then Connect your Spotify account (email & password, email sign-in code, all on Spotify's own login page; sign in once, session re-minted silently), Almost there optional toggles with no background popup, then Getting things ready with honest source states. Home shelves: Recently played, Top artists & tracks, Charts, New releases for you, Popular radio. Library recents with Liked pinned first. Signed-out Home/Explore/Library/Search/Radio present Spotify only, never a fallback catalogue; the official-video convert rule is unchanged.

### Windows 1.0.134
- The same Spotify-presented catalogue on desktop: signed-out Home/Search show Spotify sign-in/sections only (Recently played, Top artists & tracks, Charts, New releases for you); desktop Spotify login is still sp_dc paste in Settings.
- Installs over an older wavr; close wavr first. Unsigned, so SmartScreen may warn.

### Android / TV 1.11.42
- **Monochrome lossless and video lyrics** — slow Monochrome searches no longer miss the upgrade window, and lyrics stay in sync in video mode.

### Windows 1.0.131
- The same shared Monochrome lossless and video-lyrics updates on desktop, in wavr's own Obsidian theme.
- Installs over an older wavr; close wavr first. Unsigned, so SmartScreen may warn.

### Android / TV 1.11.41
- **Monochrome lossless** — a slow-but-found FLAC is no longer discarded; it keeps its cache and retries, with less early-track bandwidth contention, so lossless can still take over instead of staying on opus.

### Windows 1.0.130
- The same shared Monochrome lossless updates on desktop, in wavr's own Obsidian theme.
- Installs over an older wavr; close wavr first. Unsigned, so SmartScreen may warn.

### Android / TV 1.11.40
- **Playback hotfix** — expired stream links are no longer handed to the player, streams that get refused retry preferring IPv4, and slow-starting songs warm up a second source alongside the first (playback ideas reimplemented in wavr's own code).
- **UI glitch fix** — the white sheet that overlapped page transitions, search and Settings is gone, and the REPLAY pill no longer loops its letters.

### Windows 1.0.129
- The same shared playback-hotfix updates on desktop, in wavr's own Obsidian theme.
- Installs over an older wavr; close wavr first. Unsigned, so SmartScreen may warn.

### Android / TV 1.11.39
- **Official video and smoother playback** — Bulleya official-only video selection (official MV first, then official lyrics video), plus Barbaad lag/buffer/seek and long-press fixes.
- **Video and queue** — video minimize/expand glitch fix, wavr side panel, and a playlist queue fix.

### Windows 1.0.126
- The same shared official-video, playback and queue updates on desktop, in wavr's own Obsidian theme.
- Installs over an older wavr; close wavr first. Unsigned, so SmartScreen may warn.

### Android / TV 1.11.38
- **Official video, quality and lyrics** — official-video selection fixes, steadier HD video quality, and lyric-sync fixes.
- **Lossless playback and sessions** — Monochrome FLAC playback and Tidal/Qobuz session-renewal fixes.

### Windows 1.0.123
- The same shared official-video, quality, lyrics and lossless updates on desktop, in wavr's own Obsidian theme.
- Installs over an older wavr; close wavr first. Unsigned, so SmartScreen may warn.

### Android / TV 1.11.37
- **Animated album art and Monochrome lossless** — fixes for animated cover art getting stuck on “searching”, and for Monochrome FLAC upgrades not taking over playback.

### Windows 1.0.121
- The same shared animated-art and Monochrome updates on desktop, in wavr's own Obsidian theme.
- Installs over an older wavr; close wavr first. Unsigned, so SmartScreen may warn.

### Android / TV 1.11.36
- **Sharper album-art loop and video** — higher-quality streams for the animated cover loop and video playback, so HD looks less blurry.
- **Monochrome lossless** — further session handling fixes so the playback session can start.

### Windows 1.0.120
- The same shared quality and Monochrome updates on desktop, in wavr's own Obsidian theme.
- Installs over an older wavr; close wavr first. Unsigned, so SmartScreen may warn.

### Android / TV 1.11.35
- **Poster theme, easy to find** — Player theme now sits at the top of Settings → Appearance, with Poster as the second option.
- **Lyrics sync and Monochrome lossless** — video-mode lyric timing and Monochrome session handling fixes.

### Windows 1.0.119
- The same shared Poster, lyrics and Monochrome updates on desktop, in wavr's own Obsidian theme.
- Installs over an older wavr; close wavr first. Unsigned, so SmartScreen may warn.

### Android / TV 1.11.34
- **Poster player style** — a new Poster theme for the player (Settings → Appearance → Player theme → Poster), inspired by ReChord.

### Windows 1.0.118
- The same Poster player style on desktop, in wavr's own Obsidian theme.
- Installs over an older wavr; close wavr first. Unsigned, so SmartScreen may warn.

### Android / TV 1.11.33
- **Official video, from the artist's own list** — convert-to-video now checks the artist's Videos shelf first, so the real official video (or the official lyrics video when there is no music video) plays instead of a third-party upload.
- **Search puts the official song first** — the original track ranks above sped-up, slowed, karaoke and cover versions.
- **Monochrome lossless, convert lyrics sync and cover fallback** — session handling, mid-song convert-to-video lyric sync, and no blank cover when a video frame is late.

### Windows 1.0.117
- The same shared official-video, search and lyrics updates on desktop, in wavr's own Obsidian theme.
- Installs over an older wavr; close wavr first. Unsigned, so SmartScreen may warn.

### Android / TV 1.11.16
- **Album art loading** — cover art loads reliably again instead of staying blank or stale.
- **Animated art, faster** — animated / 3D art arrives without the long wait.
- **5–6 second clip fallback** — where a song has no animated or 3D art, a short Spotify-style clip from the song's video plays in its place.

### Windows 1.0.90
- The same shared album-art and canvas updates on desktop, in wavr's own Obsidian theme.
- Installs over an older wavr; close wavr first. Unsigned, so SmartScreen may warn.

### Android / TV 1.11.9
- **Full-screen album art is back** — animated Apple Music / Spotify clips fill the player, with an Animated | Simple art option in Settings.
- **No more stale art** — the cover always matches the song; high-res covers for video tracks, local files show their own embedded cover.
- **Convert to video fixed** — official video only, no thumbnail flash, retry instead of a permanent "not available".
- **Sessions stay signed in** — Tidal/Qobuz renew quietly instead of expiring mid-song.
- **Artist pages** show the artist's own releases only.

### Windows 1.0.67
- The same full-screen art, stale-art, video and session fixes on desktop, in wavr's own Obsidian theme.
- Animated | Simple art option in Settings; high-res covers with fallback.
- Automix models bundled in the installer — no separate download. Installs over an older wavr.

<details>
<summary><b>1.11.7 / Windows 1.0.63</b></summary>

### Android / TV 1.11.7
- **Lyrics, lrc.red first** — every provider is searched, with the last fallback only when nothing else answers.
- **Convert to video, official only** — no third-party covers, starts instantly without a thumbnail flash.
- **Animated clips found again** — Canvas search fixed, clips loop; album art changes instantly on next.
- **Lossless that stands alone** — Tidal works without Qobuz; Qobuz sessions no longer expire in minutes.
- **New: Monochrome FLAC** lossless source, independent of Tidal/Qobuz.
- **New: Smart Crossmix** — transition styles, length presets and DJ stunts in Player Settings; art transitions on by default.

### Windows 1.0.63
- The same lyrics/video/canvas/lossless fixes on desktop, in wavr's own Obsidian theme.
- ByTune extras: keyboard shortcuts, mini player with synced lyric, fullscreen visualizer, output-device picker, playlist import/export.
- Looper/Songsta extras: per-song EQ presets, lyrics-line search, smart playlist rules, library dedup report.
- Automix models bundled in the installer — no separate download.

</details>

<details>
<summary><b>1.11.4 / Windows 1.0.54</b></summary>

### Android / TV 1.11.4
- **Spotify Wrapped, fully animated** — ripple-wave story, count-up minutes, trading-card top artists, countdown; Apple Music Replay reel and the premium wavr glass/SF style alongside.
- **Album art transition fixed** — tapping next with animated art playing swaps instantly, no stale or late-reversed artwork.
- **Lossless honesty** — if a Tidal/Qobuz session truly expires, wavr says "verify again" instead of sitting on "Upgrading quality"; single-version matches accepted.
- **Menu back in original order**, animated-clip status always shown ("No animated clip found for this song" when there is none).
- **Backup onboarding** — "Keep your Wrapped safe" Drive backup step, auto-restore on reinstall, exports named `wavr-backup-…`.

### Windows 1.0.54
- **Animated Spotify Wrapped** on desktop too, with the premium wavr glass style.
- Everything from 1.0.53: Wrapped in 3 styles, Wavr Connect receiver, frosted-glass menus, sleep timer, Best Part, story share, local import, block, backup, AutoEq profiles.

</details>

<details>
<summary><b>1.11.3 / Windows 1.0.53</b></summary>

### Android / TV 1.11.3
- **Lossless in seconds** — Tidal/Qobuz sessions renew properly, no more repeated verification, quality upgrade no longer takes half the song.
- **Lyrics instantly** — the first good answer applies right away instead of waiting on slow providers.
- **Wrapped in 3 styles** — Spotify story, Apple Music Replay reel, and the premium wavr style.
- **Wavr Connect** — send playback to Windows and remote-control it from the phone.
- Full 3-dot player menu (Upgrade quality, Lyrics, Best Part, animated art, Equalizer, Listen Together…), animated-art menu fixed.

### Windows 1.0.53
- **Wrapped in 3 styles** on desktop too, with save-card-image sharing.
- **Wavr Connect** receiver + remote control, frosted-glass menus, phone-style art transitions.
- Sleep timer, Best Part, lyrics story share, liked auto-download, lyrics translation/romanization, local files import, block artist/song, backup export/import, AutoEq earbud profiles.
- Everything from 1.0.50: pause fixed, robust model/update downloads, landscape convert-to-video, side lyrics, glass finish, player-engine choice.

</details>

<details>
<summary><b>Older releases (1.0.15 – 1.11.2 / Windows 1.0.50)</b></summary>

**Android**
- **1.11.2**: iPhone-style lock-screen clock, working lock seek bar, quiet Tidal/Qobuz session renewal, much faster lyrics, fast convert-to-video with synced video lyrics, update popup fixed; TV logo/banner/splash, visible transport buttons, ready lyrics.
- **1.11.1**: Liquid Glass bar by default, faster automatic lossless, faster lyrics, Smart Radio, Spotify playlists queue properly, lock-screen player off by default.
- **1.11.0**: Tidal/Qobuz lossless arrives (verify once in Settings → Sources), Apple-style lock screen with tap-to-expand synced lyrics, smooth art transitions. Verified on the owner's phone: Hi-Res Lossless playing.
- **1.0.15 – 1.0.26**: in-app updater fixes, Song/Video switch and convert-to-video groundwork, lock-screen player, "Hide AI songs" (community [AiSList](https://github.com/Override92/AiSList), fetched at runtime, credited in NOTICE), artwork dissolve on track change. Several of these were CI builds marked unverified at the time.

**Windows**
- **1.0.50**: pause no longer skips tracks, one song at a time, robust Automix-model and update downloads (retry/resume), 3-dot menu, full landscape video, side synced-lyrics panel, glass/blur theme, player-engine choice, versions increase so it installs over older wavr.

</details>

---

<a id="faq"></a>

## ❓ FAQ

**Is wavr free?**
Yes — free and open source under GPL-3.0. No ads, no account needed to listen.

**Where does the music come from?**
Your Spotify library is the catalogue. Matching tracks play lossless / Hi-Res where a source is available, with a standard-quality fallback otherwise. wavr does not host music itself; Spotify sign-in brings your playlists and Liked Songs into wavr.

**How do I turn on lossless?**
*Settings → Sources* → turn on Tidal or Qobuz → finish the one-time verification. After that it just works and renews itself.

**Why does Windows warn about the installer?**
The installers are unsigned, so SmartScreen asks first: *More info → Run anyway*.

**Can I play on Windows from my phone?**
Yes — Wavr Connect: code on Windows, enter it on the phone, playback and queue move across.

**Does the desktop play lossless yet?**
Not yet — desktop has the Tidal/Qobuz sources and saved sessions in Settings; lossless playback substitution is phone/TV for now.

---

<a id="build"></a>

## 🛠️ Build from source

```
git clone https://github.com/flamex111/wavr
cd wavr
./gradlew assembleProdRelease
```

The wavr look is applied by the `Build wavr APK` workflow (`.github/workflows/build-wavr.yml`) on top of the source in this repository before it builds. Debug builds from the plain source keep the plain look.

---

<a id="support"></a>

## 💬 Support & community

- 🐛 Found a bug or want a feature? [Open an issue](https://github.com/flamex111/wavr/issues) with your Android/Windows version and what you tapped.
- 💬 Join the [Discord](https://discord.gg/s6CJGHwfEP) for release news and help.
- 🌐 Website: [flamex111.github.io/wavr](https://flamex111.github.io/wavr/)

---

<a id="licence"></a>

## 📄 Licence

wavr is free software under the **GNU General Public License v3.0**. See [NOTICE.md](NOTICE.md), [ADDITIONAL.md](ADDITIONAL.md) and [LICENSE](LICENSE). The Windows build includes work by Krishna Vijay. Anything you build from this repository stays under GPL-3.0 and keeps these notices.

wavr is not affiliated with Spotify. Use it at your own discretion and follow the terms of the services you sign in to.

## Disclaimer

wavr is an independent, non-commercial project made by its contributors, under the GPL-3.0 licence. It is not made, endorsed or sponsored by Spotify, Last.fm or any music label or artist, and all names and logos belong to their owners.

wavr does not host, store or sell any music. Songs, album art and lyrics come from third-party services at the moment you play them, and what you can hear depends on those services and on your own account and country. You are responsible for following the terms of every service you sign in to and the copyright rules where you live. The software comes with no warranty, as the GPL says, and the contributors are not liable for how it is used.
