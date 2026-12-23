#!/usr/bin/env bash
# Runs every test: the Rust ones, the Kotlin ones that need no Android, and those that use the app in
# the emulator. Only shows what fails. docs/testing.md explains the tests.
# Arguments go to Gradle.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

# Enter the flake's emulator shell first, unless we are already in it.
if [[ -z ${OBELUS_SYSTEM_IMAGE:-} ]]; then
    exec nix develop .#emulator --command ./test.sh "$@"
fi

source ./test-emulator.sh

quietly cargo test --quiet --locked --workspace
quietly ./licenses.sh --check
start_emulator
results=app/build/outputs/androidTest-results
rm -rf "$results"
quietly gradle --quiet -Dorg.gradle.daemon.idletimeout=120000 :app:testDebugUnitTest \
    :app:assembleDebugAndroidTest -Pabi=x86_64 "$@"
# Gradle only links to its report of these, so say here what failed, without the lines about the
# libraries that called the test.
if ! gradle --quiet -Dorg.gradle.daemon.idletimeout=120000 \
    :app:connectedDebugAndroidTest -Pabi=x86_64 "$@" >"$results.log" 2>&1 8>&- 9>&-; then
    failures=$(find "$results" -name 'TEST-*.xml' -exec awk '
        /<testcase/ { test = $0 }
        /<failure/ { print "\n" test; inside = 1 }
        inside && !/^[[:space:]]*at (android|androidx|java|jdk|junit|kotlin|kotlinx|org|com)\./
        /<\/failure>/ { inside = 0 }' {} +)
    # Without failures, something else went wrong.
    echo "${failures:-$(<"$results.log")}" >&2
    exit 1
fi
# A change to the database also has to work for people who already have the app.
source ./update-test/check.sh
if database_changed; then check_update; fi
echo "All tests passed."
