#!/usr/bin/env python3
"""
Runs every generator and fails if the committed files differ from what the generators write now (used by CI).

Run from the project root on a tree with no uncommitted changes under src/:  python3 tools/check_generated.py
PNGs are compared by pixels (the bytes depend on the zlib build behind Pillow). Existing .ogg files are not
compared: ffmpeg writes different bytes every run.
"""
import io
import os
import subprocess
import sys

from PIL import Image

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
GENERATORS = ["settings", "catalog", "assets", "recipes", "loot", "advancements"]


def git(*args):
    return subprocess.run(["git", *args], cwd=ROOT, check=True, capture_output=True).stdout


def changes():
    """(status, path) of everything under src/ that differs from HEAD."""
    out = git("status", "--porcelain", "-z", "--untracked-files=all", "--no-renames", "--", "src").decode()
    return [(entry[:2], entry[3:]) for entry in out.split("\0") if entry]


def pixels(data):
    img = Image.open(io.BytesIO(data))
    return img.size, img.convert("RGBA").tobytes()


def main():
    if changes():
        sys.exit("src/ has uncommitted changes: commit them first")
    for name in GENERATORS:
        subprocess.run([sys.executable, os.path.join("tools", f"gen_{name}.py")], cwd=ROOT, check=True)

    stale, same = [], []
    for status, file in changes():
        if status == " M" and file.endswith(".ogg"):
            same.append(file)
        elif status == " M" and file.endswith(".png"):
            with open(os.path.join(ROOT, file), "rb") as f:
                new = f.read()
            (same if pixels(new) == pixels(git("show", f"HEAD:{file}")) else stale).append(file)
        else:
            stale.append(f"{file}  ({status.strip()})")
    if same:
        git("checkout", "-q", "--", *same)

    if stale:
        print("\nGenerated files differ from the generators' output:")
        print("\n".join("  " + s for s in stale))
        sys.exit("Edit the generator (not its output), run it and commit both.")
    print("\nGenerated files are up to date.")


if __name__ == "__main__":
    main()
