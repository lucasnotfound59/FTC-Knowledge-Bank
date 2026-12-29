#!/bin/sh
# 规范器 CI 门禁：对 PR 的 diff 运行 ftckb check，存在硬违规即失败。
# 用法：scripts/check-gate.sh REPO KNOWLEDGE TEAM SEASON PROFILE_OR_GENERIC [DIFF]
# 无 diff-file 时检查工作树相对 HEAD 的改动（本地提交前自检）。
set -u
if { [ "$#" -ne 5 ] && [ "$#" -ne 6 ]; } || [ -z "${1:-}" ] || [ -z "${2:-}" ]; then
  echo "usage: check-gate.sh REPO KNOWLEDGE TEAM SEASON PROFILE_OR_GENERIC [DIFF]" >&2
  exit 64
fi
ROOT=$1
KNOWLEDGE=$2
TEAM=$3
SEASON=$4
PROFILE_OR_GENERIC=$5
ARG_COUNT=$#
DIFF=${6:-}

# REPO is input, never the source of a launcher or build script. Preserve the
# caller's working directory so relative REPO, KNOWLEDGE and DIFF stay valid.
script=$0
while [ -L "$script" ]; do
  target=$(readlink "$script") || exit 2
  case "$target" in
    /*) script=$target ;;
    *) script=$(dirname "$script")/$target ;;
  esac
done
KB_ROOT=$(CDPATH= cd -P "$(dirname "$script")/.." && pwd -P) || exit 2
FTCKB="$KB_ROOT/apps/knowledge-cli/build/install/ftckb/bin/ftckb"
if [ ! -f "$FTCKB" ] || [ ! -x "$FTCKB" ]; then
  echo "building ftckb..." >&2
  (cd "$KB_ROOT" && ./gradlew :apps:knowledge-cli:installDist --no-daemon) >&2 || exit 2
  if [ ! -f "$FTCKB" ] || [ ! -x "$FTCKB" ]; then
    echo "installDist did not produce an executable ftckb" >&2
    exit 2
  fi
fi

set -- check "$ROOT" --knowledge "$KNOWLEDGE" --team "$TEAM" --season "$SEASON"
if [ "$PROFILE_OR_GENERIC" = generic ]; then
  set -- "$@" --generic-profile
else
  set -- "$@" --profile "$PROFILE_OR_GENERIC"
fi
if [ "$ARG_COUNT" -eq 6 ]; then
  set -- "$@" --diff "$DIFF"
fi
exec "$FTCKB" "$@" --json
