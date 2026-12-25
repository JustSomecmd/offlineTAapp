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
- Playlists of one's own, with Watch later: **In afspeellijst zetten** on a video's page, or holding a video in a list. They can be played in order or shuffled, and changed from the menu on their page. Playlists play on by themselves, also on the TV. They're kept on the phone.
- Marks videos as watched (**Bekeken**) when they were seen to the end, or by hand: on a video's page, or by holding a video in a list
- Keeps those playlists and what was watched in the exported folder too, when **Ook in de map opslaan** is turned on in the settings. It's off at first, and the folder is never written to without it.
- Subtitles, when they were saved with the video
- Full screen, and skipping 10 seconds back and forward

## Playing on a TV

**Op tv kijken** (play on TV) lists the TVs on the same Wi-Fi, found in two ways:

- **Google Cast:** Chromecasts and TVs with Google Cast. The TV itself needs the internet for this, as it loads its player from Google.
- **DLNA (UPnP AV):** most other smart TVs. This needs no internet at all. On some TVs it has to be allowed in their settings. Subtitles aren't shown this way.

The phone gives the TV the video, so it has to stay on the Wi-Fi while it plays. It can be locked. What a TV can play differs: older ones may refuse newer kinds of video (AV1, VP9).

## The file for other apps

With **Ook in de map opslaan** on, the app keeps `userdata.json` next to the export's `index.json`. Exporting again leaves it alone.

```json
{
  "format": "tubearchivist-channel-export-userdata",
  "version": 1,
  "updated": "2026-12-25T18:18:15.028207Z",
  "playlists": [
    {
      "playlist_id": "926feb12-0b60-4012-8b39-6fa2bd5bb906",
      "playlist_name": "Baking day",
      "watch_later": false,
      "updated": "2026-12-25T18:17:56.177Z",
      "playlist_entries": [{ "youtube_id": "…", "channel_id": "…" }]
    }
  ],
  "videos": [
    {
      "youtube_id": "…",
      "channel_id": "…",
      "watched": false,
      "position": 11.863,
      "duration": 60.0,
      "updated": "2026-12-25T18:18:01.646Z"
    }
  ]
}
```

- `playlists` are the ones made in the app, with their videos in order. At most one has `watch_later`.
- `videos` are the ones that were started or marked, the last one first. A video that isn't there was never watched. `position` and `duration` are in seconds, and a `position` of 0 means there's nothing to go on with.
- `updated` is when each of them changed last, and at the top when the file was written.
- The files of a video are in `channels/<channel_id>/videos/<youtube_id>/`.

It's written shortly after a change, once a minute while something plays, and when the app is left. The new file replaces the old one only once it's whole. When the file was written by another phone, or by this app before it was installed again, what's in it is taken in first: for a video the last change counts, and a playlist that's on both keeps the videos of both. Anything else that's added to the file is lost when the app writes it again.

## Building

`./gradlew assembleRelease` with JDK 17. The Actions tab has:

- **Build:** compiles and tests every push.
- **Try it:** goes through the whole app on an emulator, with a made-up export and a pretend TV, and keeps screenshots.
- **Release:** builds a new version and puts it on the Releases page, by hand.

Releases are signed with your own key when the repository has these secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. Without them each release gets a key made for it alone, and Android then won't install a new version over the old one: the old one has to be removed first.
