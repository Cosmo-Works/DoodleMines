#!/usr/bin/env bash
set -euo pipefail
export LC_ALL=C
umask 077
cd "$(dirname "$0")"
valid_config() {
    [[ -f game.conf && ! -L game.conf && -O game.conf && $(stat -c %a game.conf) == 600 ]] || return 1
    mapfile -t settings < game.conf || return 1
    local -A db=()
    local line
    for line in "${settings[@]}"; do
        [[ $line =~ ^(DB_HOST|DB_PORT|DB_NAME|DB_USER|DB_PASSWORD|DB_SSLMODE)=[[:graph:]]+$ ]] || return 1
        db[${line%%=*}]=${line#*=}
    done
    [[ ${#settings[@]} == 6 && ${#db[@]} == 6 &&
       ${db[DB_HOST]} =~ ^[a-zA-Z0-9.-]+$ && ${db[DB_NAME]} =~ ^[a-zA-Z0-9_-]+$ &&
       ${db[DB_PORT]} =~ ^[1-9][0-9]{0,4}$ && ${db[DB_PORT]} -le 65535 &&
       ( ${db[DB_SSLMODE]} == verify-full || ( ${db[DB_SSLMODE]} == disable &&
         ${db[DB_HOST]} =~ ^(localhost|127\.0\.0\.1)$ ) ) ]]
}

if ! valid_config; then
    echo 'Provision a private, valid game.conf first' >&2
    exit 1
fi
if [[ ${1-} == --check-config ]]; then exit 0; fi
if [[ ${1-} == --run ]]; then
    cd releases/current
    export "${settings[@]}"
    export MC_HOST=127.0.0.1 WEB_HOST=127.0.0.1 MC_PORT=25565 WEB_PORT=8080
    exec java -cp 'lib/*' dev.cosmoworks.deepcore.DoodleMines
fi
unset settings

cd releases
stage=$(mktemp -d .stage.XXXXXXXX)
trap 'rm -rf "$stage"' EXIT

switch_link() {
    ln -s "$1" "$stage/link"
    mv -Tf "$stage/link" "$2"
}

restart() {
    systemctl --user restart doodlemines.service || return 1
    for _ in {1..20}; do
        sleep 2
        if curl -qfs --noproxy '*' --max-time 2 http://127.0.0.1:8080/api/summary |
            jq -e '.server | type == "object"' >/dev/null &&
            timeout 2 bash -c 'exec 3<>/dev/tcp/127.0.0.1/25565' 2>/dev/null &&
            systemctl --user is-active --quiet doodlemines.service; then
            return 0
        fi
    done
    return 1
}

rollback() {
    echo "Rejecting $(cat pending)" >&2
    if [[ -L previous ]]; then
        switch_link "$(readlink previous)" current
        restart
    else
        rm -f current
        systemctl --user stop doodlemines.service
    fi
    mv -f pending rejected
    exit 1
}

# An interrupted deployment must recover even if GitHub is unreachable.
if [[ -f pending ]]; then rollback; fi

repo=Cosmo-Works/DoodleMines
asset=doodlemines.tar.gz
fetch=(curl -qfsSL --proto '=https' --proto-redir '=https' --connect-timeout 10 --max-time 180)
metadata=$("${fetch[@]}" --max-filesize 1048576 "https://api.github.com/repos/$repo/releases/latest" |
    jq -ers --arg name "$asset" '
      select(length == 1) | .[0] | select(.draft == false and .prerelease == false)
      | .tag_name as $tag | select($tag | test("^doodle-[0-9a-f]{40}\\z"))
      | [.assets[] | select(.name == $name)] | select(length == 1) | .[0]
      | select(.state == "uploaded" and (.digest | test("^sha256:[0-9a-f]{64}\\z")))
      | [$tag, .digest[7:]] | @tsv')
read -r tag digest <<< "$metadata"
old=
if [[ -L current ]]; then old=$(readlink current); fi
if [[ $tag == "$old" || -f rejected && $tag == "$(cat rejected)" ]]; then exit 0; fi

archive=$stage/$asset
"${fetch[@]}" --max-filesize 268435456 "https://github.com/$repo/releases/download/$tag/$asset" > "$archive"
printf '%s  %s\n' "$digest" "$archive" | sha256sum --check
tar --quoting-style=escape -tzvf "$archive" | awk '
    NF != 6 || $1 !~ /^-/ || $6 !~ /^lib\/[a-zA-Z0-9_+.-]+\.jar$/ || seen[$6]++ { exit 1 }
    { size += $3 }
    END { if (!NR || size > 536870912) exit 1 }'
mkdir "$stage/game"
tar -xzf "$archive" --no-same-owner --no-same-permissions -C "$stage/game"

for dir in doodle-*; do
    if [[ $dir =~ ^doodle-[0-9a-f]{40}$ && $dir != "$old" ]]; then rm -rf "$dir"; fi
done
mv "$stage/game" "$tag"
if [[ -n $old ]]; then switch_link "$old" previous; fi
echo "$tag" > pending
switch_link "$tag" current
restart || rollback
rm pending
echo "Running $tag"
