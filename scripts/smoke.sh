#!/bin/sh
# Build the CLI, then check both the exit status and kernel JSON (Python 3 stdlib).
set -eu
if ! command -v python3 >/dev/null; then
  echo "smoke requires python3" >&2
  exit 1
fi
kb_root=$(python3 -I -c 'from pathlib import Path; import sys; print(Path(sys.argv[1]).resolve(strict=True).parents[1])' "$0")
cd "$kb_root"
FTCKB="apps/knowledge-cli/build/install/ftckb/bin/ftckb"

# Use a checkout-local cache rather than a shared predictable /tmp path.
if [ -z "${GRADLE_USER_HOME:-}" ]; then
  if [ -z "${HOME:-}" ] || ! { mkdir -p "$HOME/.gradle" && [ -w "$HOME/.gradle" ]; }; then
    export GRADLE_USER_HOME="$PWD/.gradle/smoke-home"
    echo "note: using checkout-local GRADLE_USER_HOME" >&2
  fi
fi
echo "== build (installDist) =="
if ! ./gradlew :apps:knowledge-cli:installDist --no-daemon; then
  echo "FAIL build" >&2
  exit 1
fi

PASS=1
FAIL=0
probe() {
  expected=$1
  shift
  if python3 -I - "$expected" "$@" <<'PY'
import json
import subprocess
import sys

expected = int(sys.argv[1])
launcher, *args = sys.argv[2:]
result = subprocess.run([launcher, *args], stdout=subprocess.PIPE)
if result.returncode != expected:
    sys.exit(f"expected exit {expected}, got {result.returncode}: {result.stdout[:512]!r}")
if "--json" not in args:
    sys.exit(0 if result.stdout.strip() else "empty help or version output")

try:
    data = json.loads(result.stdout)
except ValueError as exc:
    sys.exit(f"invalid kernel JSON: {exc}")
if not isinstance(data, dict) or data.get("schemaVersion") != 2 or data.get("command") != args[0]:
    sys.exit("unexpected kernel version or command")
if data.get("ok") is not (expected == 0):
    sys.exit("kernel ok disagrees with exit status")
if expected in (2, 64):
    error = data.get("error")
    code = "usage" if expected == 64 else "load-error"
    sys.exit(0 if isinstance(error, dict) and error.get("code") == code else f"expected {code}")
if "error" in data:
    sys.exit("unexpected kernel error")
if args[0] == "validate":
    if data.get("violations") != [] or type(data.get("ruleCount")) is not int or data["ruleCount"] < 1:
        sys.exit("expected a valid, nonempty knowledge base")
else:
    profiles = [] if "--generic-profile" in args else [args[args.index("--profile") + 1]]
    if (data.get("team") != args[args.index("--team") + 1]
            or data.get("season") != args[args.index("--season") + 1]
            or data.get("profiles") != profiles or data.get("workMode", "normal") != "normal"):
        sys.exit("mismatched team, season, profiles or work mode")
    if args[0] == "resolve":
        if data.get("conflicts") != [] or not isinstance(data.get("activeRules"), list) or not data["activeRules"]:
            sys.exit("expected active rules and no conflicts")
    elif args[0] == "check":
        violations = data.get("violations")
        if not isinstance(violations, list) or not isinstance(data.get("soft"), list):
            sys.exit("missing violations or soft array")
        if (expected == 0 and violations) or (expected == 1 and not any(
                item.get("ruleId") == "official.keep-customizations-in-teamcode"
                and item.get("path") == "build.common.gradle" for item in violations)):
            sys.exit("unexpected hard findings")
PY
  then
    PASS=$((PASS+1))
    echo "PASS $* (exit $expected)"
  else
    FAIL=$((FAIL+1))
    echo "FAIL $* (expected exit $expected)" >&2
  fi
}

probe 0 "$FTCKB" --help
probe 0 "$FTCKB" --version
probe 0 "$FTCKB" validate --help
probe 0 "$FTCKB" validate knowledge --json
probe 0 "$FTCKB" resolve knowledge --team 20827 --season 2025-2026 --generic-profile --json
probe 0 "$FTCKB" resolve knowledge --team 16093 --season 2025-2026 --generic-profile --json
probe 0 "$FTCKB" resolve knowledge --team 20827 --season 2026-2027 --profile command-based --json
probe 0 "$FTCKB" resolve knowledge --team 16093 --season 2026-2027 --generic-profile --json
probe 64 "$FTCKB" resolve knowledge --season 2026-2027 --generic-profile --json

patch=$(mktemp "${TMPDIR:-/tmp}/ftckb-smoke.XXXXXXXX")
trap 'rm -f "$patch"' EXIT
probe 2 "$FTCKB" validate "$patch.missing" --json
probe 0 "$FTCKB" check . --knowledge knowledge --team 20827 --season 2026-2027 --profile command-based --diff "$patch" --json
cat > "$patch" <<'DIFF'
diff --git a/build.common.gradle b/build.common.gradle
--- a/build.common.gradle
+++ b/build.common.gradle
@@ -0,0 +1 @@
+// Smoke fixture for the protected SDK build file
DIFF
probe 1 "$FTCKB" check . --knowledge knowledge --team 20827 --season 2026-2027 --profile command-based --diff "$patch" --json
echo "smoke: $PASS passed, $FAIL failed"
[ "$FAIL" -eq 0 ]
