# Installs the latest release in the emulator, gives it data, updates it to what is in this
# worktree, and compares. Sourced after test-emulator.sh.

app_id=io.github.ladysharkyshark.obelus
app_data=/data/user/0/$app_id
before=/data/local/tmp/obelus-before.db
settings_file=files/datastore/settings.preferences_pb
settings_code=app/src/main/kotlin/io/github/ladysharkyshark/obelus/Settings.kt
work=app/build/update-test
# Tables that the scanner fills, and fills again after some updates. Of these, only the albums and
# songs themselves have to be the same.
scanned_tables=(Album Song AlbumArtist SongArtist SongGenre ScanFinding)

# Whether this branch changes the database.
database_changed() {
    local files=(app/schemas app/src/main/kotlin/io/github/ladysharkyshark/obelus/library/LibraryDatabase.kt)
    local base
    base=$(git merge-base HEAD origin/master) || exit 1
    ! git diff --quiet "$base" -- "${files[@]}" ||
        [[ -n $(git ls-files --others --exclude-standard -- "${files[@]}") ]]
}

fail() {
    echo "The update from $release: $1" >&2
    exit 1
}

# Runs a command as root. It is parsed twice, so it can't contain anything to quote.
as_root() { adb shell su 0 "$@" </dev/null; }

# Runs SQL in the app's database, or in another one. Doesn't create it if the app hasn't yet, because
# the app couldn't open a file of root.
sql() { adb shell su 0 sqlite3 -batch -bail "file:${2:-$app_data/databases/library}?mode=rw" <<<"$1"; }

# Waits up to a minute for a command to succeed.
eventually() {
    local what=$1 end=$((SECONDS + 60))
    shift
    until "$@" 2>/dev/null; do
        ((SECONDS < end)) || fail "waited for a minute, but not $what."
        sleep 0.5
    done
}

# Builds the release app for the emulator from a folder. Its signature is the one of emulator.sh.
build_app() {
    local key=$HOME/.android/debug.keystore
    if [[ ! -e $key ]]; then
        mkdir -p "$HOME/.android"
        quietly keytool -genkeypair -keystore "$key" -storepass android -keypass android \
            -alias androiddebugkey -dname "CN=Android Debug,O=Android,C=US" \
            -keyalg RSA -keysize 2048 -validity 10000
    fi
    quietly gradle --quiet --project-dir "$1" -Dorg.gradle.daemon.idletimeout=120000 \
        :app:packageRelease -Pabi=x86_64 \
        -Pandroid.injected.signing.store.file="$key" \
        -Pandroid.injected.signing.store.password=android \
        -Pandroid.injected.signing.key.alias=androiddebugkey \
        -Pandroid.injected.signing.key.password=android
}

# A kept APK, named after the content of the commit it was built from. So what was built to check a
# release is found again when it is the old version. Those that nobody needed for a while are deleted.
kept_app() { echo "$data/releases/$(git rev-parse "$1^{tree}").apk"; }

keep_app() {
    cp "$1/app/build/outputs/apk/release/app-release.apk" "$2.new"
    mv "$2.new" "$2"
}

# One entry of the settings file, a Protocol Buffers message: map<string, Value>. The type is the
# number of the field in Value: 1 for a boolean, 3 for a small number, 5 for a text.
setting() {
    local LC_ALL=C name=$1 type=$2 value=$3 field
    case $type in
        1 | 3) printf -v field '\\x%02x\\x%02x' $((type * 8)) "$value" ;;
        5) printf -v field '\\x2a\\x%02x%s' ${#value} "$value" ;;
    esac
    local size
    size=$(printf "$field" | wc -c)
    printf "\\x0a\\x$(printf %02x $((${#name} + size + 4)))\\x0a\\x$(printf %02x ${#name})"
    printf %s "$name"
    printf "\\x12\\x$(printf %02x "$size")$field"
}

# Fills $work/data with what the app starts with: settings, and music in a folder of its own.
make_files() {
    local album song files=$work/data/files
    mkdir -p "$files/datastore" "$files/music"
    for album in "†††/(2014) Crosses" "Alphabet & Numbers/(1999) A's" "夜の駅/(2020) 最終電車"; do
        mkdir -p "$files/music/$album"
        for song in "01 - Alpha" "02 - Bravo" "03 - Charlie" "04 - Delta"; do
            cp crates/obelus-core/tests/audio/chord.opus "$files/music/$album/$song.opus"
        done
    done
    # The others have no tags, and are named after their files.
    mkdir "$files/music/Tagged"{,"/(2001) Tagged"}
    cp app/src/androidTest/assets/tagged.ogg "$files/music/Tagged/(2001) Tagged/01 - Tagged.ogg"
    {
        setting library_folder 5 "$app_data/files/music"
        # Never bother real servers.
        setting internet 1 0
        setting gain_measure 5 NOTHING_NEW
        setting pure_black 1 1
        setting forgotten_months 3 7
        setting cover_tap 5 Lyrics
    } >"$work/data/$settings_file"
}

# Replaces the app's files with those in a tar file.
put_files() {
    local owner
    as_root am force-stop "$app_id"
    quietly adb push "$1" /data/local/tmp/obelus-files.tar
    owner=$(as_root stat -c %u "$app_data")
    as_root tar -C "$app_data" -xf /data/local/tmp/obelus-files.tar
    as_root chown -R "$owner:$owner" "$app_data/files"
    ! as_root test -e "$app_data/databases" || as_root chown -R "$owner:$owner" "$app_data/databases"
    quietly as_root restorecon -RDF "$app_data"
}

open_app() { quietly adb shell am start -W -n "$app_id/.MainActivity"; }

has_all_songs() { [[ $(sql "SELECT COUNT(*) FROM Song") == "$song_count" ]]; }

# Whether nothing has been scanned for a while.
is_scanned() {
    local albums
    has_all_songs || return 1
    albums=$(sql "SELECT folder, fingerprint FROM Album ORDER BY folder")
    sleep 4
    [[ -n $albums && $(sql "SELECT folder, fingerprint FROM Album ORDER BY folder") == "$albums" ]]
}

has_version() { [[ $(sql "PRAGMA user_version") == "$1" ]]; }

# Not with a media key, which Android can still give to the debug app after its tests.
tap_play() {
    local left top right bottom window=/data/local/tmp/obelus-window.xml
    adb shell uiautomator dump "$window" >/dev/null
    read -r left top right bottom < <(adb shell cat "$window" |
        grep -oP 'content-desc="Play"[^>]* bounds="\K[^"]+' | tr -cs 0-9 ' ')
    [[ -n $bottom ]] && adb shell input tap $(((left + right) / 2)) $(((top + bottom) / 2))
}

has_plays() { (($(sql "SELECT COUNT(*) FROM Play") >= $1)); }

# Prints every row that was lost, changed or added, of a table.
differences() {
    local columns
    case $1 in
        Album) columns=folder,addedAt ;;
        Song) columns='path, "key"' ;;
        *) columns=$(sql "SELECT group_concat('\"' || name || '\"', ', ') FROM pragma_table_info('$1')" "$before") ;;
    esac
    # Fails if one of the columns is gone. If that is on purpose, leave it out here.
    sql "ATTACH '$before' AS old;
        SELECT 'before', * FROM (SELECT $columns FROM old.\"$1\" EXCEPT SELECT $columns FROM main.\"$1\");
        SELECT 'after', * FROM (SELECT $columns FROM main.\"$1\" EXCEPT SELECT $columns FROM old.\"$1\");
        SELECT 'before', COUNT(*) || ' rows' FROM old.\"$1\"
            HAVING COUNT(*) <> (SELECT COUNT(*) FROM main.\"$1\");"
}

is_scanned_table() { [[ " ${scanned_tables[*]} " == *" $1 "* ]]; }

setting_names() { grep -oP '"\K[a-z]+(_[a-z]+)*(?=")' | sort -u; }

check_update() {
    local started=$SECONDS old new old_data table tables found lost plays version _
    if [[ -z ${1:-} ]]; then
        # Without internet, the releases that are known here have to do.
        git fetch --quiet --tags origin 2>/dev/null || true
    fi
    release=${1:-$(git tag --list 'v*' --sort=-version:refname | head -n 1)}
    [[ -n $release ]] || {
        echo "There is no release to update from. Get the tags with: git fetch --tags" >&2
        exit 1
    }
    rm -rf "$work"
    mkdir -p "$work" "$data/releases"
    find "$data/releases" -type f -mtime +60 -delete

    old=$(kept_app "$release")
    if [[ ! -e $old ]]; then
        echo "Building $release, which is kept for the next time."
        mkdir "$work/source"
        git archive "$release" | tar -x -C "$work/source"
        build_app "$work/source"
        keep_app "$work/source" "$old"
        rm -rf "$work/source"
    fi
    new=
    [[ -n $(git status --porcelain) ]] || new=$(kept_app HEAD)
    if [[ -z $new || ! -e $new ]]; then
        build_app .
        # Nobody could tell later what this one contains if there are changes without a commit.
        keep_app . "${new:=$work/new.apk}"
    fi
    touch "$old" "$new"

    start_emulator
    adb uninstall "$app_id" >/dev/null 2>&1 || true
    quietly adb install "$old"
    adb shell appops set "$app_id" MANAGE_EXTERNAL_STORAGE allow
    make_files
    song_count=$(find "$work/data/files/music" -type f | wc -l)

    # The old version's data is kept as well, for as long as nothing that makes it changes.
    old_data=${old%.apk}-$(cat update-test/* "$work/data/$settings_file" | sha256sum | head -c 16).tar
    if [[ -e $old_data ]]; then
        touch "$old_data"
        put_files "$old_data"
    else
        tar -C "$work/data" -cf "$work/files.tar" files
        put_files "$work/files.tar"
        open_app
        eventually "all songs were found" is_scanned
        as_root am force-stop "$app_id"
        sql "$(<update-test/seed.sql)"
        # So that there is only one file, without a journal beside it.
        sql "PRAGMA wal_checkpoint(TRUNCATE)" >/dev/null
        adb exec-out su 0 tar -C "$app_data" -cf - files databases >"$old_data.new"
        mv "$old_data.new" "$old_data"
    fi
    as_root cp "$app_data/databases/library" "$before"
    tables=$(sql "SELECT name FROM sqlite_schema WHERE type = 'table' AND name NOT LIKE 'sqlite_%'
        AND name NOT IN ('room_master_table', 'android_metadata')" "$before")
    for table in $tables; do
        is_scanned_table "$table" || [[ $(sql "SELECT COUNT(*) FROM \"$table\"" "$before") != 0 ]] ||
            fail "update-test/seed.sql has to put something into the table $table."
    done

    adb logcat -b crash -c
    quietly adb install -r "$new"
    open_app
    version=$(cd app/schemas/* && printf '%s\n' *.json | sort -n | tail -n 1)
    eventually "the database had version ${version%.json}" has_version "${version%.json}"
    eventually "all songs were found again" is_scanned
    for _ in 1 2 3; do
        as_root am force-stop "$app_id"
        open_app
        sleep 2
        adb shell pidof "$app_id" >/dev/null || fail "the app closes after it was opened."
    done
    as_root am force-stop "$app_id"

    [[ $(sql "PRAGMA integrity_check") == ok ]] || fail "the database is damaged."
    found=$(sql "PRAGMA foreign_key_check")
    [[ -z $found ]] || fail "rows belong to others that don't exist:"$'\n'"$found"
    for table in $tables; do
        [[ $table == Album || $table == Song ]] || ! is_scanned_table "$table" || continue
        found=$(differences "$table")
        [[ -z $found ]] || fail "$table is not as it was before:"$'\n'"$(head -n 20 <<<"$found")"
    done
    adb exec-out su 0 cat "$app_data/$settings_file" | cmp --quiet - "$work/data/$settings_file" ||
        fail "the file with the settings has changed."
    lost=$(comm -23 <(git show "$release:$settings_code" | setting_names) <(setting_names <"$settings_code"))
    [[ -z $lost ]] || fail "these settings are gone, or have another name: $lost"

    # The queue goes on where it was, and is written to the history.
    plays=$(sql "SELECT COUNT(*) FROM Play")
    open_app
    eventually "there was a button to play" tap_play
    eventually "two songs were played" has_plays $((plays + 2))
    as_root am force-stop "$app_id"
    found=$(sql "ATTACH '$before' AS old;
        SELECT songPath FROM old.QueueItem JOIN old.QueueState ON position = \"index\" AND NOT original;
        SELECT songKey FROM Play ORDER BY id LIMIT 1 OFFSET $plays;")
    [[ $(sort -u <<<"$found" | wc -l) == 1 ]] || fail "another song played:"$'\n'"$found"

    found=$(adb logcat -b crash -d | grep -F -A 20 "$app_id" || true)
    [[ -z $found ]] || fail "the app crashed:"$'\n'"$found"
    echo "The update from $release keeps everything. This took $((SECONDS - started)) s."
}
