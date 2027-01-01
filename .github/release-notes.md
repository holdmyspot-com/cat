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

CAT deletes nothing behind a link in your project when it removes old sessions, worktrees, rules files or saved output. A link on the way to a prompt optimizer campaign's worktree, or to your repository's `.git/worktrees`, makes CAT keep the worktree and name the link: remove the link, then try again. CAT no longer runs `git worktree prune`, so your registrations of other worktrees stay. Checking out a campaign's worktree writes only into that worktree, whatever `core.worktree` your repository's configuration names.

For choosing where CAT installs, updating to another release, uninstalling, and notes for Windows, see the [getting-started guide](https://github.com/holdmyspot-com/cat/blob/${GITHUB_REF_NAME}/docs/installation.md). For how downloads are verified, see the [security model](https://github.com/holdmyspot-com/cat/blob/${GITHUB_REF_NAME}/docs/security-model.md).
