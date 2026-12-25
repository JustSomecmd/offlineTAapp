#!/usr/bin/env python3
"""Goes through the app on a connected emulator, and stops at the first thing that isn't there."""
import base64
import json
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ElementTree

EXPORT, SHOTS = sys.argv[1], sys.argv[2]
APP = "io.github.justsomecmd.savedvideos"
APKS = "app/build/outputs/apk"
os.makedirs(SHOTS, exist_ok=True)


def adb(*args, check=True):
    return subprocess.run(["adb", *args], check=check, capture_output=True).stdout.decode(errors="replace")


def shell(command, check=False):
    return adb("shell", command, check=check)


def nodes():
    for _ in range(5):
        shell("uiautomator dump /sdcard/ui.xml")
        text = shell("cat /sdcard/ui.xml")
        try:
            return list(ElementTree.fromstring(text[text.index("<?xml"):]).iter("node"))
        except (ValueError, ElementTree.ParseError):
            time.sleep(1)
    return []


def find(words, exact=False, last=False):
    for node in reversed(nodes()) if last else nodes():
        for value in (node.get("text", ""), node.get("content-desc", "")):
            if value.lower() == words.lower() or (not exact and words.lower() in value.lower()):
                left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
                return (left + right) // 2, (top + bottom) // 2
    return None


def wait(words, seconds=25, exact=False):
    end = time.time() + seconds
    while time.time() < end:
        place = find(words, exact)
        if place:
            return place
        time.sleep(0.5)
    shot("missing")
    seen = [n.get("text") or n.get("content-desc") for n in nodes()]
    print(adb("logcat", "-d", "-t", "400"))
    sys.exit(f"'{words}' never showed. On screen: {[s for s in seen if s]}")


def tap(words, exact=False, seconds=25):
    x, y = wait(words, seconds, exact)
    shell(f"input tap {x} {y}")
    time.sleep(1.2)


def tap_channel(name):
    """From the first page, where videos to continue say their channel's name above it too."""
    wait(name)
    x, y = find(name, exact=True, last=True)
    shell(f"input tap {x} {y}")
    time.sleep(1.2)


def scroll(down=True):
    shell("input swipe 540 1700 540 700 400" if down else "input swipe 540 900 540 1900 400")
    time.sleep(1.2)


def back():
    shell("input keyevent BACK")
    time.sleep(1.2)


count = 0


def shot(name):
    global count
    count += 1
    path = f"{SHOTS}/{count:02d}-{name}"
    with open(f"{path}.png", "wb") as file:
        file.write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    if os.environ.get("SHOTS_IN_LOG"):
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", f"{path}.png", "-vf",
                        "scale='if(gt(iw,ih),760,380)':-1", "-q:v", "6", f"{path}.jpg"], check=True)
        with open(f"{path}.jpg", "rb") as file:
            data = base64.b64encode(file.read()).decode()
        for at in range(0, len(data), 4000):
            print(f"SHOT {count:02d}-{name} {data[at:at + 4000]}")
    sys.stdout.flush()


def install(kind):
    adb("install", "-r", f"{APKS}/{kind}/app-{kind}.apk")


# Android's own explanation of full screen would cover the page
shell("settings put secure immersive_mode_confirmations confirmed")
# As would another app that a slow emulator makes wait
shell("settings put global hide_error_dialogs 1")

# Everything a first-time user does
install("release")
shell("mkdir -p /sdcard/Movies")
adb("push", os.path.join(EXPORT, "TubeArchivist export"), "/sdcard/Movies/")
shell(f"am start -n {APP}/.MainActivity")
wait("Waar staan je video")
shot("welcome")
tap("Map kiezen", exact=True)
wait("Movies", exact=True)
shot("picker")
tap("Movies", exact=True)
tap("TubeArchivist export")
tap("Use this folder")
tap("Allow", exact=True)
wait("The Quiet Garden")
time.sleep(2)
shot("home")
tap("The Quiet Garden")
wait("Nieuwste eerst")
time.sleep(2)
shot("channel")
tap("Afspeellijsten", exact=True)
wait("Start here")
shot("playlists")
tap("Video’s", exact=True)
tap("What to do in the garden")
wait("Op tv kijken")
time.sleep(4)
shot("watching")
# The controls hide by themselves, and stay while it's paused
shell("input tap 540 432; sleep 1; input tap 540 432")
wait("Afspelen", exact=True)
shot("controls")
tap("10 seconden vooruit")
tap("Ondertiteling", exact=True)
shot("subtitles")
tap("Engels", exact=True)
time.sleep(1)
tap("Afspelen", exact=True)
time.sleep(5)
shot("subtitles-on")
shell("input tap 540 432; sleep 1; input tap 540 432")
tap("Volledig scherm", exact=True)
time.sleep(3)
shot("fullscreen")
back()
wait("Op tv kijken")
tap("Op tv kijken")
time.sleep(4)
shot("tv")
back()
back()
wait("Nieuwste eerst")
back()
wait("Verder kijken")
time.sleep(1)
shot("home-again")
tap_channel("Slow Trains")
wait("Across the Alps")
shot("stopped-export")
back()
tap("Zoeken", exact=True)
shell("input text 'cake'")
wait("Why your cake sinks")
shot("search")

# Playlists of one's own
tap("Why your cake sinks")
tap("In afspeellijst zetten")
wait("Later kijken")
tap("Nieuwe afspeellijst", exact=True)
shell("input text 'Baking%sday'")
tap("Opslaan", exact=True)
wait("Baking day")
tap("Later kijken")
time.sleep(1)
shot("save")
tap("Klaar", exact=True)
back()
back()
wait("Mijn afspeellijsten")
tap_channel("Bread & Butter")
tap("No-knead bread")
tap("In afspeellijst zetten")
tap("Baking day")
tap("Klaar", exact=True)
back()
back()
wait("Mijn afspeellijsten")
time.sleep(1)
shot("home-playlists")

# Kept in the export's folder too, for other apps
FILE = "/sdcard/Movies/TubeArchivist export/userdata.json"


def shared(what, seconds=15):
    """Waits until the file is how [what] wants it."""
    end = time.time() + seconds
    while True:
        text = shell(f"cat '{FILE}'")
        try:
            data = json.loads(text)
            if what(data):
                return
        except ValueError:
            pass
        if time.time() > end:
            shot("missing")
            print(shell("ls -la '/sdcard/Movies/TubeArchivist export'"))
            print(adb("logcat", "-d", "-t", "400"))
            sys.exit(f"The file isn't what it should be: {text}")
        time.sleep(1)


def seen(data):
    return {video["youtube_id"] for video in data["videos"] if video["watched"]}


def hold(words):
    x, y = wait(words)
    shell(f"input swipe {x} {y} {x} {y} 900")
    time.sleep(1.2)


tap("Instellingen")
shot("settings")
tap("Ook in de map opslaan")
shared(lambda data: [p["playlist_name"] for p in data["playlists"]] == ["Baking day", "Later kijken"]
       and len(data["playlists"][0]["playlist_entries"]) == 2 and data["videos"])
shot("settings-on")
print(shell(f"cat '{FILE}'"))
tap("Sluiten", exact=True)

# Watched or not, by holding a video and on its page
scroll()
tap_channel("The Quiet Garden")
hold("Planting tomatoes")
before = json.loads(shell(f"cat '{FILE}'"))
tap("Bekeken", exact=True)
shot("hold")
tap("Klaar", exact=True)
wait("Bekeken", exact=True)
shot("watched")
shared(lambda data: len(seen(data)) == len(seen(before)) + 1)
tap("Planting tomatoes")
tap("Als niet bekeken markeren")
wait("Als bekeken markeren")
shared(lambda data: seen(data) == seen(before))
tap("Als bekeken markeren")
wait("Als niet bekeken markeren")
# It plays on, which shouldn't undo it
time.sleep(8)
shot("watched-page")
back()
wait("Bekeken", exact=True)
back()
scroll(down=False)
wait("Mijn afspeellijsten")
tap("Baking day")
wait("Shuffle")
shot("playlist")
tap("Afspeellijst aanpassen")
shot("playlist-menu")
tap("verplaatsen of weghalen")
time.sleep(1)
shot("playlist-edit")
first, second = wait("Why your cake sinks"), wait("No-knead")
shell(f"input draganddrop 90 {second[1]} 90 {first[1] - 60} 1500")
time.sleep(1.5)
first, second = wait("Why your cake sinks"), wait("No-knead")
if second[1] > first[1]:
    shot("not-moved")
    sys.exit("The drag didn't move the video")
tap("Klaar", exact=True)
tap("Afspelen", exact=True)
time.sleep(2)
# Left alone: the playlist goes on by itself
wait("Hierna")
end = time.time() + 90
while time.time() < end and find("Hierna"):
    time.sleep(1)
time.sleep(1)
shot("playlist-went-on")
if find("Hierna"):
    sys.exit("The playlist didn't go on by itself")
back()
back()
shell("cmd uimode night yes")
time.sleep(2)
wait("Verder kijken")
shot("home-dark")
with open(f"{SHOTS}/{count:02d}-home-dark.png", "rb") as file:
    pixel = subprocess.run(["ffmpeg", "-loglevel", "error", "-i", "-", "-vf", "crop=1:1:20:300", "-f",
                            "rawvideo", "-pix_fmt", "gray", "-"], input=file.read(), capture_output=True)
if pixel.stdout[0] > 80:
    sys.exit("It isn't dark")
shell("cmd uimode night no")

# On a TV: a pretend one on the emulator itself, run by the test app
install("debug")
adb("install", "-r", f"{APKS}/androidTest/debug/app-debug-androidTest.apk")
tv = subprocess.Popen(["adb", "shell", "am", "instrument", "-w",
                       f"{APP}.test/androidx.test.runner.AndroidJUnitRunner"],
                      stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
time.sleep(4)
shell(f"am start -n {APP}/.MainActivity")
tap_channel("Bread & Butter")
tap("No-knead bread")
tap("Op tv kijken")
wait("Pretend TV")
shot("tv-found")
tap("Pretend TV")
wait("Speelt op Pretend TV", 40)
time.sleep(5)
shot("tv-playing")
shell("input keyevent VOLUME_UP")
back()
wait("Speelt op Pretend TV")
shot("tv-bar")
shell("cmd statusbar expand-notifications")
time.sleep(2)
shot("tv-notification")
shell("cmd statusbar collapse")
time.sleep(1)
tap("Speelt op Pretend TV")
tap("Pauzeren", exact=True)
wait("Afspelen", exact=True)
tap("Stoppen op tv")
wait("Op tv kijken")
time.sleep(2)
shot("tv-stopped")
out = tv.communicate(timeout=120)[0].decode()
print(out)
if "OK (1 test)" not in out:
    print(adb("logcat", "-d", "-t", "600"))
    sys.exit("The pretend TV wasn't told what it should have been")

# The drive taken out
shell("mv '/sdcard/Movies/TubeArchivist export' /sdcard/Movies/away")
shell("input keyevent HOME")
time.sleep(1)
shell(f"am start -n {APP}/.MainActivity")
wait("Je video’s zijn er even niet")
shot("gone")
shell("mv /sdcard/Movies/away '/sdcard/Movies/TubeArchivist export'")
tap("Opnieuw proberen")
wait("Bread & Butter")

# Installed again: everything is back once it's turned on
adb("uninstall", APP)
install("release")
shell(f"am start -n {APP}/.MainActivity")
tap("Map kiezen", exact=True)
time.sleep(3)
if not find("Use this folder"):
    tap("Movies", exact=True)
    tap("TubeArchivist export")
tap("Use this folder")
tap("Allow", exact=True)
wait("The Quiet Garden")
if find("Baking day"):
    sys.exit("It wasn't gone")
tap("Instellingen")
tap("Ook in de map opslaan")
time.sleep(4)
tap("Sluiten", exact=True)
wait("Baking day")
wait("Verder kijken")
shot("back-again")
scroll()
tap_channel("The Quiet Garden")
wait("Bekeken", exact=True)
shared(lambda data: [p["playlist_name"] for p in data["playlists"]][0] == "Baking day" and seen(data))
files = shell("ls '/sdcard/Movies/TubeArchivist export'").split()
if any(".part" in name for name in files):
    sys.exit(f"Something was left behind: {files}")
crashes = [line for line in adb("logcat", "-d", "-b", "crash").splitlines() if APP in line]
if crashes:
    sys.exit("It crashed:\n" + adb("logcat", "-d", "-b", "crash"))
print("Everything was there")
