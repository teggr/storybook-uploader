---
name: release
description: Cut a versioned storybook-uploader release locally - drop -SNAPSHOT, test, build and push the Docker image, optionally deploy to xps-homelab with deploy4j, tag v<version>, and advance to the next snapshot. Use when asked to "release", "cut a release", or publish a non-snapshot image.
---

# Release storybook-uploader

Releases follow the teggr/articulate convention, but run **locally** (no GitHub
Actions). Run from the repository root in PowerShell; run each step only after
the previous one succeeds.

## 0. Confirm scope with the user first

Use `ask_user` to confirm, before changing anything:

- **Version**: default is the current POM version minus `-SNAPSHOT`.
- **Also tag `latest`** on Docker Hub (default yes).
- **Deploy to xps-homelab** (default no). Deployment requires downtime (see step 6).
- **Push commits and tag to origin** (default no).

Never deploy or `git push` without explicit confirmation in this request.

## 1. Preflight

```powershell
git status --porcelain                # must be empty
git tag -l "v*"                       # the new v<version> must not exist yet
.\mvnw.cmd -q '-Dexpression=project.version' -DforceStdout help:evaluate   # must end in -SNAPSHOT
docker info --format '{{.OSType}}'    # must be "linux"
```

Stop and report if any check fails.

## 2. Set the release version and test

`-DprocessAllModules=true` is required: the `backend` and `javascript` modules
are profile-gated and would otherwise keep the snapshot version.

```powershell
.\mvnw.cmd -q versions:set -DremoveSnapshot -DprocessAllModules=true -DgenerateBackupPoms=false
$version = .\mvnw.cmd -q '-Dexpression=project.version' -DforceStdout help:evaluate
git --no-pager diff --stat            # expect every pom.xml changed
.\mvnw.cmd '-Dcodename1.platform=backend' test
```

If tests fail, restore only the POMs changed by the version-set command and stop:

```powershell
git restore --worktree -- pom.xml shared/pom.xml common/pom.xml backend/pom.xml javascript/pom.xml
```

Otherwise commit
(include the repository's Copilot co-author trailer):

```powershell
git commit -am "Set release version $version" -m "Co-authored-by: Copilot App <223556219+Copilot@users.noreply.github.com>"
```

## 3. Build the image

The `docker` profile builds `teggr/storybook-uploader:${project.version}` from
the multi-stage `Dockerfile`, which compiles the browser and backend itself.

```powershell
.\mvnw.cmd -Pdocker clean package
```

## 4. Smoke-test the image

```powershell
docker run -d --name storybook-release-check -p 18080:8080 -e STORYBOOK_ALLOWED_HOSTS=xps-homelab "teggr/storybook-uploader:$version"
Start-Sleep 15
curl.exe -fsS -H "Host: xps-homelab" http://localhost:18080/actuator/health                 # {"status":"UP"}
curl.exe -s -o NUL -w "%{http_code}`n" -H "Host: xps-homelab" http://localhost:18080/     # 200
curl.exe -s -o NUL -w "%{http_code}`n" -H "Host: evil.example" http://localhost:18080/    # 4xx
docker run --rm --entrypoint unzip "teggr/storybook-uploader:$version" -p /app/app.jar META-INF/maven/dev.teggr.storybook/storybook-backend/pom.properties
docker rm -f storybook-release-check
```

The `pom.properties` output must show `version=$version` (adjust the group path
if the Maven groupId changes).

## 5. Push to Docker Hub

```powershell
docker login --username teggr          # skip if already logged in
.\mvnw.cmd -Pdocker docker:push
# if tagging latest:
docker tag "teggr/storybook-uploader:$version" teggr/storybook-uploader:latest
docker push teggr/storybook-uploader:latest
docker buildx imagetools inspect "teggr/storybook-uploader:$version"
docker buildx imagetools inspect teggr/storybook-uploader:latest
```

`latest` and `$version` must report the same digest. If `docker:push` fails on
`storybook-shared` with "All pipe instances are busy", the root module has
usually already pushed; confirm with `imagetools inspect` rather than rebuilding.

## 6. Deploy (only if confirmed)

deploy4j pulls images; it does not build them. Config is `config\deploy.yml`;
secrets come from the gitignored `.deploy4j\secrets`; see the README for the
required entries. Load the `deploy4j` skill for CLI details.

The app holds a single-writer data lock, so **never** do a rolling deploy over
a live library.

For a **first deployment**, run setup to bootstrap prerequisites. On
xps-homelab, setup may stop at the known Docker image-pull error; if it does,
finish deployment with the `ctr` workaround below and do not stop a nonexistent
app:

```powershell
deploy4j setup --version $version
```

Only if setup fails at the image pull, run:

```powershell
deploy4j server exec "sudo -n ctr -n moby image pull --platform linux/amd64 docker.io/teggr/storybook-uploader:$version"
deploy4j deploy -P --version $version
```

For an **update** to an existing app, first verify connectivity and preload the
image, then stop it and back up its data before deploy:

```powershell
deploy4j test
deploy4j registry login
# xps-homelab currently has a Docker 29/containerd pull digest bug; preload the image:
deploy4j server exec "sudo -n ctr -n moby image pull --platform linux/amd64 docker.io/teggr/storybook-uploader:$version"
deploy4j app stop
# back up /storybook-data on xps-homelab now
deploy4j deploy -P --version $version
curl.exe -fsS http://xps-homelab/actuator/health
```

Verify health independently: deploy4j 0.0.6 can report healthy after a failed
poll. For rollback, stop the current app, back up its data, then run
`deploy4j rollback --version <previous>`.

## 7. Tag and advance to the next snapshot

```powershell
git tag -a "v$version" -m "Release $version"
.\mvnw.cmd -q versions:set -DnextSnapshot -DprocessAllModules=true -DgenerateBackupPoms=false
$next = .\mvnw.cmd -q '-Dexpression=project.version' -DforceStdout help:evaluate
git commit -am "Set snapshot version $next" -m "Co-authored-by: Copilot App <223556219+Copilot@users.noreply.github.com>"
```

## 8. Push (only if confirmed)

```powershell
git push --follow-tags
```

## Report

Summarise: release version, release commit SHA, image digest (and whether
`latest` matches), whether it was deployed, the new snapshot version, and
whether commits/tag were pushed.
