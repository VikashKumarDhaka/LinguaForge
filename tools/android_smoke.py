"""Install the exact release artifacts on an emulator and exercise their main Android flows."""

import argparse
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET


ROOT = Path(__file__).resolve().parents[1]
ACTIVITY = "dev.phrasecraft.english.MainActivity"
TEST_PACKAGES = {
    "dev.phrasecraft.english", "dev.phrasecraft.english.preview",
    "dev.phrasecraft.english.candidate",
}
TREE_PATH = "/data/local/tmp/linguaforge-smoke.xml"


def run(*command, timeout=40):
    result = subprocess.run(command, capture_output=True, text=True, timeout=timeout, check=False)
    if result.returncode:
        raise RuntimeError(f"{' '.join(command)} failed\n{result.stdout}\n{result.stderr}")
    return result.stdout.strip()


def adb(*args, timeout=40):
    return run("adb", *args, timeout=timeout)


class App:
    def __init__(self, apk):
        sdk = Path(os.environ["ANDROID_HOME"])
        info = run(str(sdk / "build-tools/35.0.0/aapt"), "dump", "badging", str(apk))
        package = re.search(r"^package: name='([^']+)'", info, re.M)
        if not package or package.group(1) not in TEST_PACKAGES:
            raise AssertionError("This smoke test accepts only LinguaForge APKs.")
        self.package = package.group(1)
        self.component = f"{self.package}/{ACTIVITY}"
        self.nodes = []
        self.parents = {}
        size = re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))
        self.width, self.height = map(int, size[-1])
        print(f"Installing {apk.name} ({self.package})", flush=True)
        if "Success" not in adb("install", "-r", str(apk), timeout=100):
            raise AssertionError(f"Install failed for {apk.name}")

    def start(self):
        adb("shell", "am", "force-stop", self.package)
        outcome = adb("shell", "am", "start", "-W", "-n", self.component, timeout=35)
        print(outcome, flush=True)
        self.check_crash()
        if "Status: ok" not in outcome:
            raise AssertionError("Android did not start the launcher activity")

    def check_crash(self):
        log = adb("logcat", "-b", "crash", "-d")
        if re.search(rf"Process: {re.escape(self.package)}(?:,|:)", log):
            raise AssertionError(f"Android reported a crash for {self.package}:\n{log}")

    def tree(self):
        for attempt in range(3):
            output = adb("shell", "uiautomator", "dump", TREE_PATH, timeout=25)
            if "dumped to" in output.lower():
                root = ET.fromstring(adb("exec-out", "cat", TREE_PATH))
                self.nodes = list(root.iter("node"))
                self.parents = {child: parent for parent in self.nodes for child in parent}
                return self.nodes
            self.check_crash()
            if attempt < 2:
                time.sleep(0.5)
        raise AssertionError(f"Android UI dump failed: {output}")

    def find(self, text, partial=False, interactive=False):
        labels = (text,) if isinstance(text, str) else text
        lowered = tuple(label.casefold() for label in labels)
        for node in self.tree():
            value = node.get("text", "").casefold()
            if any(label in value if partial else label == value for label in lowered):
                if not interactive:
                    return node
                for candidate in self.ancestors(node):
                    if candidate.get("clickable") == "true" or candidate.get("checkable") == "true":
                        return candidate
        return None

    def ancestors(self, node):
        while node is not None:
            yield node
            node = self.parents.get(node)

    def see(self, text, partial=False, attempts=4):
        for _ in range(attempts):
            self.check_crash()
            node = self.find(text, partial=partial)
            if node is not None:
                return node
        raise AssertionError(f"Could not see {text!r}. Visible text: {self.visible()}")

    def visible(self):
        return [node.get("text") for node in self.nodes if node.get("text")]

    def swipe(self, down=False):
        x = str(self.width // 2)
        start = str(round(self.height * (0.29 if down else 0.78)))
        end = str(round(self.height * (0.78 if down else 0.29)))
        adb("shell", "input", "swipe", x, start, x, end, "320")

    def tap(self, text, *, partial=False, scrolls=0, down=False):
        for n in range(scrolls + 1):
            node = self.find(text, partial=partial, interactive=True)
            if node is not None:
                if node.get("enabled") != "true":
                    raise AssertionError(f"{text!r} is disabled")
                left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds", "")))
                adb("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))
                return
            if n < scrolls:
                self.swipe(down=down)
        self.check_crash()
        raise AssertionError(f"Could not tap {text!r}. Visible text: {self.visible()}")

    def require_app_screen(self, title):
        node = self.see(title)
        if node.get("package") != self.package:
            raise AssertionError(f"{title!r} is not displayed by {self.package}")


def lesson_data(track, day):
    return (ROOT / f"app/src/main/assets/{track}.txt").read_text().splitlines()[day - 1].split("|")


def launch_and_onboard(app):
    app.start()
    app.require_app_screen("Make English yours")
    app.tap("Start my course", scrolls=3)
    app.require_app_screen("Ready to practice?")
    app.see("0 of 15 lessons complete")


def spoken_lesson(app):
    title, _, _, model, _, correct, wrong, _, _, _ = lesson_data("spoken", 1)
    app.tap("Start lesson", scrolls=2)
    app.require_app_screen(title)
    app.tap("Play model", scrolls=2)
    app.tap("Show transcript", scrolls=2)
    app.see(model)
    app.tap("Check understanding", scrolls=2)
    app.tap(wrong, scrolls=1)
    app.tap("Check answer", scrolls=2)
    app.see("Best answer", partial=True)
    app.tap("Try question again", scrolls=2)
    app.tap(correct, scrolls=1)
    app.tap("Check answer", scrolls=2)
    app.tap("Try the real-world task", scrolls=2)

    app.tap("Record my voice", scrolls=2)
    app.tap(("Don’t allow", "Don't allow", "Deny"), scrolls=0)
    app.see("Microphone access is off", partial=True)
    record_and_play(app)
    app.tap("I tried it · Complete lesson", scrolls=4)
    app.require_app_screen("Lesson complete")
    app.start()
    app.require_app_screen("Ready to practice?")
    app.see("1 of 15 lessons complete")
    print("Spoken lesson, transcript, answer feedback, microphone denial and saved progress passed", flush=True)


def record_and_play(app):
    adb("shell", "pm", "grant", app.package, "android.permission.RECORD_AUDIO")
    app.tap("Record my voice", scrolls=2)
    state = app.see(("Stop and save", "Couldn’t start recording"), partial=True)
    if state.get("text") != "Stop and save":
        print("Android handled unavailable emulator microphone input", flush=True)
        return
    time.sleep(1)
    app.tap("Stop and save", scrolls=2)
    saved = app.see(("Play my recording", "Recording couldn’t be saved"), partial=True)
    if saved.get("text") != "Play my recording":
        print("Android handled an emulator recording save failure", flush=True)
        return
    app.tap("Play my recording", scrolls=2)
    app.see(("Playing your recording.", "Recording finished."))
    app.tap("Delete recording", scrolls=2)
    app.tap("Delete")
    app.see("Recording deleted.")
    print("Microphone grant, saved recording, playback and deletion passed", flush=True)


def checkpoint(app):
    app.tap("Baseline check", scrolls=4)
    items = (ROOT / "app/src/main/assets/checkpoints.txt").read_text().splitlines()[:6]
    for index, row in enumerate(items, 1):
        app.tap(row.split("|")[3], scrolls=2)
        app.tap("See results" if index == 6 else "Next question", scrolls=2)
    app.see("6 / 6")
    app.tap("Back to course", scrolls=1)
    print("Six-question baseline and saved result passed", flush=True)


def grammar_and_navigation(app):
    app.tap("Change course", scrolls=2)
    app.tap("Grammar", scrolls=2)
    app.tap("30 days", scrolls=2)
    app.tap("Save course", scrolls=2)
    app.see("0 of 30 lessons complete")
    app.tap("Course")
    app.tap("Change course", scrolls=2)
    app.tap("90 days", scrolls=2)
    app.tap("Save course", scrolls=2)
    app.see("0 of 90 lessons complete")
    app.tap("Start lesson")
    grammar = lesson_data("grammar", 1)
    app.require_app_screen(grammar[0])
    app.tap("Check understanding", scrolls=2)
    app.tap(grammar[5], scrolls=2)
    app.tap("Check answer", scrolls=2)
    app.tap("Try the real-world task", scrolls=2)
    app.tap("Optional draft", scrolls=2)
    adb("shell", "input", "text", "The%sshop%sopens%sat%snine.")
    app.see("The shop opens at nine.")
    if "mInputShown=true" in adb("shell", "dumpsys", "input_method"):
        adb("shell", "input", "keyevent", "4")
    app.tap("I tried it · Complete lesson", scrolls=4)
    app.require_app_screen("Lesson complete")
    app.tap("Back to course")
    for _ in range(5):
        app.tap("Next ›", scrolls=2)
    app.see("Days 76–90")
    app.tap("Day 90 · " + lesson_data("grammar", 90)[0], scrolls=12)
    app.require_app_screen(lesson_data("grammar", 90)[0])
    app.start()
    app.see("1 of 90 lessons complete")
    print("Grammar draft, 30- and 90-day routes, capstone and saved progress passed", flush=True)


def review_and_peer_tools(app):
    app.tap("Review")
    app.see("You’re caught up")
    app.tap("Together")
    app.require_app_screen("Practice together")
    app.tap("Create call invite", scrolls=3)
    app.tap("Open Jitsi call", scrolls=2)
    app.see("Open Jitsi?")
    app.tap("Cancel")
    app.see("Share call invite")
    app.tap("Find a partner", scrolls=4)
    app.require_app_screen("Partner Practice")
    matching = app.see(("Random matching is currently unavailable", "Find a practice partner"), partial=True)
    if matching.get("text") == "Find a practice partner":
        app.tap("Find a practice partner")
        app.see("Before you match")
        app.tap("Cancel")
    app.tap("Back", partial=True)
    app.require_app_screen("Practice together")
    app.tap("Start 2-minute timer", scrolls=10)
    app.see("Reset timer")
    app.tap("Reset timer")
    app.tap("Settings")
    app.see("Manage your course, audio and data on this phone.")
    app.tap("Reset learning data", scrolls=4)
    app.see("Reset all LinguaForge data?")
    app.tap("Cancel")
    app.tap("Back", partial=True)
    app.see("1 of 90 lessons complete")
    print("Review, invite creation, matching availability, discussion timer and settings passed", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--quick", action="store_true", help="Only run cold launch and onboarding checks.")
    parser.add_argument("apks", nargs="+", type=Path)
    args = parser.parse_args()
    api = adb("shell", "getprop", "ro.build.version.sdk")
    if not any(adb("shell", "getprop", prop) == "1" for prop in ("ro.boot.qemu", "ro.kernel.qemu")):
        raise RuntimeError("This smoke test must run on a dedicated Android emulator.")
    print(f"Android API {api}", flush=True)
    adb("shell", "input", "keyevent", "82")
    if not args.quick:
        adb("shell", "wm", "size", "1080x2400")
        adb("shell", "wm", "density", "420")
    adb("logcat", "-b", "crash", "-c")
    for index, apk in enumerate(args.apks):
        app = App(apk)
        try:
            launch_and_onboard(app)
            if not args.quick and index == len(args.apks) - 1:
                spoken_lesson(app)
                checkpoint(app)
                grammar_and_navigation(app)
                review_and_peer_tools(app)
            app.check_crash()
        except Exception:
            print(f"Last UI values: {app.visible()}", file=sys.stderr)
            print(adb("logcat", "-b", "crash", "-d"), file=sys.stderr)
            raise
    print(f"Android API {api} checks passed for {len(args.apks)} APK(s).", flush=True)


if __name__ == "__main__":
    main()
