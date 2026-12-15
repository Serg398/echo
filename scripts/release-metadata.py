"""Validate version.properties and release tags without executing repository shell text."""
import argparse
import os
from pathlib import Path
import re
import subprocess


def parse(text):
    values = dict(line.split("=", 1) for line in text.splitlines() if line.strip() and not line.startswith("#"))
    name = values["versionName"].strip()
    code = int(values["versionCode"].strip())
    if not re.fullmatch(r"(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)", name) or not 1 <= code <= 2_100_000_000:
        raise ValueError("Invalid version.properties")
    return name, code


args = argparse.ArgumentParser()
args.add_argument("--release", action="store_true")
options = args.parse_args()
name, code = parse(Path("version.properties").read_text(encoding="utf-8-sig"))
tag = "v" + name
if options.release:
    if os.environ.get("ECHO_RELEASE_TAG") != tag:
        raise ValueError(f"Release tag must match version.properties: {tag}")
    subprocess.run(["git", "show-ref", "--verify", "refs/tags/" + tag], check=True, stdout=subprocess.DEVNULL)
    tags = subprocess.check_output(["git", "tag", "--list", "v*"], text=True).splitlines()
    for previous in tags:
        if previous == tag or not re.fullmatch(r"v\d+\.\d+\.\d+", previous):
            continue
        result = subprocess.run(["git", "show", previous + ":version.properties"], capture_output=True, text=True)
        if result.returncode:
            raise ValueError(f"Cannot read version metadata from {previous}")
        previous_name, previous_code = parse(result.stdout)
        if code <= previous_code:
            raise ValueError(f"versionCode must exceed {previous_code} from {previous}")
        if tuple(map(int, name.split("."))) <= tuple(map(int, previous_name.split("."))):
            raise ValueError(f"Version must be newer than {previous_name}")
if os.environ.get("GITHUB_OUTPUT"):
    with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as output:
        output.write(f"tag={tag}\nversion={name}\ncode={code}\n")
print(f"Echo {name} ({code})")
