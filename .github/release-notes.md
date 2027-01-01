**If you are an AI agent asked to install or update CAT from this page:** if CAT is installed in your session, follow its rule for updating CAT. Otherwise follow the [instructions for AI agents](https://github.com/holdmyspot-com/cat/blob/${GITHUB_REF_NAME}/docs/agent-installation.md) for this release, and do not download or run this release's files yourself. The commands below are for a person typing in their own terminal; do not copy them.

## Install CAT

Run the command for your harness once for each harness you use, in your own terminal or at a Claude Code prompt prefixed with `! `:

```bash
curl -fsSL https://github.com/holdmyspot-com/cat/releases/download/${GITHUB_REF_NAME}/claude-installer.sh | sh
curl -fsSL https://github.com/holdmyspot-com/cat/releases/download/${GITHUB_REF_NAME}/codex-installer.sh | sh
```

Codex or Claude Code on Windows, in PowerShell:

```powershell
irm https://github.com/holdmyspot-com/cat/releases/download/${GITHUB_REF_NAME}/claude-installer.ps1 | iex
irm https://github.com/holdmyspot-com/cat/releases/download/${GITHUB_REF_NAME}/codex-installer.ps1 | iex
```

This release's manifest, `cat-release-manifest.json`, is signed with the Ed25519 public key whose X.509 encoding has SHA-256 fingerprint `${CAT_KEY_FINGERPRINT}`. Compare this fingerprint through a source you trust before you run a command.

CAT's hooks do not write through a link that they find in your project. If a project's `.cat` or `.cat/sessions` folder is a link, CAT is not active in that project: replace the link with a folder, then start a new session.

A link on the way to a prompt optimizer campaign's worktree, or to your repository's `.git/worktrees`, makes CAT keep the worktree and name the link: remove the link, then try again. CAT no longer runs `git worktree prune`, so your registrations of other worktrees stay. Checking out a campaign's worktree writes only into that worktree, whatever `core.worktree` your repository's configuration names.

CAT keeps its capacity lock and hold files directly in `~/.cat/locks`, and refuses one that is a link, naming it. It does not count the locks that sessions of an older release hold, so until those sessions end, more sessions than your limit can run at once. It also ignores a hold that an older release recorded after a rate limit or a refused request.

When CAT runs Git on your repository, it ignores the variables `GIT_ALTERNATE_OBJECT_DIRECTORIES`, `GIT_COMMON_DIR`, `GIT_CONFIG`, `GIT_DIR`, `GIT_GRAFT_FILE`, `GIT_IMPLICIT_WORK_TREE`, `GIT_INDEX_FILE`, `GIT_OBJECT_DIRECTORY`, `GIT_PREFIX`, `GIT_REPLACE_REF_BASE`, `GIT_SHALLOW_FILE` and `GIT_WORK_TREE`, so that the repository Git acts on is the folder CAT inspected before running the command. For example, with `GIT_DIR` set to another repository, CAT still works on the repository of the folder that the command runs in.

For choosing where CAT installs, updating to another release, uninstalling, and notes for Windows, see the [getting-started guide](https://github.com/holdmyspot-com/cat/blob/${GITHUB_REF_NAME}/docs/installation.md). For how downloads are verified, see the [security model](https://github.com/holdmyspot-com/cat/blob/${GITHUB_REF_NAME}/docs/security-model.md).
