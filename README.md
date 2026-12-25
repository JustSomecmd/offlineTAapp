# Mijn video's

An Android app to watch channels exported from [TubeArchivist](https://github.com/tubearchivist/tubearchivist), without TubeArchivist. The videos are in a folder on the phone or a USB drive, and that folder is all it needs: no server, no account, no internet.

The app is in Dutch and is called **Mijn video's** on the phone. It's made for people who only want to watch: channels, their videos, and a button to play them on the TV.

## Setting it up

1. Export the channels with the channel export of Tubedroid, on the `channel-export` branch of [JustSomecmd/findroid](https://github.com/JustSomecmd/findroid/tree/channel-export). It writes a folder called `TubeArchivist export`, which can be copied or moved anywhere afterwards.
2. Install the APK from this repository's Releases page. It needs Android 8 or newer.
3. Open the app and pick that folder. This is asked once.

A USB drive can be taken out and plugged in again: the app finds its videos when it's back.

## What it does

- Channels, each with its videos, Shorts, live streams and playlists, as far as it has them
- Search, in one channel or everywhere
- Goes on where a video was left, and lists those on the first page
- Playlists of one's own, with Watch later: **In afspeellijst zetten** on a video's page, or holding a video in a list. They can be played in order or shuffled, and changed from the menu on their page. Playlists play on by themselves, also on the TV. They're kept on the phone; the exported folder is never written to.
- Subtitles, when they were saved with the video
- Full screen, and skipping 10 seconds back and forward

## Playing on a TV

**Op tv kijken** (play on TV) lists the TVs on the same Wi-Fi, found in two ways:

- **Google Cast:** Chromecasts and TVs with Google Cast. The TV itself needs the internet for this, as it loads its player from Google.
- **DLNA (UPnP AV):** most other smart TVs. This needs no internet at all. On some TVs it has to be allowed in their settings. Subtitles aren't shown this way.

The phone gives the TV the video, so it has to stay on the Wi-Fi while it plays. It can be locked. What a TV can play differs: older ones may refuse newer kinds of video (AV1, VP9).

## Building

`./gradlew assembleRelease` with JDK 17. The Actions tab has:

- **Build:** compiles and tests every push.
- **Try it:** goes through the whole app on an emulator, with a made-up export and a pretend TV, and keeps screenshots.
- **Release:** builds a new version and puts it on the Releases page, by hand.

Releases are signed with your own key when the repository has these secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. Without them each release gets a key made for it alone, and Android then won't install a new version over the old one: the old one has to be removed first.
