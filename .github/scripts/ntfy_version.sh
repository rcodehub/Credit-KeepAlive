#!/bin/sh
# Prints the newest ntfy release, such as v2.39.0, so every build includes it.
# Falls back to the version written in the Dockerfile if GitHub or Docker Hub doesn't answer.
default=$(sed -n 's/^ARG NTFY_VERSION=//p' Dockerfile)
latest=$(gh api repos/binwiederhier/ntfy/releases/latest --jq .tag_name 2>/dev/null)
if echo "$latest" | grep -Eq '^v[0-9]+\.[0-9]+\.[0-9]+$' && docker manifest inspect "binwiederhier/ntfy:$latest" >/dev/null 2>&1; then
  echo "$latest"
else
  echo "$default"
fi
