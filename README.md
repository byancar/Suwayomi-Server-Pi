# Suwayomi-Server-Pi

Suwayomi-Server-Pi is an independently maintained fork of [Suwayomi-Server](https://github.com/Suwayomi/Suwayomi-Server) focused on **ARM64 (AArch64)**, especially Orange Pi boards running 64-bit Linux.

Suwayomi-Server-Pi complements the original Suwayomi-Server project and does not replace it. A weekly workflow keeps `master` in sync with the original repository and opens a pull request to review new changes before they reach `release/orangepi`.

The fork's Node.js LTS pin is fork-specific and must not be overwritten by upstream updates: `.nvmrc` sets the Node.js LTS version, and the [Orange Pi release workflow](.github/workflows/release_orangepi.yml) reads it for the full-image WebView test.

| Build                                                                                         | Stable                                                                                                                                                                   | Preview                                                                                                                                                                                                                                           | Support Server |
|-----------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|---------|
| ![CI](https://github.com/Suwayomi/Suwayomi-Server/actions/workflows/build_push.yml/badge.svg) | [![stable release](https://img.shields.io/github/release/Suwayomi/Suwayomi-Server.svg?maxAge=3600&label=download)](https://github.com/Suwayomi/Suwayomi-Server/releases) | [![preview](https://img.shields.io/badge/dynamic/json?url=https://github.com/Suwayomi/Suwayomi-Server-preview/raw/main/index.json&label=download&query=$.latest&color=blue)](https://github.com/Suwayomi/Suwayomi-Server-preview/releases/latest) | [![Discord](https://img.shields.io/discord/801021177333940224.svg?label=discord&labelColor=7289da&color=2c2f33&style=flat)](https://discord.gg/DDZdqZWaHA) |

## Table of Contents
- [What is Suwayomi?](#what-is-suwayomi)
  - [Features](#features)
- [Suwayomi client projects](#suwayomi-client-projects)
  - [Integrated clients](#integrated-clients)
  - [Other clients](#other-clients-potentially-inactive-or-abandoned)
- [Downloading and Running the app](#downloading-and-running-the-app)
  - [Run from source on Windows or Linux](#run-from-source-on-windows-or-linux)
  - [Using Operating System Specific Bundles](#using-operating-system-specific-bundles)
    - [Windows](#windows)
    - [macOS](#macos)
    - [GNU/Linux](#gnulinux)
    - [Orange Pi (ARM64)](#orange-pi-arm64)
      - [Run the Orange Pi build with Docker](#run-the-orange-pi-build-with-docker)
  - [Other methods of getting Suwayomi](#other-methods-of-getting-suwayomi)
    - [Docker](#docker)
    - [Arch Linux](#arch-linux)
    - [Debian/Ubuntu](#debianubuntu)
    - [NixOS](#nixos)
  - [Advanced Methods](#advanced-methods)
    - [Running the jar release directly](#running-the-jar-release-directly)
    - [Using Suwayomi Remotely](#using-suwayomi-remotely)
  - [Syncing With Mihon (Tachiyomi) and Neko](#syncing-with-mihon-tachiyomi-and-neko)
    - [The Suwayomi extension and tracker](#the-suwayomi-extension-and-tracker)
    - [The Suwayomi merge source in Neko](#the-suwayomi-merge-source-in-neko)
    - [Other methods](#other-methods)
  - [Troubleshooting and Support](#troubleshooting-and-support)
  - [Contributing and Technical info](#contributing-and-technical-info)
  - [Translation](#translation)
  - [Credit](#credit)
  - [License](#license)
  - [Disclaimer](#disclaimer)
<!-- Generated with https://ecotrust-canada.github.io/markdown-toc/ -->

# What is Suwayomi?
<img src="https://github.com/Suwayomi/Suwayomi-Server/raw/master/server/src/main/resources/icon/faviconlogo.png" alt="drawing" width="200"/>

A free and open source manga reader server that runs extensions built for [Mihon (Tachiyomi)](https://mihon.app/).

Suwayomi is an independent Mihon (Tachiyomi) compatible software and is **not a Fork of** Mihon (Tachiyomi).

Suwayomi-Server is as multi-platform as you can get. Any platform that runs java and/or has a modern browser can run it. This includes Windows, Linux, macOS, chrome OS, etc. Follow [Downloading and Running the app](#downloading-and-running-the-app) for installation instructions.

You can use Mihon (Tachiyomi) to access your Suwayomi-Server. For more info look [here](#syncing-with-mihon-tachiyomi-and-neko).

## Features
> [!NOTE]
>
> These are capabilities of Suwayomi-Server, the actual working support is provided by each front-end app, checkout their respective readme for more info.

- Installing and executing Mihon (Tachiyomi)'s Extensions, So you'll get the same sources
- Searching and browsing installed sources
- A library to save your mangas and categories to put them into
- Automated library updates to check for new chapters
- Automated download of new chapters
- Viewing latest updated chapters
- Ability to download Manga for offline read
- Backup and restore support powered by Mihon (Tachiyomi)-compatible Backups
- Automated backup creations
- Tracking via [MyAnimeList](https://myanimelist.net/), [AniList](https://anilist.co/), [MangaUpdates](https://www.mangaupdates.com/), etc.
- [FlareSolverr](https://github.com/FlareSolverr/FlareSolverr) support to bypass Cloudflare protection
- Automated WebUI updates (supports the default WebUI, VUI and Tsumiru)
- OPDS and OPDS-PSE support (endpoint: `/api/opds/v1.2`)

# Suwayomi Client Projects
**You need a client/user interface app as a front-end for Suwayomi-Server, if you [Directly Download Suwayomi-Server](https://github.com/Suwayomi/Suwayomi-Server/releases/latest) you'll get a bundled version of [Suwayomi-WebUI](https://github.com/Suwayomi/Suwayomi-WebUI) with it.**

Here's a list of known clients/user interfaces for Suwayomi-Server (checkout the respective GitHub repository for their features):

##### Integrated clients

These clients are built-in options, and the server can keep them automatically up-to-date.

- [Suwayomi-WebUI](https://github.com/Suwayomi/Suwayomi-WebUI): Web app, PWA
- [Suwayomi-VUI](https://github.com/Suwayomi/Suwayomi-VUI): Web app, PWA
- [Suwayomi-Tsumiru](https://github.com/Suwayomi/Suwayomi-Tsumiru): Web app, PWA; Android, iOS and desktop apps (Windows, Linux, macOS)

##### Other clients (potentially inactive or abandoned)
- [Suwayomi-Bunko](https://github.com/Suwayomi/Suwayomi-Bunko): Android app; native Jetpack Compose GraphQL client with offline chapter downloads; requires access to a running server
- [Kaori](https://github.com/riyaniii/Kaori): A comic reader for GNOME, with a beautiful libadwaita UI, and natural touchpad gestures.
- [Tachidesk-VaadinUI](https://github.com/Suwayomi/Tachidesk-VaadinUI): Desktop app (windows, linux, mac); UI in the browser, manages its own suwayomi server instance
- [Moku](https://github.com/Youwes09/Moku): Desktop app (windows, linux, mac), can manage its own suwayomi server instance
- [Tachidesk-JUI](https://github.com/Suwayomi/Tachidesk-JUI): Desktop app (windows, linux, mac); can manage its own suwayomi server instance
- [Tachidesk-Sorayomi](https://github.com/Suwayomi/Tachidesk-Sorayomi): Web app; Desktop app (windows, linux, mac); Android app; requires access to a running server
- [Tachidesk-qtui](https://github.com/Suwayomi/Tachidesk-qtui): Android app; iOS app Desktop app (linux); requires access to a running server
- [Suwayomi Client for KOReader](https://github.com/LK4D4/suwayomi.koplugin): KOReader plugin; works anywhere KOReader can run (Android, Kindle, Kobo, etc.); requires access to a running server

# Downloading and Running the app
## Run from source on Windows or Linux

Install Git, a JDK (Java 25 is used in CI) and GNU Make. On Windows, run `winget install --id GnuWin32.Make -e` and reopen PowerShell with `make.exe` on your PATH. On Debian or Ubuntu, install Make with `sudo apt install make`.

From the repository root, run `make run`. The Makefile selects `gradlew.bat` on Windows and `./gradlew` on Linux. The first launch downloads Gradle, dependencies and the WebUI. Open [localhost:4567](http://localhost:4567) and press Ctrl+C in the terminal to stop the server.

| Command | Result |
| --- | --- |
| `make build` | Build the JAR with the bundled WebUI in `server/build/` |
| `make test` | Run the Gradle tests |
| `make lint` | Check Kotlin formatting |
| `make clean` | Remove Gradle build outputs |

To run directly through the wrapper, use `.\gradlew.bat :server:downloadWebUI :server:run` in PowerShell or `./gradlew :server:downloadWebUI :server:run` on Linux.

## Using Operating System Specific Bundles
To facilitate the use of Suwayomi we provide bundle releases that include The Java Runtime Environment, ElectronJS and the Suwayomi-Launcher.

If a bundle for your operating system or cpu architecture is not provided then refer to [Advanced Methods](#advanced-methods)

### Windows
Download the latest `win64`(Windows 64-bit) release from [the releases section](https://github.com/Suwayomi/Suwayomi-Server/releases) or a preview one from [the preview repository](https://github.com/Suwayomi/Suwayomi-Server-preview/releases).

Unzip the downloaded file and double-click on one of the launcher scripts.

### macOS
Download the latest `macOS-x64`(older macOS systems) or `macOS-arm64`(Apple M1 and newer) release from [the releases section](https://github.com/Suwayomi/Suwayomi-Server/releases) or a preview one from [the preview repository](https://github.com/Suwayomi/Suwayomi-Server-preview/releases).

Unzip the downloaded file and double-click on one of the launcher scripts.

### GNU/Linux
Download the latest `linux-x64`(x86_64) release from [the releases section](https://github.com/Suwayomi/Suwayomi-Server/releases) or a preview one from [the preview repository](https://github.com/Suwayomi/Suwayomi-Server-preview/releases).

`tar xvf` the downloaded file and double-click on one of the launcher scripts or run them using the terminal.

#### WebView support (GNU/Linux)

WebView support is implemented via [JCEF](https://github.com/JetBrains/jcef).
This is optional, and is only necessary to support some extensions.

To have a functional WebView, some X11 dependencies are required for rendering Chromium.
These include `libxrender`, `libxcomposite` `libxdamage`, `libxkbcommon` and `libxtst`.

A CEF server is launched on startup, which loads the X11 libraries.
If those are missing, you should see "Could not load 'jcef' library".
If so, use `ldd ~/.local/share/Tachidesk/bin/kcef/libjcef.so | grep not` to figure out which libraries are not found on your system.

Refer to the [Dockerfile](https://github.com/Suwayomi/Suwayomi-Server-docker/blob/main/Dockerfile) for more details.

Note that it is required to have an X session active and available to Suwayomi (i.e. `DISPLAY` is set).
It is not enough to have `WAYLAND_DISPLAY`, if your environment does not provide xwayland (or if you run Suwayomi as a service), you need to use a tool like [`Xvfb`](https://en.wikipedia.org/wiki/Xvfb).
The Dockerfile linked above also does this.

### Orange Pi (ARM64)

The `release/orangepi` branch builds a Debian package for 64-bit Orange Pi systems, including Debian, Ubuntu, and Armbian. On the Orange Pi, run `dpkg --print-architecture` and check that it prints `arm64`.

Open the latest successful [Orange Pi build](https://github.com/byancar/Suwayomi-Server-Pi/actions/workflows/release_orangepi.yml?query=branch%3Arelease%2Forangepi). In **Artifacts**, download `suwayomi-server-orangepi-arm64`, unzip it, and verify the package from the extracted directory.

```bash
sha256sum -c SHA256SUMS
```

#### Install the Debian package

The package needs a Java 21 runtime available through APT, such as `openjdk-21-jre` or `zulu21-jre`. Run these commands from the directory containing the extracted `.deb`.

```bash
sudo apt update
sudo apt install ./Suwayomi-Server-*-debian-arm64.deb
sudo systemctl enable --now suwayomi-server
```

Open `http://<orange-pi-ip>:4567` in your browser. The service stores data in `/var/lib/suwayomi` and reads its startup options from `/etc/suwayomi/server.conf`.

On the first startup after upgrading, migration M0069 builds library and chapter indexes. Allow extra startup time for large libraries. Keep a backup before upgrading. See the [performance notes](docs/memory.md#desempenho-da-biblioteca) for measurements on the Orange Pi 4 Pro.

If FlareSolverr returns a browser preview for a JSON endpoint, the server validates the JSON before forwarding it. An `Invalid fallback` warning includes the host and original HTTP status. A 200 from FlareSolverr alone does not confirm that the source returned usable data.

#### Orange Pi WebUI

The [Pi server images](https://github.com/byancar/Suwayomi-Server-Pi/tree/release/orangepi/orangepi) include a verified build of [Suwayomi-WebUI-Pi](https://github.com/byancar/Suwayomi-WebUI-Pi) alongside the standard client. The first Pi bundle is [r3611](https://github.com/byancar/Suwayomi-WebUI-Pi/releases/tag/orangepi-eb9a52e15448). Both clients use the same server, library and accounts. The choice applies to everyone using this server.

1. From the Pi server's `orangepi` directory, run `docker compose pull suwayomi` and `docker compose up -d suwayomi`. Keep the existing data mounts. If you already use a different custom client, set `ORANGEPI_WEBUI_DIR=` in your Compose `.env` before upgrading to keep using it.
2. Open **Settings → WebUI → Flavor** (`/settings/webui`) and select **Custom**. The Pi client calls this option **Orange Pi (Custom)**. The update channel does not select the Pi client.
3. Run `docker compose restart suwayomi` and reload the page. If needed, force a reload. Check `/orangepi-version.txt` on the same server for the WebUI commit. The first package reports `eb9a52e15448f8b4917a3170ca8b91b4baf299a0`.
4. To switch back, select **WebUI** and restart the server. The original files stay in place. To disable the Pi override without using the app, set `ORANGEPI_WEBUI_DIR=` in `.env` and run `docker compose up -d --force-recreate suwayomi`.

##### Install a specific front-end release

The server image pins a tested client. The original WebUI updater is disabled in Custom mode. To use another [Pi release](https://github.com/byancar/Suwayomi-WebUI-Pi/releases), download its ZIP and checksum into a new directory. On Linux, run these commands from the Pi server's `orangepi` directory, adjusting `tag` as needed.

```bash
(
  set -eu
  tag=orangepi-eb9a52e15448
  base="https://github.com/byancar/Suwayomi-WebUI-Pi/releases/download/$tag"
  mkdir "$tag"
  cd "$tag"
  curl -fSL "$base/Suwayomi-WebUI-Pi.zip" -o Suwayomi-WebUI-Pi.zip
  curl -fSL "$base/SHA256SUMS" -o SHA256SUMS
  sha256sum -c SHA256SUMS
  unzip -q Suwayomi-WebUI-Pi.zip -d site
  test -s site/index.html && cat site/orangepi-version.txt
)
```

For Docker, mount the extracted `site` directory read-only at `/opt/webUI-Pi` in the `suwayomi` service and recreate the container. For example, add `- ./orangepi-eb9a52e15448/site:/opt/webUI-Pi:ro` under `volumes`. Remove the mount and recreate to restore the pinned build. For a native Pi server, set `ORANGEPI_WEBUI_DIR` to the absolute path of `site` in the server's environment before startup. The Debian package does not include this extra client. Only use a trusted release because the client runs with access to your server session.

#### Run the Orange Pi build with Docker

Use the [public ARM64 images](https://github.com/byancar/Suwayomi-Server-Pi/pkgs/container/suwayomi-server-pi) on an Orange Pi 4 Pro running 64-bit Linux. Compose pulls the server and WebUI together. The Debian package is only needed for a native installation.

| Image | Rolling tag | Pinned example |
| --- | --- | --- |
| Lite (default) | `orangepi` | `orangepi-v2.4.2518` |
| Full with Xvfb and WebView enabled | `orangepi-full` | `orangepi-full-v2.4.2518` |

Both [v2.4.2518 ARM64 builds](https://github.com/byancar/Suwayomi-Server/actions/runs/49286563505) passed the health, WebUI, metrics and shutdown checks. Test Chromium-dependent extensions on your board before relying on them.

For a fresh install, run the following in Bash with Git, curl and Docker Compose v2 installed. Use the account that will own the data.

```bash
git clone --single-branch -b release/orangepi https://github.com/byancar/Suwayomi-Server-Pi.git
cd Suwayomi-Server-Pi/orangepi
mkdir -p data/{downloads,backups,local,tmp}
printf 'PUID=%s\nPGID=%s\n' "$(id -u)" "$(id -g)" > .env
docker compose up -d
docker compose ps
curl --retry 30 --retry-delay 3 --retry-connrefused -fsS http://localhost:4567/health
```

Open `http://<orange-pi-ip>:4567` on your LAN. Use `docker compose logs -f suwayomi` to inspect startup. To reuse an existing installation, stop it, back up its data and set `DATA_DIR`, `DOWNLOADS_DIR`, `BACKUPS_DIR` and `LOCAL_DIR` in `.env` to the existing absolute paths before starting Compose. Create each directory with write access for the configured UID and GID.

| PROFILE | Java heap | Parallel sources | Suggested MEM_LIMIT |
| --- | ---: | ---: | ---: |
| lite (default) | 384 MiB | 1 | 900m |
| balanced | 768 MiB | 2 | 1600m |
| performance | 1536 MiB | 4 | 3g |

Set both `PROFILE` and `MEM_LIMIT` in `.env`. These are starting points for testing. `PROFILE=auto` chooses at startup based on available RAM and the cgroup v2 memory limit. Use `JAVA_HEAP`, `MAX_SOURCES`, `CPUS` and `PORT` for individual overrides. The optional `TAG=orangepi-full` image includes Xvfb and enables WebView. Allow extra RAM for Chromium and check your extensions on ARM64.

- At startup, `THUMBNAIL_DAYS=14` and `THUMBNAIL_MIB=128` remove old temporary thumbnails and clear that cache if it still exceeds the size budget.
- `MIN_FREE_MIB=512` pauses new chapters on low download space and checks temporary storage between pages. Work resumes when space becomes available.
- `DOWNLOAD_KIB_PER_SEC=0` disables pacing. A positive value spaces out pages per source based on their saved size. Individual requests can burst above that rate.
- `BACKUP_DAYS=1` and `BACKUP_RETENTION=14` schedule daily application backups with two weeks of retention. Copy backups off the device. Restore them through the WebUI and back up downloaded files separately.
- `ORANGEPI_METRICS=true` enables Prometheus text at `/metrics` with heap, free space and thermal zone 0 when readable. Use the same access controls as the WebUI.
- H2 is the default. For a fresh PostgreSQL installation, set a strong `POSTGRES_PASSWORD` in `.env` and use `docker compose -f compose.yaml -f compose.postgres.yaml up -d`. Keep both file arguments for future Compose commands. Switching databases requires a backup and restore.

To pin a tested release, add `TAG=orangepi-v2.4.2518` to `.env`. To follow a rolling tag, use `TAG=orangepi` or `TAG=orangepi-full`. Apply changes with `docker compose pull && docker compose up -d`. For a specific image, set `TAG=orangepi-<full-commit-sha>` or `TAG=orangepi-full-<full-commit-sha>` and recreate the container. Back up the database before upgrading in case a migration requires restoring it on rollback.

#### Recover a locked Chromium profile

Full holds an exclusive filesystem lock on the data directory for the server lifetime. Use one instance per data directory on storage that supports `flock`. After a container replacement, startup removes stale Chromium links only when the lock target matches the recorded previous owner.

If startup reports an unknown owner, stop Suwayomi and verify that no other container, host or Chromium process uses the profile. Back up `data/cache/kcef` with symlinks preserved. Move only the `SingletonLock`, `SingletonCookie` and `SingletonSocket` symlinks to a separate backup directory, then start the service and open a WebView. Substitute your configured data directory for `data`. If another instance holds the filesystem lock, stop that instance before retrying.

## Other methods of getting Suwayomi
### Docker
Check our Official Docker release [Suwayomi Container](https://github.com/orgs/Suwayomi/packages/container/package/tachidesk) for running Suwayomi Server in a docker container. Source code for our container is available at [docker-tachidesk](https://github.com/Suwayomi/docker-tachidesk), an example compose file can also be found there. By default, the server will be running on http://localhost:4567 open this url in your browser.

### Arch Linux
You can install Suwayomi from the AUR:
```
yay -S suwayomi-server-bin
```

### Debian/Ubuntu
Download the latest deb package from the release section.

> [!CAUTION]
> These options are outdated and unmaintained ([relevant issue](https://github.com/Suwayomi/Suwayomi-Server/issues/1318))
> ### MPR
> ```
> git clone https://mpr.makedeb.org/tachidesk-server.git
> cd tachidesk-server
> makedeb -si
> ```
> ### Ubuntu
> ```
> sudo add-apt-repository ppa:suwayomi/tachidesk-server
> sudo apt update
> sudo apt install tachidesk-server
> ```

### NixOS
You can deploy Suwayomi on NixOS using the module `services.suwayomi-server` in your configuration:

```
{
  services.suwayomi-server = {
    enable = true;
  };
}
```

For more information, see [the NixOS manual](https://nixos.org/manual/nixos/stable/#module-services-suwayomi-server).

You can also directly use the package from [nixpkgs](https://search.nixos.org/packages?channel=unstable&type=packages&query=suwayomi-server).

## Advanced Methods
### Running the jar release directly
In order to run the app you need the following:
- The jar release of Suwayomi-Server
- The Java Runtime Environment(JRE) 21 or newer
- A Browser like Google Chrome, Firefox, Edge, etc.
- ElectronJS (optional)

Download the latest `.jar` release from [the releases section](https://github.com/Suwayomi/Suwayomi-Server/releases) or a preview jar build from [the preview repository](https://github.com/Suwayomi/Suwayomi-Server-preview/releases).

Make sure you have The Java Runtime Environment installed on your system, Double-click on the jar file or run `java -jar Suwayomi-Server-vX.Y.Z-rxxxx.jar` from a Terminal/Command Prompt window to run the app which will open a new browser window automatically.

### Using Suwayomi Remotely
You can run Suwayomi on your computer or a server and connect to it remotely through one of our clients or the bundled web interface with a web browser. This method of using Suwayomi is requiring a bit of networking/firewall/port forwarding/server configuration/etc. knowledge on your side, if you can run a Minecraft server and configure it, then you are good to go.

Check out [this wiki page](https://github.com/Suwayomi/Suwayomi-Server/wiki/Configuring-Tachidesk-Server) for a guide on configuring Suwayomi-Server. 

If you face issues with your setup then we are happy to provide help, just join our discord server(a discord badge is on the top of the page, you are just a click-clack away!).

## Syncing With Mihon (Tachiyomi) and Neko
### The Suwayomi extension and tracker
- You can install and configure the `Suwayomi` [extension](https://github.com/Suwayomi/tachiyomi-extension) inside Mihon (Tachiyomi) and forks.
- The extension will load your Suwayomi library.
- By manipulating extension search filters you can browse your categories.
- You can enable the Suwayomi tracker to track reading progress with your Suwayomi server.
  - Note: to sync from
    - Mihon (Tachiyomi) to Suwayomi: Mihon (Tachiyomi) automatically updates the chapters read status when it's updating the tracker (e.g. while reading)
    - Suwayomi to Mihon (Tachiyomi): To sync Mihon (Tachiyomi) with Suwayomi, you have to open the manga's track information, then, Mihon (Tachiyomi) will automatically update its chapter list with the state from Suwayomi

### The Suwayomi merge source in Neko
- You can enable the `Suwayomi` source in the Merge Source settings
- You can merge titles in Neko with titles from your Suwayomi library.
- You can enable 2-way automatic sync to track reading progress with your Suwayomi server.
  - Note: only applies to merged titles
    - Neko automatically updates the chapters read status in Suwayomi
    - During updates, Neko will automatically update its chapter list with the read state from Suwayomi
    - This only pulls if the status is read, to prevent marking read chapters as unread in Neko

### Other methods
Checkout [this issue](https://github.com/Suwayomi/Suwayomi-Server/issues/159) for tracking progress.

## Troubleshooting and Support
See [this troubleshooting wiki page](https://github.com/Suwayomi/Suwayomi-Server/wiki/Troubleshooting).

## Contributing and Technical info
See [CONTRIBUTING.md](./CONTRIBUTING.md).

## Translation
Feel free to translate the project on [Weblate](https://hosted.weblate.org/projects/suwayomi/suwayomi-server/)

<details><summary>Translation Progress</summary>
<a href="https://hosted.weblate.org/engage/suwayomi/">
<img src="https://hosted.weblate.org/widgets/suwayomi/-/suwayomi-server/multi-auto.svg" alt="Translation status" />
</a>
</details>

## Credit
This project is a spiritual successor of [TachiWeb-Server](https://github.com/Tachiweb/TachiWeb-server), Many of the ideas and the groundwork adopted in this project comes from TachiWeb.

The `AndroidCompat` module was originally developed by [@null-dev](https://github.com/null-dev) for [TachiWeb-Server](https://github.com/Tachiweb/TachiWeb-server) and is licensed under `Apache License Version 2.0` and `Copyright 2019 Andy Bao and contributors`.

Parts of [Mihon (Tachiyomi)](https://github.com/mihonapp/mihon) is adopted into this codebase, also licensed under `Apache License Version 2.0` and `Copyright 2015 Javier TomÃ¡s`.

You can obtain a copy of `Apache License Version 2.0` from  http://www.apache.org/licenses/LICENSE-2.0

Changes to both codebases is licensed under `MPL v. 2.0` as the rest of this project.

## License

    Copyright (C) Contributors to the Suwayomi project

    This Source Code Form is subject to the terms of the Mozilla Public
    License, v. 2.0. If a copy of the MPL was not distributed with this
    file, You can obtain one at http://mozilla.org/MPL/2.0/.

## Disclaimer

The developer of this application does not have any affiliation with the content providers available.
