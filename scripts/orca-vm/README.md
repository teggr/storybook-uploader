# Local Docker environment credentials

Rebuild the image with `scripts/orca-vm/docker-base-build.sh` after changing the
Docker scripts. The recipe obtains the GitHub token from `GH_TOKEN`,
`GITHUB_TOKEN`, or `gh auth token`, in that order. Optionally set
`COPILOT_GITHUB_TOKEN` in the Orca server's environment for Copilot.

The create script streams credentials into a broker in the container. The
broker keeps them in memory and exposes them through a Linux abstract Unix
socket to the workspace user. The `gh` and `copilot` launchers retrieve them
when invoked; Git uses `gh` as its GitHub credential helper. Credentials are
not stored in container environment configuration or files. They are available
to processes running as the workspace user and to Docker administrators; this
is not an isolation boundary against those users.

The container must remain running for credentials to remain available. Deleting
it destroys the broker and its in-memory credentials.
