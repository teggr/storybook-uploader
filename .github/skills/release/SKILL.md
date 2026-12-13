---
name: release
description: Cut a versioned storybook-uploader release locally - drop -SNAPSHOT, test, build and push the Docker image, optionally deploy to the VPS with deploy4j, tag v<version>, and advance to the next snapshot. Use when asked to "release", "cut a release", or publish a non-snapshot image.
---

# Release storybook-uploader

This is the manual local release procedure. The manually dispatched GitHub
Actions workflow provides an alternative. Run local commands from the repository
root in PowerShell; run each step only after the previous one succeeds.

## 0. Confirm scope with the user first

Use `ask_user` to confirm, before changing anything:

- **Version**: default is the current POM version minus `-SNAPSHOT`.
- **Also tag `latest`** on Docker Hub (default yes).
- **Deploy to the VPS** (default no). Deployment requires downtime (see step 6).
- **Push commits and tag to origin** (default no).

Never deploy or `git push` without explicit confirmation in this request.

## 1. Preflight

Run Maven with JDK 25 to match the compiler target, release workflow, and
Docker build.

```powershell
git status --porcelain                # must be empty
git tag -l "v*"                       # the new v<version> must not exist yet
.\mvnw.cmd --version                  # Java version must be 25
.\mvnw.cmd -q '-Dexpression=project.version' -DforceStdout help:evaluate   # must end in -SNAPSHOT
docker info --format '{{.OSType}}'    # must be "linux"
```

Stop and report if any check fails.

## 2. Set the release version and test

```powershell
.\mvnw.cmd -q versions:set -DremoveSnapshot -DgenerateBackupPoms=false
$version = .\mvnw.cmd -q '-Dexpression=project.version' -DforceStdout help:evaluate
git --no-pager diff --stat            # expect the root pom.xml changed
.\mvnw.cmd test
```

If tests fail, restore only the POMs changed by the version-set command and stop:

```powershell
git restore --worktree -- pom.xml
```

Otherwise commit
(include the repository's Copilot co-author trailer):

```powershell
git commit -am "Set release version $version" -m "Co-authored-by: Copilot App <223556219+Copilot@users.noreply.github.com>"
```

## 3. Build the image

The `docker` profile builds `teggr/storybook-uploader:${project.version}` from
the multi-stage `Dockerfile`, which packages the application itself.

```powershell
.\mvnw.cmd -Pdocker clean package
```

## 4. Smoke-test the image

```powershell
docker run -d --name storybook-release-check -p 18080:8080 "teggr/storybook-uploader:$version"
Start-Sleep 15
curl.exe -fsS -H "Host: storybook.rebelcraft.dev" http://localhost:18080/actuator/health    # {"status":"UP"}
curl.exe -s -o NUL -w "%{http_code}`n" -H "Host: storybook.rebelcraft.dev" http://localhost:18080/ # 302 to login
docker run --rm --entrypoint unzip "teggr/storybook-uploader:$version" -p /app/app.jar META-INF/maven/dev.teggr.storybook/storybook/pom.properties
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

`latest` and `$version` must report the same digest.

## 6. Deploy (only if confirmed)

deploy4j pulls images; it does not build them. Config is `config\deploy.yml`;
secrets come from the gitignored `.deploy4j\secrets`; see the README for the
required entries. Load the `deploy4j` skill for CLI details.

The app holds a single-writer data lock, so **never** do a rolling deploy over
a live library.

For a **first deployment**, verify that no Storybook instance already uses the
VPS data directory, then run setup to bootstrap prerequisites:

```powershell
deploy4j setup --version $version
```

For an **update** to an existing app, first verify connectivity and preload the
image, then stop it and back up its data before deploy. Verify that no
Storybook container is running before starting the new one:

```powershell
deploy4j test
deploy4j registry login
deploy4j build pull --version $version
deploy4j app stop
# back up /storybook-data on the VPS and verify no Storybook container is running
deploy4j deploy -P --version $version
deploy4j app exec --reuse --version $version "curl -fsS -H Host:localhost:8080 http://localhost:8080/actuator/health"
```

Verify health independently: deploy4j 0.0.6 can report healthy after a failed
poll. For rollback, stop the current app, back up its data, then run
`deploy4j rollback --version <previous>`.

## 7. Tag and advance to the next snapshot

```powershell
git tag -a "v$version" -m "Release $version"
.\mvnw.cmd -q versions:set -DnextSnapshot -DgenerateBackupPoms=false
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
