"""Offline shell smoke regressions. No Gradle download or real CLI required."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]


class SmokeScriptTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory(prefix="ftckb smoke ")
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.script = self.root / "scripts/smoke.sh"
        self.script.parent.mkdir()
        shutil.copy2(ROOT / "scripts/smoke.sh", self.script)
        self.launcher = self.root / "apps/knowledge-cli/build/install/ftckb/bin/ftckb"
        self.launcher.parent.mkdir(parents=True)
        self.build = self.root / "gradlew"
        self.build.write_text('#!/bin/sh\necho "fixture build"\nexit "${BUILD_STATUS:-0}"\n')
        self.build.chmod(0o755)

    def smoke(self, build_status=0):
        env = os.environ | {"TMPDIR": str(self.root), "GRADLE_USER_HOME": str(self.root / "cache"),
                            "BUILD_STATUS": str(build_status)}
        return subprocess.run(["sh", str(self.script)], cwd=self.root.parent, env=env,
                              text=True, capture_output=True, timeout=30)

    def test_build_failure_stops_before_any_probe(self):
        # Even a file link in a different project must build the reviewed checkout.
        link = self.root / "robot/scripts/smoke.sh"
        link.parent.mkdir(parents=True)
        link.symlink_to(os.path.relpath(self.script, link.parent))
        self.script = link
        robot_build = link.parent.parent / "gradlew"
        robot_build.write_text("#!/bin/sh\ntouch wrong-build\n")
        robot_build.chmod(0o755)
        self.launcher.write_text("#!/bin/sh\ntouch ran-probe\n")
        self.launcher.chmod(0o755)
        result = self.smoke(build_status=9)
        self.assertNotEqual(0, result.returncode)
        self.assertIn("fixture build", result.stdout)
        self.assertIn("FAIL build", result.stderr)
        self.assertFalse((self.root / "ran-probe").exists())
        self.assertFalse((robot_build.parent / "wrong-build").exists())

    def test_misleading_json_wrong_exits_and_no_rules_all_fail(self):
        # The old grep/any-nonzero checks accepted all these answers.
        self.launcher.write_text('''#!/bin/sh
case "$*" in
  *--help|--version) echo help ;;
  "validate knowledge --json") echo '{"schemaVersion":2,"command":"validate","ok":true,"ruleCount":0,"violations":[]}' ;;
  validate*) echo '{"schemaVersion":2,"command":"validate","ok":false,"error":{"code":"load-error"}}'; exit 9 ;;
  "resolve knowledge --season"*) echo '{"schemaVersion":2,"command":"resolve","ok":false,"error":{"code":"conflict"}}'; exit 64 ;;
  resolve*20827*2025-2026*) echo '{"schemaVersion":2,"command":"resolve","ok":true}'; exit 22 ;;
  resolve*16093*2025-2026*) echo 'log line before {"ok":true}' ;;
  resolve*20827*) echo '{"schemaVersion":1,"command":"resolve","ok":true}' ;;
  resolve*) echo '{"schemaVersion":2,"command":"resolve","ok":true,"team":"20827"}' ;;
  check*) echo '{"schemaVersion":2,"command":"check","ok":true}' ;;
esac
''')
        self.launcher.chmod(0o755)
        result = self.smoke()
        self.assertEqual(1, result.returncode, result.stderr)
        for reason in ("nonempty knowledge base", "expected exit 2, got 9", "expected usage",
                       "expected exit 0, got 22", "invalid kernel JSON", "unexpected kernel version",
                       "mismatched team", "expected exit 1, got 0"):
            with self.subTest(reason=reason):
                self.assertIn(reason, result.stderr)
        self.assertFalse(list(self.root.glob("ftckb-smoke.*")))
