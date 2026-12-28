# Doodle Mines on Amazon Linux 2023 ARM64

## Before any release

Use a dedicated host with outbound HTTPS to GitHub and its release CDN. Leave inbound ports closed. Minecraft uses offline identity on loopback and the dashboard is private. Give the game account no sudo, Docker access, SSH keys or cloud credentials. GitHub needs no access to the machine.

Restrict who can change the workflow, tags and releases in `Cosmo-Works/DoodleMines`. Every stable release publisher can run code as the game user and read its credentials. The [GitHub asset digest](https://docs.github.com/en/rest/releases/assets) verifies the bytes, not the publisher.

Back up PostgreSQL and any previous installation first. The game creates tables and indexes on startup. Use a dedicated database role with those rights and a JVM-trusted database certificate for remote connections. An update disconnects players. Rollback only changes the game files, so keep database changes backward compatible.

## Provision once

Use an existing private management connection. These examples use its SSH alias `host`. Inspect the machine first. Expect ARM64, Java 25, GNU tar, available local ports 8080 and 25565 and an unused account name.

```sh
ssh -t host 'uname -m && java -version && command -v bash curl jq tar gzip sha256sum awk timeout && ss -ltn'
ssh -t host 'getent passwd doodle'
```

On a fresh system, install any missing prerequisites, create the unprivileged user and [enable lingering](https://www.freedesktop.org/software/systemd/man/latest/loginctl.html) so user services can start at boot. Confirm the system Java is 25 before continuing.

```sh
ssh -t host 'sudo dnf install java-25-amazon-corretto-headless jq tar gzip'
ssh -t host 'sudo useradd --create-home --user-group doodle'
ssh -t host 'sudo loginctl enable-linger doodle'
ssh -t host 'sudo -iu doodle'
```

Run the remaining commands as `doodle`. Start in a reviewed copy of this `deploy/` directory, separate from the install directory. No repository checkout or token is needed on the server.

```sh
export XDG_RUNTIME_DIR=/run/user/$(id -u)
umask 077
install -d -m 700 ~/doodlemines/releases ~/.config/systemd/user
install -m 600 update.sh ~/doodlemines/
install -m 600 doodlemines*.service doodlemines-update.timer ~/.config/systemd/user/
systemctl --user daemon-reload
```

**Provision secrets before publishing or enabling anything.** Use the host's secret manager or a private editor without swap or backups to create `~/doodlemines/game.conf`. Keep it outside Git, Actions, logs and shell history. Use a regular file owned by `doodle` with mode 0600. Supply exactly these six keys, one literal `KEY=value` per line, printable ASCII without spaces, LF endings, no shell quoting or expansion.

- `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD`
- `DB_SSLMODE=verify-full` for remote databases. Only localhost or 127.0.0.1 can use `disable`.

Verify configuration without displaying it. Stop on any error.

```sh
bash ~/doodlemines/update.sh --check-config
```

## Publish and start

Restrict the GitHub `production` environment to the `main` branch. Only the release job uses this environment and it authenticates with the built-in `GITHUB_TOKEN`. Never add database credentials to GitHub.

In GitHub select **Actions → Doodle Mines → Run workflow**, select `main` and run once for a new commit. Wait for **CI green** and **release**. Check the latest stable release is `doodle-<40 lowercase commit hex digits>` with `doodlemines.tar.gz`. Pushes alone do not release.

Start the updater through systemd so runs cannot overlap. Verify the first install before enabling boot startup and five-minute polling. Later releases need only the workflow step.

```sh
systemctl --user start doodlemines-update.service
systemctl --user is-active doodlemines.service
readlink ~/doodlemines/releases/current
curl -fsS --noproxy '*' http://127.0.0.1:8080/api/summary | jq -e '.server | type == "object"'
ss -ltn 'sport = :25565'
systemctl --user enable doodlemines.service
systemctl --user enable --now doodlemines-update.timer
systemctl --user list-timers doodlemines-update.timer
```

Repeat the checks after the next planned reboot. The timer only updates JARs. Install changes to the updater and units separately.

## Recover

Inspect `journalctl --user -u doodlemines-update.service -u doodlemines.service -n 50` privately. Failed downloads leave the running game untouched. A failed restart or 20 unsuccessful probes restores the old build, or stops the game on first install. The rejected tag stays blocked. After correcting a first-install issue, remove only `~/doodlemines/releases/rejected` and repeat the start checks.

For manual rollback after a successful upgrade, disable polling, wait until the updater is inactive and confirm `previous` points to the desired build. The next update replaces that backup.

```sh
systemctl --user disable --now doodlemines-update.timer
systemctl --user is-active doodlemines-update.service
cd ~/doodlemines/releases
readlink previous
test -d previous/lib && ln -s "$(readlink previous)" restore && mv -Tf restore current && systemctl --user restart doodlemines.service
```

Repeat the health checks. Keep polling off until a corrected release is latest. To retire the install, disable the timer as above, wait for the updater to finish and run `systemctl --user disable --now doodlemines.service`. Disable lingering only for a dedicated unused account from the management machine.

```sh
ssh -t host 'sudo loginctl disable-linger doodle'
```
