#!/usr/bin/env python3
"""Verify the locally built release against the checkout and run its CLI outside Git."""
import argparse
import io
import json
import os
from pathlib import Path
import re
import subprocess
from tempfile import TemporaryDirectory
from xml.etree import ElementTree
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parents[1]


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def compare_catalog(archive, prefix, entries):
    tracked = subprocess.check_output(["git", "ls-files", "-z", "--", "knowledge"], cwd=ROOT)
    expected = {item.removeprefix("knowledge/") for item in tracked.decode().split("\0") if item}
    require(expected and set(entries) == expected, f"Knowledge file mismatch: {sorted(set(entries) ^ expected)}")
    require(len(entries) == len(expected), "Repeated knowledge entry")
    for name in expected:
        require(archive.read(prefix + name) == (ROOT / "knowledge" / name).read_bytes(), f"Out of date: {name}")
    print(f"Verified {len(expected)} knowledge files in {archive.filename or 'plugin JAR'}")


def verify_cli(version):
    name = "ftckb-" + version
    archive = ROOT / "apps/knowledge-cli/build/distributions" / (name + ".zip")
    with ZipFile(archive) as package, TemporaryDirectory(prefix="FTC release ") as temp:
        prefix = name + "/knowledge/"
        entries = [n[len(prefix):] for n in package.namelist() if n.startswith(prefix) and not n.endswith("/")]
        compare_catalog(package, prefix, entries)
        launcher = name + "/bin/ftckb"
        require((package.getinfo(launcher).external_attr >> 16) & 0o111, "The POSIX launcher is not executable")
        require(launcher + ".bat" in package.namelist(), "Missing Windows launcher")
        package.extractall(temp)
        home = Path(temp) / name
        executable = home / "bin/ftckb"
        # Python's ZipFile strips executable bits. The stored permissions were verified above.
        executable.chmod(0o755)

        def run(*args):
            result = subprocess.run([executable, *args, "--json"], cwd=home, text=True, capture_output=True,
                                    env={**os.environ, "FTCKB_AUDIT_DIR": str(home / "audit")}, timeout=60)
            require(result.returncode == 0 and not result.stderr, f"CLI failed: {result.stderr} {result.stdout[:500]}")
            return json.loads(result.stdout)

        actual = run("validate", "knowledge")
        expected = json.loads((ROOT / "fixtures/kernel/validate-ok.json").read_text())
        require(actual == expected and actual["ok"] and actual["ruleCount"] > 0, "Packaged CLI and fixture disagree")
        for team, profile, suffix in (
            ("20827", ["--profile", "command-based"], "shoot-feed-gating"),
            ("16093", ["--generic-profile"], "gate-feed-timing"),
        ):
            selection = ["--team", team, "--season", "2026-2027", *profile]
            rule = f"team-{team}.biobuzz-{suffix}"
            resolved = run("resolve", "knowledge", *selection)
            require(resolved["ok"] and resolved["activeRules"] and not resolved["conflicts"], f"Cannot resolve {team}")
            require(any(r["id"] == rule and r["status"] == "approved" for r in resolved["activeRules"]),
                    f"Expected the approved team rule for {team}")
            patch = f"fixtures/candidates/feed-{team}.patch"
            checked = run("check", ".", "--knowledge", "knowledge", *selection, "--diff", patch)
            require(checked["ok"] and any(row["ruleId"] == rule for row in checked["soft"]),
                    f"Missing the approved review for {team}")
            example = f"team-{team}.example-feed"
            preview = run("candidates", "fixtures/candidates/preview", "--preview", *selection,
                          "--id", example, "--diff", patch)
            require(preview["ok"] and preview["readOnly"] and not preview["enforced"] and preview["matchedRules"] == 1,
                    f"Preview failed for {team}")
            row, = preview["candidates"]
            require(row["ruleId"] == example and row["locations"][0]["line"] == 35, f"Unexpected trigger for {team}")
        print(f"CLI loaded {actual['ruleCount']} rules and resolved both examples")


def verify_plugin(version):
    archive = ROOT / f"apps/android-studio-plugin/build/distributions/ftckb-as-{version}.zip"
    with ZipFile(archive) as package:
        plugin = package.read(f"ftckb-as/lib/android-studio-plugin-{version}.jar")
        with ZipFile(io.BytesIO(plugin)) as jar:
            descriptor = ElementTree.fromstring(jar.read("META-INF/plugin.xml"))
            require(descriptor.findtext("version") == version, "Plugin metadata version mismatch")
            compare_catalog(jar, "", jar.read("knowledge-file-list.txt").decode().splitlines())


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--plugin", action="store_true", help="Also verify the Android Studio plugin ZIP")
    options = parser.parse_args()
    release = re.search(r"(?m)^ftckbReleaseVersion=(\d+\.\d+\.\d+)$", (ROOT / "gradle.properties").read_text())
    require(release, "Missing release version")
    verify_cli(release[1])
    if options.plugin:
        verify_plugin(release[1])
