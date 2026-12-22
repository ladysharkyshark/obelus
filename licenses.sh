#!/usr/bin/env bash
# Lists the licenses of what Gradle doesn't know about, in the format of AboutLibraries, which shows
# them in the app: the Rust crates, the font, and genre data. Run this after changing the Rust
# dependencies.
# With --check, only tells whether the list has the right crates.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"

# Enter the flake's dev shell first, unless we are already in it.
if ! command -v cargo-about >/dev/null || ! command -v jq >/dev/null; then
    exec nix develop --command ./licenses.sh "$@"
fi

list=app/src/main/res/raw/rust_libraries.json

if [[ ${1:-} == --check ]]; then
    used=$(cargo tree --quiet --locked --package obelus-core --target aarch64-linux-android \
        --edges normal --prefix none --format '{p}' |
        sed -nE '/^obelus-core /!s/^([^ ]+) v([^ ]+).*/\1 \2/p' | sort -u)
    listed=$(jq -r '.libraries[] | select(.artifactVersion) | "\(.name) \(.artifactVersion)"' \
        "$list" | sort -u)
    if ! diff <(echo "$listed") <(echo "$used"); then
        echo "The Rust dependencies have changed. Run ./licenses.sh and commit $list." >&2
        exit 1
    fi
    exit
fi

new=$(mktemp)
trap 'rm -f "$new"' EXIT

cargo about generate --locked --fail --manifest-path crates/obelus-core/Cargo.toml \
    --config about.toml --format json |
    jq --rawfile font licenses/google-sans-flex.txt --rawfile beets licenses/beets.txt \
        --rawfile musicbrainz licenses/musicbrainz.txt '
        [.licenses | to_entries[] | .value + { key: "\(.value.id)-\(.key)" }] as $licenses
        | {
            libraries: (
                [$licenses[] | .key as $key | .used_by[].crate | {
                    uniqueId: "crate:\(.name)@\(.version)",
                    artifactVersion: .version,
                    name,
                    description,
                    website: (.repository // .homepage),
                    licenses: [$key]
                }]
                | group_by([.name, .artifactVersion])
                | map(.[0] + { licenses: (map(.licenses[]) | unique) })
                | . + [{
                    uniqueId: "font:google-sans-flex",
                    name: "Google Sans Flex",
                    description: "The font of the app",
                    website: "https://github.com/googlefonts/googlesans-flex",
                    licenses: ["OFL-1.1"]
                }, {
                    uniqueId: "data:beets",
                    name: "beets",
                    description: "Part of the list of genres is based on its genre tree",
                    website: "https://beets.io",
                    licenses: ["beets"]
                }, {
                    uniqueId: "data:musicbrainz",
                    name: "MusicBrainz",
                    description: "Where missing genres are looked up",
                    website: "https://musicbrainz.org",
                    licenses: ["musicbrainz"]
                }]
            ),
            licenses: (
                [$licenses[] | { key, value: { name, spdxId: .id, content: .text } }]
                + [{ key: "OFL-1.1", value: {
                    name: "SIL Open Font License 1.1", spdxId: "OFL-1.1", content: $font
                } }, { key: "beets", value: {
                    name: "MIT License", spdxId: "MIT", content: $beets
                } }, { key: "musicbrainz", value: {
                    name: "CC BY-NC-SA 3.0", spdxId: "CC-BY-NC-SA-3.0", content: $musicbrainz
                } }]
                | from_entries
            )
        }' >"$new"
cat "$new" >"$list"
