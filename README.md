# storybook-uploader

Java/Maven [Codename One](https://www.codenameone.com) web app for adding
YouTube audio and saved MP3s to your Creative Tonies. Its Spring Boot 4.2.0
backend runs on the JVM and serves the browser application. The backend binds
to all interfaces by default; publish it only through a trusted, restricted
route. The browser application requires a username and password.

## Prerequisites

* JDK 25 or newer. The included Maven wrapper downloads Maven.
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

Open **http://localhost:8080/** and sign in with `articulate` / `change-me` by
default, then enter your Tonie credentials when prompted. Set
`SPRING_SECURITY_USER_NAME` and `SPRING_SECURITY_USER_PASSWORD` to change the
application login before exposing the service to an untrusted network.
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
and Spring Security. It stores library metadata and jobs in JSON files and MP3s
on disk. Shared JSON contracts remain framework-neutral. The library acquires
its data-directory lock before reading or changing stored records.

The backend intentionally requires a JVM; native binaries are not supported. Its
single job worker and JDK process-tree cleanup are retained for safe interruption
and descendant termination during shutdown.

To build just the browser artifact:

```powershell
.\mvnw.cmd package '-Dcodename1.platform=javascript' '-Dcodename1.buildTarget=local-javascript'
```

After changing the frontend, rebuild it and package with `-Pdistribution` again, then close all app
tabs and reopen it so Codename One's cached browser bundle can update. Restart the backend
after a backend change. Maven resolves Codename One releases from its official
repository, alongside Spring Boot and ordinary dependencies from Maven Central.
For compatibility with older cached browser bundles, API requests can send the same
session-bound CSRF token in either `X-CSRF-TOKEN` or the legacy `X-Storybook-Token` header.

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
`PORT`, `YT_DLP`, `FFMPEG`, and `FFPROBE` remain supported. Legacy
`CN1_SERVER_PORT` and `CN1_WEBAPP_ROOT` (and their dotted property equivalents)
are supported too. Spring Boot's `server.address` setting can still override its
normal all-interface bind address.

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
the runtime contains Java 25, ffmpeg/ffprobe, yt-dlp, and Deno
for YouTube's JavaScript challenges. It does not start containers or push images.
Override the image name with `'-Ddocker.image=your-registry/storybook:your-tag'`.
Normal Maven builds do not require Docker.

Mount a host directory at **`/data`** to keep all MP3s, JSON metadata, jobs,
credentials, staging, and recovery files outside the container:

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
named volume mounted at `/data` is also supported. Mount the whole directory
and use only one container per data directory.
Stop the container before backing up or modifying its files. Credentials remain
plaintext, so protect the host directory and its backups.

The backend uses Spring Boot's normal all-interface bind address. Login and
Spring Security's CSRF protection are enabled. The Docker example
publishes only on host **127.0.0.1**. If choosing another port, set
`PORT` and use that same port on both sides of the mapping.

Application data and local settings are excluded from both Docker CLI and Maven
build contexts. The image does not contain your existing library or credentials.
The Maven tests in Verification below remain separate from the image build.

### VPS releases with deploy4j

`config/deploy.yml` targets the same VPS as Articulate, using `root` over SSH.
It mounts `/storybook-data` at `/data` and routes
`https://storybook.rebelcraft.dev` through the shared Traefik instance.
Let's Encrypt uses HTTP-01: point the hostname's public DNS at the VPS and allow
inbound ports 80 and 443 before requesting a certificate. Do not recreate the
shared Traefik container casually; doing so also interrupts Articulate.

**Security warning:** The application login defaults to `articulate` /
`change-me`; override both `SPRING_SECURITY_USER_NAME` and
`SPRING_SECURITY_USER_PASSWORD` before exposing the service.
Spring Boot uses Tomcat's native forwarded-header handling, so the HTTPS
endpoint receives secure session and remember-me cookies. Tomcat trusts
forwarded headers from its default internal-proxy addresses; restrict backend
access to trusted proxies and configure `server.tomcat.remoteip.internal-proxies`
if the default trusted ranges are inappropriate. Set
`STORYBOOK_SECURITY_REMEMBER_ME_KEY` to a stable secret if remember-me cookies
should survive application restarts; otherwise they expire when the app restarts.
The deployment configuration passes this key to the container.

The manually triggered **Release and deploy** GitHub Actions workflow follows
Articulate's release flow: it removes `-SNAPSHOT` from all modules, tests the
backend, builds and pushes the versioned Docker image, deploys it, creates the
`v<version>` tag, and advances `main` to the next snapshot. It requires Actions
to have permission to write repository contents. Configure these repository
secrets in GitHub before running it:

- `DOCKER_USERNAME` and `DOCKER_PASSWORD`: Docker Hub username and token.
- `PRIVATE_KEY`: VPS SSH private key contents.
- `PRIVATE_KEY_PASSPHRASE`: private-key passphrase, if applicable.
- `SPRING_SECURITY_USER_NAME` and `SPRING_SECURITY_USER_PASSWORD`: application login.
- `STORYBOOK_SECURITY_REMEMBER_ME_KEY`: stable secret for remember-me cookies.

The configuration matches Articulate's `strict_host_key_checking: false` and
therefore does not verify SSH host identity. Use verified host keys and strict
checking when available. Never commit secrets.

For a manual local deployment, install deploy4j 0.0.6 with JBang and provide the
same names in the ignored `.deploy4j/secrets` file. Locally, `PRIVATE_KEY`
is the **path** to the VPS SSH key, not its contents. A secrets file from the
former homelab deployment may need a different key or passphrase for the VPS.

Run the workflow from `main`. Before an update, stop the Storybook service and
back up the entire VPS `/storybook-data` directory. **Updates require downtime:**
the workflow does not stop the
existing service for you; never overlap containers using the same library. For
a first deployment, ensure that the VPS data directory is ready and no
Storybook service is running. The workflow deploys with deploy4j, then pushes
the release tag and next-snapshot commit.

The VPS must already have Docker, deploy4j's shared Traefik, and the required
network access. If an existing VPS directory contains `library.db`, run the
SQLite conversion described below before deploying this version. Restore the
portable backup separately using the library import procedure; the workflow
does not transfer library data or Tonie credentials. If deployment or the final
Git push fails, inspect the VPS, image and remote tags before retrying: an image
or deployment may already exist even when the workflow failed. For rollback,
stop the current service and restore the appropriate stopped-directory backup
before starting the previous version.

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

Metadata lives in `records/audio` and jobs in `records/jobs`, with one JSON file
per item. Artwork is encoded in the corresponding audio record. Updates replace
individual records atomically. Partial working files are cleaned at startup. An MP3 left without a metadata record
after a crash is preserved in the data directory's `recovery` folder and can be
imported again. Startup reports a missing indexed MP3 instead of silently dropping
it from the library.

### Upgrading an existing SQLite library

The backend no longer reads `library.db` directly. Before starting the new
version, stop the old backend or container and back up the **entire** data
directory, including SQLite's `-wal` and `-shm` files if present. Install
[JBang](https://www.jbang.dev/) on the machine with the data directory, then run
from the repository root, replacing the path with your actual data directory:

```powershell
jbang .\scripts\SqliteToFiles.java .\backend\data
```

For Docker, run the command on the host against the directory mounted at
`/data`, or copy the stopped volume to a host directory and migrate that copy.
The converter takes the same exclusive library lock as the backend, migrates
audio metadata, artwork, and all stored jobs, and leaves MP3s, credentials,
and the original database untouched. It refuses to overwrite an existing
`records` directory. Start the new backend only after conversion succeeds.
Keep the backup: do not run the old backend against the migrated directory,
because subsequent changes to the SQLite database would not be reflected in
the new file records.

The service uses Spring Security CSRF protection in addition to form login.
Its VPS endpoint is reachable through HTTPS and requires the
application login. It does not expose backend development/MCP management
endpoints.

Only download or upload material you are authorized to use.

## Moving a library to the hosted service

`scripts\StorybookMigrate.java` copies every story from one running service to another
in two separate phases, using [JBang](https://www.jbang.dev/) and each service's HTTP API.
Neither phase stops either service, and both can be repeated safely.

| Phase | Command | Effect |
| --- | --- | --- |
| 1. Export | `jbang scripts\StorybookMigrate.java export http://localhost:8080 .\storybook-export` | Read-only against the source. Writes `audio\<id>.mp3`, `artwork\<id>.jpg` and `manifest.json` (titles, durations, created time, source URL, creator, SHA-256) to the export directory. Re-running only downloads what is missing. |
| 2. Import | `jbang scripts\StorybookMigrate.java import https://storybook.rebelcraft.dev .\storybook-export` | Verifies the export files, then restores each item to the target through `POST /api/library/restore` with its original ID and metadata. IDs the target already has are skipped, nothing is overwritten or deleted, and every item is checked on the target at the end. The exit code is non-zero if anything failed. |

Add `--dry-run` to the import to list what would be imported without changing the target.
`storybook-export\` is git-ignored; delete it once you are happy with the hosted copy.
The script signs in automatically using `SPRING_SECURITY_USER_NAME` and
`SPRING_SECURITY_USER_PASSWORD`; if unset, it uses the same `articulate` /
`change-me` defaults as the application.

Suggested order:

1. Release and deploy a version that includes the restore endpoint to the VPS
   (see the release steps above), after backing up `/storybook-data` there.
2. Export from the local service, then run the import with `--dry-run`, then the real import.
3. Enter your Tonie username and password in the hosted application. They are **not**
   exported, because the credential file is plaintext and is never exposed by the API.
4. Compare the two libraries, then keep the local data directory as a backup.

The target must not be running an audio job during the import (the script waits and retries).
Very large files go through the Traefik proxy; if it times out on a
large upload, raise its read timeout or copy the entire data directory instead
(stop the service before copying, then start it again).

## Verification

```powershell
.\mvnw.cmd '-Dcodename1.platform=backend' test
.\mvnw.cmd package '-Dcodename1.platform=javascript' '-Dcodename1.buildTarget=local-javascript'
.\mvnw.cmd -pl backend -am '-Dcodename1.platform=backend' -Pdistribution package
```

Backend tests exercise persistence/recovery, URL and MP3 validation, process
failures, insertion and capacity checks, job concurrency, login, and CSRF
protection. The real-media validation test requires ffmpeg/ffprobe.

The backend uses Jackson 3 for application JSON. `toniebox-api:3.7` still
requires Jackson 2 through `jsonhelper:1.4`; it cannot be replaced by Jackson 3
without an upstream migration. The Jackson 2 BOM is imported before Spring
Boot's BOM to retain the patched 2.21 LTS override. The effective backend
dependency tree can be checked with `bash mvnw -Pbackend -pl backend -am
dependency:tree`. The standalone JBang scripts declare their own Jackson 3
version and must be reviewed independently when upgrading.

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

For an installation that still uses SQLite, follow
[Upgrading an existing SQLite library](#upgrading-an-existing-sqlite-library)
before starting this version. Keep the previous artifact/image and a stopped
backup of the entire data directory, including SQLite WAL files and credentials.
First migrate a copy and point the new backend at it using `STORYBOOK_DATA`.
Never run two backends against the same directory.

For rollback, stop the new backend and restore the pre-migration backup before
starting the previous artifact/image. Changes made after migration will not be
present in that backup. An unfinished job is marked interrupted on restart;
remote uploads are never retried automatically. Check Tonie chapters before
retrying an uncertain upload.

To copy a library to a different running service (for example from a local install to
the VPS) use [Moving a library to the hosted service](#moving-a-library-to-the-hosted-service)
instead of sharing a data directory.
