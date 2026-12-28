#!/usr/bin/env bash
set -euo pipefail
unset DB_PASSWORD

scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
cp deploy/update.sh "$scratch/"
updater=$scratch/update.sh
mkdir "$scratch/releases"
cd "$scratch/releases"
mkdir lib
echo game > lib/deepcore.jar
tar -czf package.tar.gz lib/*.jar
digest=$(sha256sum package.tar.gz)
digest=sha256:${digest%% *}
first=doodle-$(printf 'a%.0s' {1..40})
second=doodle-$(printf 'b%.0s' {1..40})
third=doodle-$(printf 'c%.0s' {1..40})

release() {
    jq -n --arg tag "$1" --arg digest "${2-$digest}" '{
        draft:false, prerelease:false, tag_name:$tag,
        assets:[{name:"doodlemines.tar.gz",state:"uploaded",digest:$digest}]
    }' > metadata
}

curl() {
    if [[ -v DB_PASSWORD || $* == *fixture* ]]; then exit 99; fi
    case "${!#}" in
        https://api.github.com/repos/Cosmo-Works/DoodleMines/releases/latest) touch fetched; cat metadata ;;
        https://github.com/Cosmo-Works/DoodleMines/releases/download/"$(jq -r .tag_name metadata)"/doodlemines.tar.gz)
            echo download >> actions
            cat package.tar.gz ;;
        http://127.0.0.1:8080/api/summary) echo '{"server":{}}' ;;
        *) echo unexpected-request >> actions; exit 99 ;;
    esac
}
systemctl() {
    case "$*" in
        '--user restart doodlemines.service')
            readlink current >> actions
            [[ $(readlink current) != "${cannot_start-}" ]] ;;
        '--user stop doodlemines.service') echo stop >> actions ;;
        '--user is-active --quiet doodlemines.service') return 0 ;;
        *) exit 99 ;;
    esac
}
timeout() { [[ $(readlink current) != "${offline-}" ]]; }
sleep() { :; }
export -f curl systemctl timeout sleep

reject() {
    if bash "$updater"; then echo 'Expected rejection' >&2; exit 1; fi
}

release "$first" "sha256:$(printf '%064d' 0)"
reject
[[ ! -e fetched && ! -e actions ]]
config=$scratch/game.conf
cat > "$config" <<'CONFIG'
DB_HOST=db.invalid
DB_NAME=test
DB_USER=test
DB_PORT=5432
DB_SSLMODE=verify-full
DB_PASSWORD=fixture
CONFIG
chmod 644 "$config"
reject
chmod 600 "$config"
mv "$config" private
ln -s "$PWD/private" "$config"
reject
rm "$config"
umask 077
sed 's/verify-full/disable/' private > "$config"
reject
sed 's/fixture$//' private > "$config"
reject
[[ ! -e fetched && ! -e actions ]]
mv private "$config"
bash "$updater" --check-config
cat > "$scratch/java" <<'JAVA'
#!/usr/bin/env bash
[[ $DB_PASSWORD == fixture && $DB_HOST == db.invalid && $DB_PORT == 5432 &&
    -f lib/deepcore.jar && $* == '-cp lib/* dev.cosmoworks.deepcore.DoodleMines' ]] && touch started
JAVA
chmod +x "$scratch/java"
reject
[[ ! -L current && $(cat actions) == download ]]
release "$first" ""
reject
release "$first"$'\n'
reject
release "$first"
jq '.assets += .assets' metadata > duplicate
mv duplicate metadata
reject
[[ $(cat actions) == download ]]

ln -s /dev/null lib/link.jar
tar -czf package.tar.gz lib/*.jar
bad=$(sha256sum package.tar.gz)
release "$first" "sha256:${bad%% *}"
reject
[[ ! -L current && $(wc -l < actions) == 2 ]]
tar -czf package.tar.gz lib/deepcore.jar
digest=$(sha256sum package.tar.gz)
digest=sha256:${digest%% *}
: > actions
release "$second"
export offline=$second
reject
[[ ! -L current && $(tail -n1 actions) == stop ]]
: > actions
release "$first"
bash "$updater"
cmp lib/deepcore.jar current/lib/deepcore.jar
PATH="$scratch:$PATH" bash "$updater" --run
[[ -f current/started ]]
bash "$updater"
[[ $(cat actions) == "$(printf 'download\n%s' "$first")" ]]

rm rejected
release "$second"
unset offline
export cannot_start=$second
reject
[[ $(readlink current) == "$first" && $(tail -n2 actions) == "$(printf '%s\n%s' "$second" "$first")" ]]
cp actions expected
bash "$updater"
cmp actions expected

release "$third"
bash "$updater"
[[ $(readlink current) == "$third" && $(readlink previous) == "$first" && ! -e $second ]]
echo "$third" > pending
reject
[[ $(readlink current) == "$first" && $(cat rejected) == "$third" && ! -e pending ]]
echo 'Updater checks passed'
