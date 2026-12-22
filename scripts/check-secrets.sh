#!/usr/bin/env bash
# Fails if any tracked file looks like it contains a real API key or private key.
# Test fixtures must use fake keys that start with "sk-test-".
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"

pattern='sk-ant-[A-Za-z0-9_-]{20,}|sk-proj-[A-Za-z0-9_-]{20,}|sk-or-v1-[0-9a-f]{40,}|AIza[0-9A-Za-z_-]{35}|AQ\.[0-9A-Za-z_-]{20,}|-----BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY-----'

# Scan tracked and staged files; skip binaries (-I) and this script itself.
hits=$(git ls-files -z --cached --others --exclude-standard \
  | grep -zv '^scripts/check-secrets.sh$' \
  | xargs -0 -r grep -I -n -E "$pattern" -- 2>/dev/null || true)

if [[ -n "$hits" ]]; then
  echo "Possible secrets found:" >&2
  echo "$hits" | sed -E 's/(sk-[a-z]+-|AIza|AQ\.)[A-Za-z0-9_-]{8,}/\1<redacted>/g' >&2
  echo "Remove them (and rotate the key if it was real)." >&2
  exit 1
fi
echo "Secret scan: clean."
