# storybook-uploader

Java/Maven [Codename One](https://www.codenameone.com) web app for adding
YouTube audio and saved MP3s to your Creative Tonies. Its Spring Boot 4.2.0
backend runs on the JVM and serves the browser application. Desktop runs bind
to **localhost** by default; the Docker image listens on all container
interfaces and should be published only through a trusted, restricted route.

## Prerequisites

* JDK 17 or newer. The included Maven wrapper downloads Maven.
* [yt-dlp](https://github.com/yt-dlp/yt-dlp) for YouTube preview/download.
* [ffmpeg and ffprobe](https://ffmpeg.org) for MP3 conversion and validation.
* Your my.tonies.com username/password for managing and uploading to Tonies.

Put the tools on `PATH`, or set `YT_DLP`, `FFMPEG`, and `FFPROBE` to their
executable paths. Library playback/listing does not need yt-dlp or Tonie credentials.

## Build and run

From the repository root in PowerShell:

```powershell
.\mvnw.cmd package '-Dcodename1.platform=javascript' '-Dcodename1.buildTarget=local-javascript'
.\mvnw.cmd -pl backend -am '-Dcodename1.platform=backend' -Pdistribution package
$version = .\mvnw.cmd -q '-Dexpression=project.version' -DforceStdout help:evaluate
java -jar ".\backend\target\storybook-backend-$version.jar"
```

Open **http://localhost:8080/** and enter your Tonie credentials when prompted.
Stop the backend with Ctrl+C. Use **Change Tonie account** on the Tonies page to
replace them. A failed connection retains the saved credentials so you can retry
or edit them.

On Linux/macOS, use `sh ./mvnw` instead of `.\mvnw.cmd`.

Imports are limited to **250 MiB** and stream through temporary disk storage
rather than loading the entire MP3 into memory. Spring's multipart file threshold
is zero; the default file limit is 250 MiB and total request allowance is 251 MiB.
JSON requests are limited to 16 KiB, including chunked requests. `PORT` overrides 8080.

The frontend is real Codename One Java/CSS, compiled locally to JavaScript. No
Codename One cloud-build account is required. Its small browser-native bridge
handles only the browser file chooser/import transport and audio playback.
The backend uses Spring MVC, constructor injection, Jakarta request validation,
Spring Security, and Spring JDBC with one SQLite connection. Shared JSON contracts
remain framework-neutral. The library opens its connection only after acquiring
its data-directory lock and retains the existing recovery behaviour.

The backend intentionally requires a JVM and SQLite JDBC; native binaries are not
supported. Its single job worker and JDK process-tree cleanup are retained for
safe interruption and descendant termination during shutdown.

To build just the browser artifact:

```powershell
.\mvnw.cmd package '-Dcodename1.platform=javascript' '-Dcodename1.buildTarget=local-javascript'
```

After changing the frontend, rebuild it and package with `-Pdistribution` again, then close all app
tabs and reopen it so Codename One's cached browser bundle can update. Restart the backend
after a backend change. Maven resolves Codename One releases from its official
repository, alongside Spring Boot and ordinary dependencies from Maven Central.

For an API-only backend, omit `-Pdistribution` (use `clean package` after a
distribution build to remove staged assets). The API still runs, but browser
requests return 503 when no bundle is installed. For development, set
`STORYBOOK_WEB_ROOT` to an absolute directory containing the extracted browser ZIP.
The distribution profile stages the complete JavaScript ZIP into the executable jar;
it fails explicitly if the frontend has not been built.

### Configuration compatibility

Standard Spring command-line/system properties and environment variables work,
including `server.port` / `SERVER_PORT`, `server.address` / `SERVER_ADDRESS`,
`storybook.data` / `STORYBOOK_DATA`, and `storybook.web-root` / `STORYBOOK_WEB_ROOT`.
External settings can be loaded with `--spring.config.additional-location=...`.
Explicit Spring settings take precedence over legacy aliases, then defaults apply.
`PORT`, `STORYBOOK_CONTAINER`, `YT_DLP`, `FFMPEG`, and `FFPROBE` remain supported.
Legacy `CN1_SERVER_PORT`, `CN1_SERVER_ADDRESS`, and `CN1_WEBAPP_ROOT` (and their
dotted property equivalents) are supported too.

`spring.servlet.multipart.max-file-size` must allow at least 250 MiB and
`spring.servlet.multipart.max-request-size` at least 251 MiB; application imports
remain capped at 250 MiB even if these allowances are higher.
`CN1_HTTP_MAX_UPLOAD_MB` supplies the legacy default total allowance.
Both it and `CN1_HTTP_MAX_SPOOLED_BODY_MB`, when supplied, must be integers of at
least 251. Spring always spools multipart files to disk; no launcher subprocess
or Codename One backend configuration is required.

## Docker image

With Docker running in Linux-container mode, build the installed application:

```powershell
.\mvnw.cmd -Pdocker package
$version = .\mvnw.cmd -q '-Dexpression=project.version' -DforceStdout help:evaluate
```

This opt-in Maven profile builds a versioned
`teggr/storybook-uploader:<project-version>` image through the Fabric8 Docker
Maven plugin. The multi-stage build compiles the backend and browser bundle;
the runtime contains Java 17, ffmpeg/ffprobe, yt-dlp, and Deno
for YouTube's JavaScript challenges. It does not start containers or push images.
Override the image name with `'-Ddocker.image=your-registry/storybook:your-tag'`.
Normal Maven builds do not require Docker.

Mount a host directory at **`/data`** to keep all MP3s, SQLite metadata (including
WAL files), jobs, credentials, staging, and recovery files outside the container:

```powershell
$data = New-Item -ItemType Directory -Force .\data
docker run -d --name storybook --stop-timeout 30 `
  -p 127.0.0.1:8080:8080 `
  --mount "type=bind,source=$($data.FullName),target=/data" `
  "teggr/storybook-uploader:$version"
```

Open http://localhost:8080/. To reuse a desktop library, mount its `backend\data`
directory instead. The image runs as root inside the container, matching the
Articulate and Yorkshire Golf services; a Docker-created bind-mount directory
is therefore writable without a separate UID/GID ownership setup. A Docker
named volume mounted at `/data` is also supported. Mount the whole directory,
not just `library.db`, and use only one container per data directory.
Stop the container before backing up or modifying its files. Credentials remain
plaintext, so protect the host directory and its backups.

The container listens on `0.0.0.0` internally with explicit
`STORYBOOK_CONTAINER=true`; desktop runs still require loopback. Host, Origin,
and mutation-token checks remain enabled. Publish on host **127.0.0.1** as shown,
not on all interfaces. If choosing another port, set `PORT` and use that same
port on both sides of the mapping. This image does not add remote login or
reverse-proxy access; those require a separate access configuration.

Application data and local settings are excluded from both Docker CLI and Maven
build contexts. The image does not contain your existing library or credentials.
The Maven tests in Verification below remain separate from the image build.

### xps-homelab with deploy4j

The repository includes the [ai-toolkit deploy4j skill](https://teggr.github.io/ai-toolkit/)
and `config/deploy.yml` for **ubuntu@xps-homelab**, reached at its Tailscale
address `100.81.113.45`. Clients must be on the tailnet to reach the service.
It pulls `teggr/storybook-uploader` from Docker Hub, stores data in
`/storybook-data` on the host, mounted at `/data` in the container, and is
served at `https://storybook.rebelcraft.dev` by deploy4j's Traefik, with port 80
redirecting to HTTPS on port 443. The app accepts that Host via
`STORYBOOK_ALLOWED_HOSTS=storybook.rebelcraft.dev` (comma-separated exact Host header values,
added to the localhost defaults) and still enforces same-origin and mutation
token checks. **The app has no login**: anyone who can reach the service can
use it and its stored Tonie credentials, so keep the host on a
trusted private network.

Traefik obtains and renews Let's Encrypt certificates using Porkbun DNS-01.
Enable API access for `rebelcraft.dev` in Porkbun; no public inbound access is
needed. Credentials belong in `traefik.env.secret`, not the app's environment
or Docker labels. The host network intercepts direct authoritative DNS queries,
so propagation checks use recursive resolvers instead (`disableANSChecks: true`
and `requireAllRNS: true`). Recursive TXT checks and Let's Encrypt validation
remain enabled. Traefik is pinned to the existing `v3.6.2` image for these options.
It is shared with Articulate: recreating it briefly interrupts both services.

Install deploy4j if needed:

```powershell
jbang app install --name deploy4j dev.deploy4j:deploy4j-cli:0.0.6
New-Item -ItemType Directory -Force .\.deploy4j | Out-Null
if (-not (Test-Path .\.deploy4j\secrets)) {
  New-Item -ItemType File .\.deploy4j\secrets | Out-Null
}
```

Fill in the gitignored secrets file locally with these entries:

```text
DOCKER_USERNAME=teggr
DOCKER_PASSWORD=<Docker Hub token>
PRIVATE_KEY=<absolute path to SSH private key>
PRIVATE_KEY_PASSPHRASE=<passphrase, if applicable>
PORKBUN_API_KEY=<Porkbun API key>
PORKBUN_SECRET_API_KEY=<Porkbun secret API key>
```

The current config sets
`strict_host_key_checking: false`, so SSH host identity is not verified and
`KNOWN_HOSTS` is not used. For safer verification, set strict checking to true
and configure the known-hosts path after verifying the host fingerprint through
a trusted channel. Secret names match teggr/articulate. Do not share or commit
the tokens, API keys, private key, or Tonie credentials.

`deploy4j setup` bootstraps missing host prerequisites and performs the first
deployment. Run it with the published image version. On xps-homelab it may fail
at the known Docker image-pull error; if so, finish by importing the image with
`ctr` and running `deploy` with its pull skipped:

```powershell
$version = Read-Host "Published image version"
deploy4j setup --version $version
```

Only if setup fails at the image pull, run:

```powershell
deploy4j server exec "sudo -n ctr -n moby image pull --platform linux/amd64 docker.io/teggr/storybook-uploader:$version"
deploy4j deploy -P --version $version
```

The SSH user `ubuntu` needs Docker access (which is effectively root access).
The container runs as root, matching the Articulate and Yorkshire Golf
services, so a newly created bind-mount directory is writable without separate
ownership setup.
Ports 80 and 443 on xps-homelab must be free for deploy4j's Traefik container. Do not
change ownership of an existing library without stopping its application and
backing up the entire directory first.

Releases follow the teggr/articulate flow, run locally rather than from GitHub
Actions: drop `-SNAPSHOT`, build and push the Maven-versioned image, deploy that
version, tag `v<version>`, then move to the next snapshot. Start from a clean,
committed working tree and run each command only after the preceding one
succeeds. The Copilot `release` skill (`.github/skills/release/SKILL.md`)
walks through the same steps with preflight checks and an image smoke test:
after pushing the image, deploy using the first-time setup instructions above
or the existing-app downtime procedure below, as appropriate. Do that before
creating the release tag and advancing the snapshot version.

```powershell
.\mvnw.cmd -q versions:set -DremoveSnapshot -DprocessAllModules=true -DgenerateBackupPoms=false
$version = .\mvnw.cmd -q '-Dexpression=project.version' -DforceStdout help:evaluate
.\mvnw.cmd '-Dcodename1.platform=backend' test
git commit -am "Set release version $version"
.\mvnw.cmd -Pdocker clean package
docker login --username teggr
.\mvnw.cmd -Pdocker docker:push
# Publish latest from the same release image when desired:
docker tag "teggr/storybook-uploader:$version" teggr/storybook-uploader:latest
docker push teggr/storybook-uploader:latest
```

`-DprocessAllModules=true` also updates the profile-gated `backend` and
`javascript` modules. deploy4j 0.0.6 pulls images; it does not build or push
this Maven image for you. After publishing, deploy using the first-time setup
instructions above or the existing-app downtime procedure below. Complete the
deployment successfully before creating the release tag or advancing the
snapshot version. The app exposes Spring Boot Actuator's
`/actuator/health` endpoint. The `healthcheck` stanza in `config/deploy.yml` is
currently commented out, so the container has no Docker `HEALTHCHECK`; check
the endpoint directly after deploy.
Only the `health` endpoint is exposed over HTTP.

**Updates require downtime.** Build and push the new image while the old app is
still running. On xps-homelab, Docker 29.10.1 with the containerd image store
repeatedly fails to pull a large layer with an incorrect digest, although the
registry blob verifies correctly. Pull it with `ctr`, then deploy with `-P` to
skip Docker's failing pull:

```powershell
deploy4j server exec "sudo -n ctr -n moby image pull --platform linux/amd64 docker.io/teggr/storybook-uploader:$version"
```

Then run `deploy4j app stop`, back up `/storybook-data` on xps-homelab, and finally
`deploy4j deploy -P --version $version`. If the Docker/containerd issue is
fixed, replace the `ctr` pull with `deploy4j build pull --version $version` and
omit `-P` from the final deploy. Never run a rolling deploy against a live
library: the single-writer data lock prohibits overlapping containers. For
rollback, stop the current app before
`deploy4j rollback --version <previous-tag>`; preserve the stopped-directory
backup and check Tonie chapters before retrying interrupted work.

After successful deployment, tag the release and advance to the next snapshot:

```powershell
git tag -a "v$version" -m "Release $version"
.\mvnw.cmd -q versions:set -DnextSnapshot -DprocessAllModules=true -DgenerateBackupPoms=false
$next = .\mvnw.cmd -q '-Dexpression=project.version' -DforceStdout help:evaluate
git commit -am "Set snapshot version $next"
# Only push Git commits and the tag if explicitly requested:
# git push --follow-tags
```

Open **http://xps-homelab/** after the host has been provisioned and the app
deployed.

## Add a story

1. Select a Creative Tonie on **Tonies**, then choose **Add from library** or
   **Add from YouTube**. You can also choose audio first using the top-level pages.
2. For YouTube, paste one video link and select **Preview video**. Check its title,
   channel, thumbnail, and duration. Playlists/live streams are not supported.
   Choose **Download to library** to save without uploading, or **Choose a Tonie**
   to upload; YouTube downloads are always retained in the library.
3. Review the Tonie's chapters and capacity, choose an insertion position (append
   is the default), optionally edit the title, and confirm the upload.

The Tonies page also lets you delete a selected chapter after confirmation. Other
chapters remain in order. Progress shows download, conversion, saving, uploading,
committing, and verification as applicable; percentages appear only where measured.

Existing chapters are preserved. If their order changes before your upload,
refresh the Tonies and review the position again. Completion means the upload and
chapter order were verified, **not** that the physical Toniebox has already synced.
Tonie may still need time to transcode the audio.
If a chapter deletion has an uncertain outcome, refresh and check the Tonie before
retrying. Simultaneous edits from outside this app cannot be prevented atomically.

Use **Library** to search, listen to, upload, or delete saved MP3s. **Import an MP3**
copies an existing file from your browser into the backend's library. The server
verifies its MP3 container, audio codec, and duration rather than trusting its extension. Deleting
a library file never deletes chapters already uploaded to a Tonie. Sort the library
by recently added or title. New YouTube downloads save the creator and thumbnail
locally when available; older entries and imported MP3s use fallback artwork.
If artwork cannot be saved, the audio is retained and the job displays a warning.
Finished activity can be dismissed from the page.

## Storage and recovery

MP3s, library metadata, recent job state, and `tonie-credentials.json` live in `backend\data` by default,
outside Maven's build directories. Set `STORYBOOK_DATA` to an absolute directory
to choose another location. Launching from either the repository root or backend
module uses the same backend data directory. When running a copied jar elsewhere,
set `STORYBOOK_DATA` explicitly; otherwise data is relative to that working directory.
Back up the entire directory while the backend is
stopped. Files are retained until explicitly deleted; `mvn clean` does not remove them.
The credential file contains the username and password in **plaintext**. It is
created owner-only on POSIX filesystems; on Windows it inherits the data directory's
permissions, so restrict that directory to your account. Backups contain the
credentials too. Environment variables `TONIE_USERNAME` and `TONIE_PASSWORD` are
not used or imported.

One backend can open a given library at a time; a second instance refuses to start
rather than interrupting the first instance's work. One audio job runs at a time.
Completed downloads remain in the library even if
uploading fails, so a later retry can use the saved MP3 without downloading again.
A browser refresh reconnects to job status. A backend restart interrupts an
unfinished job; it does not automatically retry potentially completed remote
uploads. **Check the Tonie's chapters before retrying an upload/commit error.**

Partial working files are cleaned at startup. An MP3 left without a metadata row
after a crash is preserved in the data directory's `recovery` folder and can be
imported again. Startup reports a missing indexed MP3 instead of silently dropping
it from the library.

By default, this is a single-household localhost application. It has Host/Origin
checks and mutation request tokens, but no user login. The xps-homelab proxy
configuration above makes it accessible to anyone who can reach the host, so
use it only on a trusted private network. Never expose it to the public
internet. It does not expose backend development/MCP management endpoints.

Only download or upload material you are authorized to use.

## Moving a library to the hosted service

`scripts\StorybookMigrate.java` copies every story from one running service to another
in two separate phases, using [JBang](https://www.jbang.dev/) and each service's HTTP API.
Neither phase stops either service, and both can be repeated safely.

| Phase | Command | Effect |
| --- | --- | --- |
| 1. Export | `jbang scripts\StorybookMigrate.java export http://localhost:8080 .\storybook-export` | Read-only against the source. Writes `audio\<id>.mp3`, `artwork\<id>.jpg` and `manifest.json` (titles, durations, created time, source URL, creator, SHA-256) to the export directory. Re-running only downloads what is missing. |
| 2. Import | `jbang scripts\StorybookMigrate.java import http://xps-homelab .\storybook-export` | Verifies the export files, then restores each item to the target through `POST /api/library/restore` with its original ID and metadata. IDs the target already has are skipped, nothing is overwritten or deleted, and every item is checked on the target at the end. The exit code is non-zero if anything failed. |

Add `--dry-run` to the import to list what would be imported without changing the target.
`storybook-export\` is git-ignored; delete it once you are happy with the hosted copy.

Suggested order:

1. Release and deploy a version that includes the restore endpoint to xps-homelab
   (see the release steps above), after backing up `/storybook-data` there.
2. Export from the local service, then run the import with `--dry-run`, then the real import.
3. Enter your Tonie username and password in the hosted application. They are **not**
   exported, because the credential file is plaintext and is never exposed by the API.
4. Compare the two libraries, then keep the local data directory as a backup.

The target must not be running an audio job during the import (the script waits and retries).
The import needs the target's `STORYBOOK_ALLOWED_HOSTS` to include the host name you use in the
URL, as for the browser. Very large files go through the Traefik proxy; if it times out on a
large upload, raise its read timeout or copy the data directory instead (stop the service, copy
the MP3s and `library.db` with its `-wal`/`-shm` files, start it again).

## Verification

```powershell
.\mvnw.cmd '-Dcodename1.platform=backend' test
.\mvnw.cmd package '-Dcodename1.platform=javascript' '-Dcodename1.buildTarget=local-javascript'
.\mvnw.cmd -pl backend -am '-Dcodename1.platform=backend' -Pdistribution package
```

Backend tests exercise persistence/recovery, URL and MP3 validation, process
failures, insertion and capacity checks, job concurrency, and localhost request
protections. The real-media validation test requires ffmpeg/ffprobe.

An explicit **test-only** browser fixture can exercise the UI without credentials:

```powershell
.\mvnw.cmd -pl shared -am '-Dcodename1.platform=backend' '-DskipTests=true' install
.\mvnw.cmd -pl backend '-Dcodename1.platform=backend' test-compile `
  org.codehaus.mojo:exec-maven-plugin:3.5.0:java `
  '-Dexec.mainClass=dev.teggr.storybook.server.BrowserFixture' '-Dexec.classpathScope=test'
```

It serves http://localhost:18080/ after building/staging the frontend as above.
All fixture stories/characters are labelled `TEST`; YouTube work and Tonie uploads
are simulated. It uses separate throwaway data under the backend build directory.
The fixture is not included in the production backend artifact. A fixture pass
does not establish that a real Tonie account upload succeeds.

The original JBang CLI has been replaced by this application.

## Migrating an existing installation

Stop the old backend and back up the **entire** data directory, including SQLite
WAL files, MP3s, credentials, staging, and recovery files. Keep the previous
artifact/image. First point the Spring Boot application at a copy using
`STORYBOOK_DATA`, then use the original directory after confirming the library
opens correctly. No database conversion or credential migration is required.
Never run both backends against the same directory.

For rollback, stop Spring Boot before starting the previous artifact/image.
Retain the stopped-directory backup in case restoration is needed. An unfinished
job is marked interrupted on restart; remote uploads are never retried
automatically. Check Tonie chapters before retrying an uncertain upload.

To copy a library to a different running service (for example from a local install to
xps-homelab) use [Moving a library to the hosted service](#moving-a-library-to-the-hosted-service)
instead of sharing a data directory.
