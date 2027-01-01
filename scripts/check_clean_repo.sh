#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

FAIL=0

check_pattern() {
  local label="$1"
  local pattern="$2"
  local hits
  # Exclude this script itself and .git directory
  hits="$(grep -rnEI --exclude-dir=.git --exclude-dir=build --exclude-dir=.gradle \
    --exclude=check_clean_repo.sh "$pattern" . || true)"
  if [[ -n "$hits" ]]; then
    echo "[FAIL] Forbidden pattern found ($label):"
    echo "$hits"
    FAIL=1
  else
    echo "[PASS] $label"
  fi
}

check_pattern "legacy package com.brain.kakao" 'com\.brain\.kakao'
check_pattern "internal kbs/kobis references" '\b(kbs[-_]?mcp|kobis|kocopie|storrm|hiworks|benepia)\b'
check_pattern "internal brain relay / aws endpoints" '(brain-kakao|brain-relay|/brain-relay/|execute-api\.ap-northeast-2\.amazonaws\.com)'
check_pattern "secrets / tokens / API keys" '(AIza[0-9A-Za-z_-]{35}|sk-[0-9A-Za-z]{20,}|ghp_[0-9A-Za-z]{36}|AKIA[0-9A-Z]{16})'
check_pattern "Termux / shell coupling" '\bcom\.termux\b'
check_pattern "forbidden dangerous permissions (SMS/Contacts/Location/Calendar)" \
  'android\.permission\.(READ_SMS|SEND_SMS|RECEIVE_SMS|READ_CONTACTS|WRITE_CONTACTS|ACCESS_FINE_LOCATION|ACCESS_COARSE_LOCATION|ACCESS_BACKGROUND_LOCATION|READ_CALENDAR|WRITE_CALENDAR|CALL_PHONE|READ_CALL_LOG)'

# Ensure core/main manifests have ZERO accessibility service permissions
if grep -rnEI 'BIND_ACCESSIBILITY_SERVICE|AccessibilityService' app/src/main app/src/core; then
  echo "[FAIL] Accessibility reference leaked into main/core flavor!"
  FAIL=1
else
  echo "[PASS] core/main flavor has zero accessibility permissions/references"
fi

if [[ "$FAIL" -ne 0 ]]; then
  echo "clean-repo check FAILED."
  exit 1
fi
echo "clean-repo check PASSED."
