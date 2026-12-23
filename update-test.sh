#!/usr/bin/env bash
# Checks that updating from the latest release keeps everything that people have in the app: their
# plays, favorites, playlists, imports, queue and settings. docs/testing.md explains how.
# This replaces the release app in the emulator, and its data.
# Takes the version to update from, if it isn't the latest: ./update-test.sh v0.7.0
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

# Enter the flake's emulator shell first, unless we are already in it.
if [[ -z ${OBELUS_SYSTEM_IMAGE:-} ]]; then
    exec nix develop .#emulator --command ./update-test.sh "$@"
fi

source ./test-emulator.sh
source ./update-test/check.sh
check_update "$@"
