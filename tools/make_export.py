#!/usr/bin/env python3
"""Makes a small export like Tubedroid's, with generated videos, to try the app with."""
import json
import os
import subprocess
import sys

OUT = os.path.join(sys.argv[1], "TubeArchivist export")

CHANNELS = [
    ("UCgarden", "The Quiet Garden", "0x4F7F52", [
        ("Planting tomatoes from seed, step by step", "2025-04-12", 1_284_334, "videos"),
        ("What to do in the garden in June", "2025-06-01", 482_110, "videos"),
        ("Ten flowers that come back every year", "2024-09-18", 3_920_771, "videos"),
        ("Pruning roses without fear", "2024-02-25", 91_200, "videos"),
        ("A small pond in one weekend", "2023-05-07", 740_002, "videos"),
        ("Tomato tip in 20 seconds", "2025-07-02", 5_120_000, "shorts"),
    ]),
    ("UCbaking", "Bread & Butter", "0xB07A3B", [
        ("No-knead bread for beginners", "2025-01-15", 8_120_455, "videos"),
        ("Why your cake sinks in the middle", "2024-11-03", 640_118, "videos"),
        ("Christmas cookies, live", "2024-12-20", 55_020, "streams"),
    ]),
    ("UCtrains", "Slow Trains", "0x3F5F8A", [
        ("Across the Alps in a sleeper train", "2022-08-30", 1, "videos"),
    ]),
]


def ffmpeg(*args):
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", *args], check=True)


def write(path, value):
    with open(path, "w", encoding="utf-8") as file:
        json.dump(value, file, ensure_ascii=False, indent=2)


index = []
for number, (channel, name, color, videos) in enumerate(CHANNELS):
    folder = os.path.join(OUT, "channels", channel)
    os.makedirs(os.path.join(folder, "videos"))
    ffmpeg("-f", "lavfi", "-i", f"gradients=s=1280x360:c0={color}:c1=0xF2E3C9:x0=0:y0=0:x1=1280:y1=360",
           "-frames:v", "1", f"{folder}/banner.jpg")
    if number != 2:
        ffmpeg("-f", "lavfi", "-i", f"gradients=s=400x400:c0=0xF2E3C9:c1={color}", "-frames:v", "1",
               f"{folder}/thumb.jpg")
    write(f"{folder}/channel.json", {
        "channel_id": channel, "channel_name": name, "channel_tags": ["never shown"],
        "export": {"banner": "banner.jpg", "thumb": "thumb.jpg" if number != 2 else None,
                   "tvart": None, "aggs": {}, "nav": {}},
    })
    listed = []
    for at, (title, date, views, kind) in enumerate(videos):
        video = f"{channel[2:]}{at:05d}"[:11]
        place = os.path.join(folder, "videos", video)
        os.makedirs(place)
        size = "360x640" if kind == "shorts" else "640x360"
        ffmpeg("-f", "lavfi", "-i", f"testsrc2=s={size}:r=24:d=60", "-f", "lavfi", "-i",
               "sine=frequency=330:duration=60", "-c:v", "libx264", "-preset", "veryfast",
               "-pix_fmt", "yuv420p", "-c:a", "aac", "-shortest", f"{place}/video.mp4")
        ffmpeg("-f", "lavfi", "-i",
               f"gradients=s=1280x720:c0={color}:c1=0x{(at * 40 + 60) % 255:02X}A0{(at * 70) % 255:02X}:seed={at + 3}",
               "-frames:v", "1", f"{place}/thumb.jpg")
        with open(f"{place}/subtitle.en.user.vtt", "w", encoding="utf-8") as file:
            file.write("WEBVTT\n\n00:00:00.000 --> 00:01:00.000\nHello from the subtitles\n")
        details = {
            "youtube_id": video, "title": title, "published": f"{date}T00:00:00+00:00",
            "vid_type": kind, "tags": ["never", "shown"], "media_size": 1,
            "description": "In this video we go through everything you need, one step at a time.\n\n"
                           "You will need:\n- a sunny spot\n- good soil\n- a little patience\n\n"
                           "Thank you for watching!",
            "stats": {"view_count": views, "like_count": 1}, "player": {"duration": 60, "watched": True},
            "channel": {"channel_id": channel},
            "export": {"media": f"videos/{video}/video.mp4", "media_bytes": 1,
                       "thumbnail": f"videos/{video}/thumb.jpg",
                       "subtitles": [{"lang": "en", "name": "English", "source": "user",
                                      "file": f"videos/{video}/subtitle.en.user.vtt"}],
                       "similar": []},
        }
        write(f"{place}/video.json", details)
        listed.append({key: value for key, value in details.items() if key != "channel"})
    # The last channel's export was stopped before its list was written
    if number != 2:
        write(f"{folder}/videos.json", listed)
    entries = [{"youtube_id": item["youtube_id"]} for item in listed[:3]]
    write(f"{folder}/playlists.json", [
        {"playlist_id": "PL1", "playlist_name": "Start here", "playlist_entries": entries,
         "export": {"thumbnail": None}}] if number == 0 else [])
    index.append({"channel_id": channel, "channel_name": name, "path": f"channels/{channel}",
                  "exported": "2026-12-25T10:00:00Z" if number != 2 else None,
                  "complete": number != 2, "videos": len(videos) if number != 2 else 0, "bytes": 1,
                  "problems": []})
write(f"{OUT}/index.json", {"format": "tubearchivist-channel-export", "version": 1,
                            "ta_version": "v0.6.1", "updated": "2026-12-25T10:00:00Z",
                            "channels": index})
