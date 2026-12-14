#!/usr/bin/env bash
# Workaround: SDK cmdline-tools 23+ write platforms/android-37.0/package.xml with the new
# "repository/android/platform/02" schema, which AGP 9.5.x cannot parse (lint fails with
# "Unable to create an instance of ...TypeDetails"). The content only uses fields that the older
# "sdk/android/repo/repository2/04" platformDetailsType defines, so we relabel the namespace.
# Idempotent; keeps a one-time backup at package.xml.bak. Remove once AGP understands the new schema.
# See docs/DECISIONS.md (DEC-001).
set -euo pipefail
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
new_ns='http://schemas.android.com/repository/android/platform/02'
old_ns='http://schemas.android.com/sdk/android/repo/repository2/04'
shopt -s nullglob
for f in "$sdk"/platforms/*/package.xml; do
  if grep -q "\"$new_ns\"" "$f"; then
    [[ -f "$f.bak" ]] || cp "$f" "$f.bak"
    sed -i "s|\"$new_ns\"|\"$old_ns\"|g" "$f"
    echo "Patched $f"
  fi
done
