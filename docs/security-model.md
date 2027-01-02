# CAT security model

This document is for security reviewers and administrators who decide whether to allow CAT in their environment. It
states what CAT's installer trusts, what it lets an agent do, what it writes and where, and how CAT's runners isolate
the sessions they start. The [installation guide](installation.md) is for the person installing CAT.

## What the installer trusts

### Approved releases

Each release publishes ten plugin archives, one per harness and platform, named
`cat-<harness>-<platform>-v<version>.tar.gz` (for example `cat-claude-linux-x64-v1.0.tar.gz`), `SHA256SUMS.txt`,
`cat-release-manifest.json` with its Ed25519 signature, and four entry scripts, `claude-installer.sh`,
`codex-installer.sh`, `claude-installer.ps1` and `codex-installer.ps1`, one for each harness and shell. A plugin carries
its own installer, `bin/installer`, and its own Java runtime, `bin/runtime/`, so nothing else is needed to install or
change a release. Claude Code and Codex each have their own installation, which never changes the other's and may run a
different release.

The release workflow publishes the archives that the release commit's own Build run, on a push to a branch of the
repository, built and tested; it never uses a run on a pull request. Before it signs the manifest, it checks that those
archives are the ten expected, that each carries the tag's version, the release commit as its build stamp and the
public half of the signing key as its only default trust anchor, and that each matches its checksum.

The installer verifies the exact manifest bytes against a key in its protected policy, then checks every downloaded
plugin archive against the signed size and SHA-256 digest. A checksum beside an unauthenticated archive is
insufficient. A maintainer signature and the policy's version limits jointly approve a release. The default policy,
from `bin/conf/installer/default-policy.json` in the plugin, permits releases at least the release that the plugin
shipped with and with a major version at most that release's major version. A build without a release key refuses to
install. HTTPS proxies may route downloads, but cannot change which signed bytes are accepted.

An install without a release name, or with `latest`, requests GitHub's latest release, which must satisfy the policy;
the installer refuses an unapproved latest release rather than searching older ones, and refuses a latest release that
is older than the active one. It goes back to an older release only when you name it, and then only when the active
release's signed migration registry registers no data migration after the older release; otherwise it refuses with exit
status `3` and names the migrations in between, because the older release cannot read data that a newer release
migrated.

An install locks the selected harness, then downloads and validates into a staging folder before it installs. Unsafe
archive paths, escaping symlinks, unsupported entries and mismatched contents are refused before anything is
installed. From the archive, the installer runs only the data migration scripts that the release registers, the
plugin's Java runtime when it prepares a start-up cache, and, once an update has made another version active, that
version's installer. That follow-up run asks nothing: a change that you declined during the update stays unmade and is
not offered again. The installer does not restore the previous version when an install fails; the failure names the
command that repeats the steps that did not finish, and every step can be repeated. `status` reads the active version,
whether the installation is consistent and the policy key IDs without creating state or recovering an unfinished
install. Consistency includes agreement between the selected plugin copies and their permission configuration. An
unfinished permission handoff is inconsistent even when those copies agree. Status supplies an update command only
when its installed launchers exist and configuration permits that command. Otherwise, repair through the installation
entry command in your terminal and restart the harness to load the repaired permissions.

### First-download trust

The first entry script download relies on HTTPS to GitHub. The script contains the selected release tag, its harness
and pinned archive digests, including the digest of the plugin archive that supplies the default public key. The release
notes publish the SHA-256 fingerprint of the public key's X.509 encoding; confirm that fingerprint through a source you
trust before you run the command. Entry scripts never fetch bootstrap code from a branch or `HEAD`. The script downloads
only the plugin archive for its harness and the platform, checks it against the embedded digest, and runs the installer
from the extracted archive. It deletes its download folder when it finishes.

### The policy and who can change it

The installation's policy, `policy.json` in its data directory, holds the release's public key, the oldest release it
accepts, the release source, the harness home and the harness program that the installer found. A routine install
never changes the policy's keys, release source or version limits. Only you change them, by running a release's entry
command where the harness has no CAT or where its policy is not usable, for example after an uninstall; the command
then writes the policy from the archive again.

Where the harness already has CAT and a valid policy, the entry command installs the archive's version under that
policy, like an install from a signed release, and keeps the policy's release source, version limits and keys. A policy
that lists no key, such as one that a build without a release key wrote, gets the release's signing key once the
install succeeds, and the command's result says that it added the key.

The first install records the installation's protected data and policy paths, the harness home and the harness program.
Later changes to `HOME`, `CLAUDE_CONFIG_DIR` or `CODEX_HOME` cannot redirect a routine operation, and an
installed installer refuses a `--home` other than the one its policy records. Later changes to `PATH` cannot redirect
it either, while the recorded program exists: install, update and repair keep running the recorded program with its
recorded environment. Once that program no longer exists or is no longer executable, they run the first program of the
harness on the installer's `PATH` instead, confirm it as a first install does, and record its path in the policy; the
result says which program replaced which. A recorded program that exists but cannot start, or no longer identifies
itself as the harness's program, still refuses the install. So a process that can both remove the recorded program and
change the `PATH` of an installer run could choose the program that a later install runs outside the sandbox; CAT warns
you about the folders that could let a sandboxed command do that. When you ask your agent for the sandbox status of
the session, CAT checks whether a folder on `PATH` is writable by
the session's sandbox, meaning that the sandbox lets its commands write the folder or a folder above it. CAT runs no
check of the sandbox when a session starts. CAT's `sandbox-status` command asks the session's request server,
which runs outside the sandbox, to read the session and run the write test below, so neither needs an approval prompt;
when no request server serves the session, the agent starts it in the background, as a launch does, and runs the
command again. The server reads the session that runs it, not one that the command names, and the command refuses in a
nested session, whose sandbox its runner applies. The check reads the sandbox's write grants more widely than the policy that bounds a child session
does: it overestimates. For Claude Code it reads the managed, command-line, local, project and user settings, and for
Codex the machine-wide, managed, user, profile and project configuration, the command line, and the policy that the
session's rollout records. On Linux and macOS Codex's machine-wide folder is `/etc/codex`. On Windows it is `OpenAI\Codex` in the program
data folder. Codex asks Windows for that folder, and CAT reads it from the `ProgramData` environment variable of its own
process. A command can start CAT with another value, and Codex's `shell_environment_policy` can give a session's
commands another value. CAT then reads other files than Codex reads, so its check and the limits that it sets for a
child session can miss what an administrator's files there say; Codex still applies its own files to every session that
it runs. When the variable is unset, blank or not an absolute path, CAT takes `C:\ProgramData` and says that it could not
check, and it starts no child session for a Codex session and no sandboxed Codex child session. Windows has no
machine-wide managed configuration file, so CAT reads none there, and an administrator's registry
value `RequirementsPath` under `HKLM\SOFTWARE\Policies\OpenAI\Codex` moves the requirements file that a child
session's policy reader reads. Codex reads that value as it is stored, without expanding environment variables, so
CAT does too: a value such as `%ProgramData%\OpenAI\Codex\requirements.toml` is not an absolute path, and Codex
refuses to load it and CAT refuses to start a child session. A grant that CAT cannot interpret for certain, such as a setting of a form it does not know,
a pattern it cannot resolve, a project setting that the session may or may not apply, or a recorded policy that could hide
a configured grant, leaves its folder uncertain. The check then tests only those folders: in the harness's own sandbox it
creates a small file named `.cat-write-test-<random>` in the folder and deletes it at once, through `codex sandbox` with
the session's permissions profile for Codex (a session that selects no profile is not tested) and through a short
`claude -p` session, which makes a model call, for Claude Code (on native Windows, where CAT cannot reproduce Claude
Code's sandbox, nothing is tested, and the report says only whether the probe of the `sandbox-status` command, which
[Which sandbox a session gets](#which-sandbox-a-session-gets) describes, found its commands confined). A folder where the file was created is writable, a folder that refused it is not, and a folder that could not be
tested stays one that may be writable, with the setting and the cause named. CAT applies a denial only when it is certain
of it. A session or an install that has no sandbox gets no such notice, because a missing sandbox
already lets commands write anywhere: in either harness, the probe of the `sandbox-status` command shows that no
sandbox confines it, and the report says so and checks no folder, as the session that the same command asked for would
run without one; otherwise, for Claude Code where the probe proves nothing, no settings layer enables the sandbox, and
for Codex, no configuration layer or command-line option names a sandbox mode or a permissions profile and the configuration above the
projects does not trust the working folder, or the mode is `danger-full-access`. That is CAT's reading: when none names
a mode and that configuration trusts the folder, CAT counts Codex's default workspace-write mode, which has a sandbox,
and Codex's page says "The default permissions mode applies sandboxing automatically"
([Codex sandboxing](https://learn.chatgpt.com/docs/sandboxing)). It reports no
folder at all then, including the working folder and the temporary folders that a sandbox would let a command write,
unless the layers disagree on whether a sandbox applies, in which case it still reports what may be writable. The
report names each folder and the setting
that grants the write, and the session continues. When CAT cannot read part of the policy, such as a settings file that is
not valid, a setting of the wrong type, or the command line of the session's process, the report says what it could not
check, and the session continues. The report states that it covers only the commands that run inside the sandbox: a
command that runs with the sandbox disabled or excluded from it, and the harness's own file tools, are not covered. An
install that replaces the recorded program with one from such a folder warns the same way, but runs no write test, so it says
"may be writable" for a grant that it cannot interpret, because an install has no session. It reads the managed settings, the
user-level settings of each harness home that it finds, and the settings of the project that the installer's working
directory is in. A first install refuses, changing
nothing, when `PATH` holds no program of the harness or the program it holds cannot start in the installer's
environment. An installation serves only its own harness: its installer refuses a `--harness` that names the other one.
A first install also refuses a release older than the data version in `migration-version` in the data directory, which
records the newest data migration that has shaped CAT's data, because the older release cannot read that data.

For Codex, when the recorded program still runs, the result of the install or update warns you if CAT does not use your
Codex. In an update that a Codex session runs, that is the Codex of the session; in an install that you run in a
terminal, it is the first `codex` on `PATH`. The warning names both programs and says how to have CAT record another
one. If CAT cannot identify the session's Codex, or cannot compare the two, the warning says so. A link to the recorded
program counts as the same file, and neither program is run.

## Permission boundary

### What an agent can ask the installer to do

A project's agent can request only a release tag through the installer's `install` operation and can run `status`. It
does not run `uninstall`: you run it in a terminal outside the harness after you end every session of that harness,
because a session that is running while its plugin is removed keeps using the removed files and fails on them. The
agent cannot supply a repository, download URL, command,
installation destination, or replacement trust policy. Two options of `install` give your permission or redirect the
installation: `--home <directory>` names a harness home, and `--create-profile` allows the Codex profile change below.
They go before the word `install`, so that no command that the harness lets your agent run without a prompt carries
them; the installer refuses them after it. `--home` applies to a first install only.

An installer can install the other harness's plugin, as `install --harness <other>`. It downloads that plugin of its
own release from the release source of its policy, checks the signed manifest with the policy's keys as for every
release, and installs it as the entry command would, with the same version folder, policy, permission entries and
permission questions. It installs only its own release; a command that names another release is refused. It installs
only into a harness that has no CAT; where the other harness has CAT, the command is refused and names the command of
that installation's own installer that updates it. A development build, whose policy trusts no release key, cannot
verify a download and refuses. A runner of one harness that starts a session of the other runs the other harness's
installed plugin of the same release as its own and downloads nothing; when that plugin is missing, the runner stops
before it starts anything and names a command that installs or updates CAT there, which your harness asks you to
approve.

An install refuses, before changing anything, a harness configuration that it cannot change safely, such as a malformed
`settings.json` or a symbolic link in its place.

An install also refuses, before changing anything, to run from a different environment than the one that the harness
home was installed for. The entries that keep sandboxed commands from writing your shell startup files and
`~/.cat/key_helper_programs.json`, and those that name the other harness's CAT folders, depend on your home folder and
on the other harness's home. Two environments that select the same
harness home, such as a terminal and a session with different `HOME` values, would otherwise replace each other's
entries, and the sessions of the one that did not install last would lose the denial of their own startup files, which
keeps their commands from running code outside the sandbox through the request server's exception. Install, update and
repair therefore record your home folder and the other harness's home in `<data>/state/environments/<h>.json`, beside
the permission record. A later run with other values returns `refused`, names each recorded and current value, and
gives two commands: the same command with the recorded values in front of the launcher, and the same command with
`--switch-environment`, the only way to replace the recorded environment. That option gives your permission, so it
goes before the word `install`, like `--home` and `--create-profile`, and the harness asks you to approve a command that
carries it. The agent runs it only when you ask. The switch adds a warning that sessions started with the earlier values
are no longer protected. `status` reports a differing environment as inconsistent, and uninstall deletes the record.

### Entries each harness gets

Before publishing or activating a version, install prepares permissions for its installer while retaining the selected
version's permissions. Ownership is recorded before each permission configuration replacement. After installing and
checking the final permissions, install retires obsolete recorded entries and prepared rules. A failed attempt retains
prepared permissions for recovery, including permissions for earlier failed targets. Codex uses separate
`cat-installer-pending-<version>.rules` files during this handoff; Claude Code merges incoming entries into settings.
Uninstall removes recorded additions whose contents still match and preserves user changes.

Each harness's entries name that harness's own installer. Earlier versions also added exceptions
for the runner launchers' absolute paths, and entries that let a session run `uninstall` outside the sandbox after you
approved it; an install now removes those entries and leaves an entry that you added yourself. `status --verbose` lists each recorded entry exactly as your harness configuration holds it, under the file
and the setting that hold it; with `--json`, the result's `permissions` field holds the same entries.

**Claude Code.** The entries go into `settings.json` in your Claude home, which keeps every other setting.

- `sandbox.excludedCommands`: each exclusion is one exact command: `install --harness claude`,
	`install --harness claude latest`, `status` and `status --harness claude`, each also with `--json` at the end, which
	asks for the result as one line of JSON, except `install --harness claude` followed by a release tag or `--json`,
	which is a wildcard entry. A command on this list runs outside the sandbox. No entry names `uninstall`.
- `permissions.allow`: install and status commands run without a prompt.
- `sandbox.filesystem.denyWrite`: sandboxed commands may not write the other harness's marketplace folder, version
	folders and data directory. `install` adds these whether or not the other harness has CAT installed yet, and `status`
	reports the installation as inconsistent when `settings.json` lacks any of them.
- `sandbox.filesystem.allowWrite`: sandboxed commands may write `~/.cat/locks`.
- On Linux and macOS, the request server `request-server` beside the installer, as its absolute path with no
	arguments: in `sandbox.excludedCommands`, and as `Bash(<path>)` in `permissions.allow`. Sessions run it outside
	their sandbox and without a prompt. The runners' isolation section below describes the protection around it.

**Codex.** The install writes the CAT-owned file `rules/cat-installer.rules` in your Codex home. It allows the
installer's `status` command, and one exact latest-update command that runs the installer with
`install --harness codex --json` in a named system shell. No rule allows an install of a named release or names
`uninstall`. It also allows the request server beside the installer, and on Linux and macOS the prompt optimizer beside
it, so that Codex runs them outside its sandbox without asking. The install also adds the lock folder as the next
section describes, and carries forward the hook trust below.

**Why Claude Code 2.1.277.** Claude Code 2.1.277 and later run a command line outside the sandbox only when every
command in it matches an entry, and a redirect, a `cd` or a `$(...)` keeps it sandboxed, so a command chained after the
installer stays sandboxed. Earlier versions ran the whole command line outside the sandbox when one command matched a
wildcard entry, so CAT's Claude Code support needs 2.1.277 or later. An install of a release that the agent names, such
as `install --harness claude v1.1`, matches the wildcard entry and the allowed entry, so it runs outside the sandbox
and without a prompt.

### Codex permission profile

Codex's sandbox must let sandboxed commands write `~/.cat/locks`, because each session that CAT's runners start takes a
capacity lock there. The installer changes `config.toml` in the Codex home according to what `default_permissions`
selects:

- A permission profile that your `config.toml` defines: the installer adds `"<home>/.cat/locks" = "write"` to that
	profile's filesystem table. Every other project that uses the profile can then write that folder too, and the
	installer's result says so.
- Codex's built-in `:workspace` or `:read-only` profile: the installer cannot add an entry to a built-in profile, so
	it asks your permission to create the profile `cat-workspace` or `cat-read-only`, which extends the built-in profile
	and adds only write access to the lock folder, and to set `default_permissions` to it.
- No profile: only a selected profile can hold the `read` entries that keep sandboxed commands from writing the shell
	startup files and `~/.cat/key_helper_programs.json`, so the installer follows `sandbox_mode`. For `workspace-write` or
	`read-only` it asks your permission to create the profile `cat-sandbox-workspace-write`, which extends `:workspace`,
	or `cat-sandbox-read-only`, which extends `:read-only`, and to add `default_permissions` to select it. For
	`workspace-write` the profile also gets a copy of your `[sandbox_workspace_write]` settings: a `write` entry for each
	writable folder, `enabled = true` in its network table for `network_access`, and a `read` entry for `:tmpdir` and
	`:slash_tmp` for `exclude_tmpdir_env_var` and `exclude_slash_tmp`. Codex then uses the profile in place of `sandbox_mode` in every project, unless a project's
	configuration or a command-line option selects another. Without your permission, and with `danger-full-access` or
	no `sandbox_mode`, which no single profile matches in every project, the installer adds the lock folder to
	`sandbox_workspace_write.writable_roots` instead, and its result says that the startup files stay writable.
	`~/.cat/key_helper_programs.json` stays writable too.

The profile that the installer extends or creates also gets a `read` entry for each folder of Claude Code's CAT
installation: its marketplace folder, version folders and data directory, whether or not Claude Code has CAT installed
yet, unless the profile already has an entry for that folder. Sandboxed commands then cannot change the CAT plugin that
Claude Code runs. `status` reports the installation as inconsistent when the selected profile lacks any entry that the
installer adds, or, without a profile, when `writable_roots` lacks the lock folder. A Codex session whose sandbox can
write one of those folders cannot start a Claude Code session; the refusal says that CAT requires the denial, why, and
how to add it: installing CAT again on top of the installed version where the installer adds the entries, or else the
profile change to make.

The installer asks in the terminal, with `Allow this change? [y/N]`. For a built-in profile, without your permission,
or when it cannot ask, it changes nothing and refuses with a message that explains the change. When your agent ran the
install, the refusal carries the exact command that gives the permission: the same installer command with
`--create-profile` before `install`. The agent asks you first, and your harness asks you to approve that command,
because it grants a permission. For `sandbox_mode`, the install goes on without the profile, and running the installer
again in a terminal, or with `--create-profile` before `install`, creates it later.

Uninstalling CAT sets `default_permissions` back to the built-in profile, or removes the line that the install added,
and deletes the profile that CAT created, unless that profile holds settings that CAT did not write or
`default_permissions` still names it; the uninstall result then says what it left.

### Codex hook trust

Codex runs a plugin's hook only after `config.toml` records the hash that Codex computes for the hook, which it records
when you review the hook. CAT's hooks serve the runners and subagents, so without the record a fresh Codex runs none of
them. CAT writes that record only for a hook that you already trusted; it never trusts a hook for you.

- **First install.** The install writes no trust. Codex asks you to review CAT's hooks, and the install result says
  that Codex will ask, naming the events of the hooks.
- **Update and repair.** For each hook of the new release, if `config.toml` already holds a
  `[hooks.state."cat@cat:hooks/hooks.json:<event>:<group>:<handler>"]` table with a `trusted_hash`, the install replaces
  the hash with the new release's hash and says nothing about it. The key holds no version folder, so it names the same
  hook in every release. A hook with no table, such as one that you did not trust or that the release adds, gets none,
  and the result says that Codex will ask you to review it. The install computes the hashes the way Codex 0.160.0
  does, for command hooks of the events `PreToolUse`, `PostToolUse`, `SessionStart` and `SubagentStart`; Codex asks you
  to review any other hook of CAT's plugin.
- **Installations from before this rule.** Earlier installs wrote the trust of every hook themselves. A hash that
  `config.toml` holds for one of CAT's hooks is treated as yours, because it is indistinguishable from a hash that you
  recorded by reviewing the hook.

A table that you marked `enabled = false`, and the records of other plugins' hooks and of your own hooks, stay as they
are, and an update removes the hash that CAT wrote for a hook that the release no longer has. An install refuses, changing nothing, a `config.toml` that holds the state of one of CAT's hooks in a form that it
cannot edit, such as an inline table, and names the table to write.

When you review a hook, Codex also records `trusted_content_hash`, a hash of the plugin's content that an update
changes even when the hooks stay the same; Codex then asks you to review CAT's hooks again. So after an update or
repair that carried trust forward, the installer starts `codex app-server` with the environment that setup recorded,
asks it with `hooks/list` for the hashes of the hooks it finds, and closes it. For each hook that Codex lists from
CAT's plugin in the installed version folder, under the key of a trusted hook and with its hash, it records the content
hash that Codex lists. It does not start Codex when no hook is trusted, changes no other hook's state and no other part
of `config.toml`, and replaces the file atomically. When Codex cannot be started, does not answer within a minute,
refuses, or does not list a trusted hook, the install still succeeds and its result says nothing about it; Codex may
then ask you to review CAT's hooks again.

Uninstalling CAT removes the hashes that CAT wrote, each with the content hash in its table, and the tables that held
nothing else. It keeps a hash that you recorded yourself, because CAT did not write it, and a hash that you changed
after the install, which the uninstall result lists. The isolated homes that CAT's runners create for their nested
sessions and install CAT into are the exception to the install rule: no user reviews them, so CAT writes the trust of
every hook of that CAT there.

When CAT starts a Codex session with a copy of your installed CAT, such as a prompt trial, on Linux with `bwrap` on the
`PATH`, a hook in the copy keeps your approval if its declaration is identical to the one that you approved. CAT does
not compare the copy's other files, because the copy has its own launcher argument file and no startup cache; the hook
runs the copy's launchers. A hook that you have not approved, or whose declaration differs, does not run. On macOS, on
Windows and on Linux without `bwrap`, CAT copies no approval into the session, so the copy's hooks do not run. A copy of
any other installed plugin must have the same content as the approved installation, or its hooks do not run.

### The limits of the boundary

The boundary is the harness's shell sandbox plus the installer's validation. An install changes the plugin's version
folder and marketplace folder, CAT-owned Codex agent files and the permission entries above, and registers the plugin
through the harness's own command-line program, which changes `.claude.json`, `settings.json`, `installed_plugins.json`
and `known_marketplaces.json` in Claude Code, and `config.toml` in Codex, the way the harness itself does. Uninstalling
unregisters the plugin the same way.

Hooks and MCP servers can run outside the shell sandbox as your user. Such code can change anything you can change,
including installer files and policy. Signed release approval authenticates the code you activate; it does not make
that code harmless. Project-controlled harness hooks, MCP servers, sandbox settings, or injected process variables such
as `LD_PRELOAD` are outside CAT's boundary. Administrator ownership of installer files is optional additional hardening,
not a requirement of the per-user installation. No step requires root. Plugin-loading behavior was checked with Claude
Code 2.1.317 and Codex 0.160.0; whether a long-running shared Codex app-server notices an install without restart
remains unverified.

## Installed locations

In the table, `<home>` is the harness home (`~/.claude` or `CLAUDE_CONFIG_DIR` for Claude Code, `~/.codex` or
`CODEX_HOME` for Codex), `<version>` is the plugin version, which looks like `1.0+b0123456789ab`, the release followed
by the first 12 digits of the commit that built the plugin, and `<data>` is the data directory. On Windows, the
separators are backslashes and the installer is `bin\installer.ps1`.

| Location | Claude Code | Codex |
| --- | --- | --- |
| Marketplace folder | `<home>/plugins/cat-marketplace` | `<home>/plugins/cat-marketplace` |
| Version folder | `<home>/plugins/cat-marketplace/plugins/cat/<version>/` | `<home>/plugins/cache/cat/cat/<version>/` |
| Installer | `<version folder>/bin/installer` | `<version folder>/bin/installer` |
| Java runtime | `<version folder>/bin/runtime/` | `<version folder>/bin/runtime/` |
| Data directory `<data>` | `<home>/plugins/data/cat-cat/` | `<home>/plugins/data/cat-cat/` |

For example, Claude Code's installer for the version `1.0+b0123456789ab` on Linux is
`~/.claude/plugins/cat-marketplace/plugins/cat/1.0+b0123456789ab/bin/installer`. The data directory is always inside the
harness home. The capacity-lock folder is always `~/.cat/locks`, with `HOME` (`USERPROFILE` on Windows) required to be
an absolute path. No variable changes where the script downloads from.

The data directory holds `policy.json`; `state/` (the installer's lock, `<h>/update.log`, the record of the permission
entries it added, the record of the environment that the harness home is installed for, and `uninstall.json`, the
progress of an uninstall);
`releases/` (the signed manifest, its signature and the plugin archive of the active release and of the release it
replaced, which a later install reuses without downloading when they verify); and `migration-version`. An install never
deletes the data directory. It stays after an uninstall unless you ask to delete it.

An install sets the new release up and then checks it by running the new release's own installer with the read-only
`status` operation. Only if the check passes does it delete every older version folder of CAT, keeping the folder of
the active version and the folder of the installer that is running; if the check fails, it restores the release that
the harness ran before, and deletes nothing. In Claude Code, it also deletes every other file and folder in
`<home>/plugins/cat-marketplace/plugins/cat/`, which only the installer writes. Claude Code runs CAT in place from
the version folder, so a program that a session started from a deleted folder, such as CAT's request server, can start
no new process; the install lists such programs, with their process ids, and tells you to end that session and start a
new one. Codex runs CAT from its own plugin cache, deletes the
old cache folder when it installs the new version, and runs the version folder with the greatest name, so the install
deletes a folder that Codex would run instead of the active version, such as a newer version's folder after you go
back to an older release. A folder that the installer cannot delete, such as one whose file a process still has open on
Windows, is left, and a later install deletes it. An installer cannot delete the files it runs from while it runs: on
Linux and macOS, uninstall deletes the folder that holds its version folder after it has printed its result, and on
Windows, install and uninstall start Windows PowerShell, which waits for the installer to exit and then deletes that
folder, retrying for up to 60 seconds.

An uninstall removes, in four steps that it records in `state/uninstall.json`: the permission entries that the install
added for this harness (in Codex also the profile selection, the profile and the hook hashes that CAT wrote in
`config.toml`) and the record of the environment; the plugin's registration in the harness; the plugin files, with all version folders and every copy of the plugin that
the harness keeps (in Codex `plugins/cache/cat`), and the Codex custom agents that CAT owns, recorded in its ownership
manifest and still unchanged; and, in Claude Code, your CAT credential file `~/.cat/claude/.credentials.json`, with
`~/.cat/claude` when that leaves it empty, whether or not you delete the plugin data, because the long-lived token in it
has no use without CAT. Its result names the deleted file. A credential file that you saved under another home folder
with `--home` stays until `claude-credential remove --home <dir>` removes it. When `HOME` (`USERPROFILE` on Windows) is
not set, the uninstall cannot find your home folder, so it leaves your credential file and its result says so and how to
remove it. A file or folder that a step would delete and that is already gone is no failure. When `policy.json` is
missing, the running installer's version folder identifies the harness home. The uninstaller skips plugin
registration and settings cleanup, reports why it skipped them and how to finish, and removes the plugin files
and applicable CAT credential file. A data directory created solely to take the uninstall lock is removed.
It never deletes unrelated settings, agents that CAT does not own, or your own files, including `~/.cat/rules`.
When the harness program that the first install recorded no longer exists, uninstall cannot
unregister the plugin: it removes everything else and reports `uninstalled` with `"unregistered": false`.

## What CAT writes and deletes in a project

CAT's hooks write a session's files below `.cat/sessions/<session-id>/` in the project, and add the line
`/.cat/sessions/` to the project's `.gitignore` when Git does not ignore that folder already. The project folder itself
may be reached through a link.

Hooks can run outside the shell sandbox, while a session that the sandbox confines can still put links below its
project. A hook that wrote through such a link would change a file that the session may not write: a link at
`.cat/sessions/<session-id>/rules.md` that leads to `~/.bashrc` would make the next write of the rules replace the
content of `~/.bashrc`. CAT's hooks do not write through a link:

| What a hook finds | What it does |
| --- | --- |
| `.cat` or `.cat/sessions` is a link | Writes nothing, so CAT is not active in the session, and names the link. Replace the link with a folder, then start a new session. |
| Another link where a folder or file of the session belongs, such as a symbolic link or a Windows junction | Removes the link, creates a folder or file in its place, leaves what the link led to unchanged, and names the link. |
| A file of the session is also another file (a hard link) | Never writes into it. To change it, puts a new file in its place, so the other file keeps its content. |
| `.gitignore` is a link or a hard link | Leaves it unchanged, and gives the line to add. |

A hook that runs when a session or a subagent starts shows you these messages, and Codex's hook that runs after a tool
call shows you a warning that names the link. Claude Code gives a hook that runs when a session ends no way to show you
a message, so that hook writes them to its error output. A CAT command that opens a session's folder names a removed
link with its error messages.

CAT also deletes files below the project: when a session starts, the folders of earlier sessions that their harness no
longer keeps, with the worktrees of their prompt optimizer campaigns; when a Claude Code session ends, its rules files;
a campaign's worktree that a command removes or creates again; and the outputs that it saved for a Codex agent. A link
could send a deletion elsewhere: if the `temp` folder of an earlier session led to your home folder, a removal of that
session's folder that followed the link would delete your files. What CAT does when it makes these removals:

| What CAT finds | What it does |
| --- | --- |
| A link on the way to a campaign's worktree, such as a `worktree` folder that is a link to another worktree, or to the repository's worktree registrations, such as a `.git/worktrees` folder that is a link | Creates, removes and repairs no worktree through it, and names the link. It keeps the folder of an earlier session that holds such a worktree. |
| Another link where a file or folder that it deletes belongs, or inside a folder that it deletes | Deletes the link itself and leaves what the link led to unchanged. |
| Another link on the way to a file or folder that it is to delete | Deletes nothing through it and names the link. |

A hook that deletes an earlier session's folder or a session's rules files writes what it could not delete to its error
output.

CAT removes a campaign worktree's registration itself and never runs `git worktree prune`, which deletes the content of
a folder that a link in `.git/worktrees` leads to. CAT therefore leaves the registrations of your other worktrees in
place, also while such a worktree's folder is missing. `git gc`, which Git can also start on its own after commands such
as `git commit`, runs that prune, so a link that a session puts into `.git/worktrees` can still make your own Git
commands delete files elsewhere.

On Linux, CAT creates, moves and deletes files relative to the folders that it checked and holds open, so a folder that
another process swaps for a link after the check receives nothing and loses nothing. A swap while CAT creates a folder
can leave an empty folder where the link leads. On Windows, and possibly on macOS, CAT reaches a file by its path: it
creates the file empty, checks the path and only then writes the content, and it checks a path before it deletes by it. A
process that swaps a folder for a link and back more than once, between the steps of a write, can still receive content
outside the project, and one that swaps a folder for a link between the check and the deletion can still delete a file
there. On every platform, Git creates a campaign's worktree by its path, so a folder that a process swaps for a link
after CAT checked it can still receive the worktree's files. CAT checks a campaign's files out only into the worktree's
folder, also when the repository's configuration names another work tree (`core.worktree`), whose files the checkout
would otherwise overwrite.

Do not run Git in a campaign's worktree outside the sandbox, and do not open that folder in an editor or a shell whose
prompt uses Git. The session's commands can change the worktree's `.git` file, so that it leads Git to settings that
start a program, which then runs outside the sandbox. CAT does not prevent this yet; closing it is open work. To look at
the files, use a program that starts no Git.

CAT deletes an output that it saved for a Codex agent once the agent has read its last part. When Codex cuts a tool's
result, CAT keeps the outputs instead. Codex's hook that runs after a tool call records the cut with an empty file in the
session's folder and another in the temporary folder, which `TMPDIR` or `TEMP` names, or else Java's default. When a
link on the way to the temporary folder lies in a folder that you can write, the hook creates no file there and warns
you, and CAT may then delete a saved output that the session still needs. To prevent that, name in the variable the
folder that the link leads to. For the same reason, CAT leaves a saved output outside the project in place, and warns
you, when such a link is on the way to it.

## The repository that CAT's Git commands act on

Before CAT runs a Git command on a repository that it did not create, such as your project's, it inspects the folder
that the command runs in, so that no program that the repository's configuration names runs. CAT ignores the following
variables that it inherits, so that the repository Git acts on is the folder CAT inspected before running the command:
`GIT_ALTERNATE_OBJECT_DIRECTORIES`, `GIT_COMMON_DIR`, `GIT_CONFIG`, `GIT_DIR`, `GIT_GRAFT_FILE`,
`GIT_IMPLICIT_WORK_TREE`, `GIT_INDEX_FILE`, `GIT_OBJECT_DIRECTORY`, `GIT_PREFIX`, `GIT_REPLACE_REF_BASE`,
`GIT_SHALLOW_FILE` and `GIT_WORK_TREE`. For example, with `GIT_DIR` set to another repository, CAT still
works on the repository of the folder that the command runs in.

## Runners' isolation

CAT's `claude-runner` and `codex-runner` start an isolated Claude Code or Codex session, which authenticates as
"Login" describes. Both plugins hold both launchers, so a session in either harness can run either harness.

### Login

A Claude session uses the credential of a source home. The source home is the folder that a launch names with
`--home <dir>`, an absolute path, or else your home folder. Its Claude folder is `<dir>/.claude` with `--home`, and
otherwise the folder that `CLAUDE_CONFIG_DIR` names when the environment that starts the runner sets it, or else
`.claude` in your home folder. The session takes only these credentials, and the runner chooses the one that it
receives in Claude Code's own order, which is the order of this list:

- the `ANTHROPIC_AUTH_TOKEN` entry of the `env` setting of that folder's `settings.json`;
- its `ANTHROPIC_API_KEY` entry;
- the `apiKeyHelper` setting of `settings.json`, which the session runs with the source home as its home folder;
- the `CLAUDE_CODE_OAUTH_TOKEN` entry of `env`, a token that `claude setup-token` printed;
- CAT's credential file, `.cat/claude/.credentials.json` in the source home, which holds an Anthropic API key, a
  token that `claude setup-token` printed or a token that your Claude account issued for sessions, saved with
  `claude-credential set`. It takes the place where Claude Code ranks a `/login` login, last. `CLAUDE_CONFIG_DIR` does
  not move it.

`claude-credential`, a launcher of the Claude Code plugin, saves, reports and removes CAT's credential file. `set` reads
the token from a prompt that does not show what you paste, or from standard input, never from an argument, which
process listings and shell history would show, and refuses a token that does not start with `sk-ant-api`, `sk-ant-oat`
or `sk-ant-usr`. It writes a new file, readable by you alone (mode `0600`, in a `.cat/claude` folder of mode `0700`, or
an access list of you alone on Windows), and renames it over the earlier file, so that a launch that reads the file
meanwhile reads the earlier token or the new one. It refuses a `.cat/claude` or `.credentials.json` that is a symbolic
link or an entry of the wrong kind. No report or message of the command holds the token. It refuses to run in a
nested session, so that a session cannot choose the credential that its parent's later launches bill. The sessions
that runners start cannot read the file, but your own Claude Code sessions, which CAT's installer does not restrict,
can, as they can read a token in your own `~/.claude/settings.json`.

A chosen token reaches the session's Claude Code only through a key file, `cat-api-key` in the session's own `.claude`
folder, readable by you alone, which the session's `apiKeyHelper` prints. The runner writes it before the session's
Claude Code starts and deletes it once Claude Code has exited. No token goes into the environment of the session's
Claude Code, so the commands and hooks that it runs inherit none. The `ANTHROPIC_BASE_URL` entry of `env`, which holds
no secret, goes into that environment.

A session never uses a login that `/login` stores, in `.credentials.json` or the macOS Keychain: the runner neither
shares, copies nor reads it, and the session's Claude Code keeps its own login store, the session's new and empty
`.claude` folder. Sessions therefore never refresh, write or replace your login. A source home whose only Claude
credential is such a login is refused: run `claude setup-token` and save the token that it prints, or save an
Anthropic API key or a token that your Claude account issued for sessions (it starts with `sk-ant-usr`), with
`claude-credential set --home <source home>`, as the refusal says.

No hook, permission, plugin, MCP server or other setting of the source home reaches the session. The session takes
none of `ANTHROPIC_API_KEY`, `ANTHROPIC_AUTH_TOKEN`, `ANTHROPIC_BASE_URL`, `CLAUDE_CODE_OAUTH_TOKEN` and
`CLAUDE_SECURESTORAGE_CONFIG_DIR` from the environment that starts the runner, and a project or managed settings file
whose `env` sets one of them, or that sets `apiKeyHelper`, refuses the session. A project's `.claude/settings.json` or
`.claude/settings.local.json` that sets `awsAuthRefresh`, `awsCredentialExport`, `gcpAuthRefresh`, `otelHeadersHelper`
or `proxyAuthHelper`, each a command that Claude Code runs itself, outside every sandbox, also refuses the session.
Claude Code reads `customHeadersHelper` from user and managed settings only, so a project's settings file that sets it
is not refused. Every Claude session that a session requests, directly or through a session of the other harness, uses
the same source home; a launch inside a nested session cannot name another one.

When the source home's `env` sets `ANTHROPIC_BASE_URL`, the session sends its requests to that gateway. CAT neither asks
which kind of login the gateway bills nor records one: a proposal states the same minimum session count for every login.

CAT's credential file and a `settings.json` whose `env` holds a token must each be a regular file, not a symbolic
link, whose mode grants its group and other users nothing, such as after `chmod go= <file>`. The session that starts
the runner must also be allowed to read each file that the runner reads in the source home, so that a launch never uses
a credential that its requester could not read. The commands and file tools of the session, and of every session that
it requests, cannot read these two files, the session's key file, the source folder's `.credentials.json`, which holds
your own `/login` login, or a file that the `apiKeyHelper` command names by an absolute path, a `~/` path or the
relative path of an existing file, also after `=`, after the colon of an option's name, as in `-Path:keys/api`, or
attached to a short option, as in `-F/keys/api` or `-F~/keys/api`. On Windows, `~\` names your home folder as `~/`
does, and a path without a drive, such as `\keys\api`, or with the drive of the folder that the helper runs in and no
separator, such as `C:keys\api`, is a relative path. There CAT also reads each name as Windows opens it: it leaves out
trailing blanks and a trailing `::$DATA`, and it reads `keys\api:token`, which names a stream of `keys\api`, as
`keys\api`, the file that holds the stream.
Your sessions can still read two kinds of file that the command names. The first is a program that the command runs and
whose mode grants its group or other users access, such as `/usr/bin/cat`, which they can also run. The second, on Linux
and macOS, is a file that another user owns and every user can read, such as a certificate file that `root` owns with
mode `0644`, which your commands may need, for example to check a server's certificate. Every user can read a file when
its mode grants other users read access and every folder above it lets other users enter it. Keep a key in a file that
only you can read, not in a file of either kind. Every other file that the command names by such a path, such as the key
file of `cat ~/keys/api`, must pass the same mode check as CAT's credential file. A program or script that the command
runs need not. On Linux and macOS, a file that another user owns passes this check whatever its mode grants: who may
read it is that user's choice. Unless every user can read it, your sessions cannot, and a symbolic link is still
refused. On Windows the check reads a file's access list, whoever owns the file, so a file that other users may use is
refused there, a public system file included. If others have to keep their access to a file that holds a secret, name a
private copy of it directly in the command: CAT neither checks a file that only a script names nor keeps your sessions
from reading it. If the file holds no secret, such as a public system file, you may instead wrap the command in a
script and pass the script each file that holds a secret as an argument, as the refusal says. A quoted `~`, as in
`cat "~/keys/api"`, is not your home folder to the shell, but some programs, such as `ssh`, read it as your home folder
themselves. CAT cannot tell whether a program does, so it applies the mode check and the read denial to `~/keys/api` in
your home folder. It also applies both to an existing file that the command names by a relative path, such as `api.key`
or `./~/keys/api`, read in the folder that the helper runs in, the new session's project, and checked in `--project` and
`--workspace`. A quoted `"~/keys/api"` is therefore checked in both places. A relative word that names no file adds
nothing. Under a sandbox, a relative path to a file in a subfolder of the project is refused, as the list of refusals
below says.

A command by which `security`, `secret-tool` or `op` reads a value holds words that name what to read, not a file: in
`security find-generic-password -s claude -w`, `claude` names a keychain item, even when the project holds a file
`claude`. Where such a command has one of the forms that the list below allows and no construct of the shell, CAT reads
a word of it as a file, for the mode check, the read denial and the refusals below, only when the word holds `/` (or on
Windows `\`) or starts with `~`, is the value of `op --config`, or is a keychain that `security` searches. Of `cat`, a
script file and every other program, any argument may name a file.

One of the files that your sessions cannot read can lie in `--project` or `--workspace`, such as a key file `api.key`
that the helper reads. A file that `--deny-read` names is never copied, and CAT refuses a launch whose helper reads
such a file by a relative path. For a key file that only CAT denies, the following holds. When the helper names the file
only by an absolute path or a `~/` path, the new session's
project holds no copy of it, and neither does the copy of the project as the session received it, which CAT keeps with
the session's results: the helper reads the original. When the helper names it by a relative path, the new session's
project holds a copy. The session's file tools can read neither that copy nor the original, and a sandboxed session's
commands cannot read them either. Claude Code runs the `apiKeyHelper` in the new session's project, where it reads the
copy, so CAT does not start a sandboxed session with such a helper, whose commands could change that copy, as the list
of refusals below says. It starts only an unsandboxed one, whose commands run without a sandbox, so CAT cannot keep
them from reading the copy or the original. The first commit of the Git repository that CAT creates for that project
leaves the file out, so `git show HEAD:api.key` fails there. The copy of the project as the session received it holds
the file, with the same read denial. A resume of the session hides every copy that an earlier start of it hid, also
when the original file or its folder has since been removed or renamed.

The new session takes its login from the source home or the harness home, so when that folder lies in `--project` or
`--workspace`, the new session's project holds no copy of the folder's login files, neither does the copy of the project
as the session received it, and no commit of the new session's project holds them. A resume removes such a copy that an
earlier start left. CAT treats these files as login files, whatever each one holds:

- For Codex: `auth.json`, `config.toml` and the keyring file `secrets/codex_auth.age` in the Codex folder.
- For Claude Code: `.credentials.json`, `settings.json`, `settings.local.json`, `.claude.json` and every file of the
	[`backups` folder](https://code.claude.com/docs/en/claude-directory), in which Claude Code keeps earlier versions of
	`.claude.json`, in the Claude folder.

A harness home is the Codex folder or the Claude folder itself, so its login files are those of its harness. A source
home can hold the logins of both harnesses, so both lists apply to it, together with its `.claude.json` and
`.cat/claude/.credentials.json`. Its Codex and Claude folders are `.codex` and `.claude` in it, and without `--home`
also the folders that `CODEX_HOME` and `CLAUDE_CONFIG_DIR` name.

The same holds, wherever the new session's login comes from, for your own login files: those of the home folder and the
harness folders of the environment that starts the runner, the folders that a launch without `--home` reads. A project
that holds your home folder, or a folder that `CODEX_HOME` or `CLAUDE_CONFIG_DIR` names, would otherwise give the new
session your own login. A sandboxed session cannot read, where they are, the login files of the source home, the harness
home or your own folders that exist when CAT starts it.

A launch through the [request server](#the-request-server) carries copies of `--project` and `--workspace`, which the
server unpacks into its response folder. CAT matches the absolute and `~/` paths that the helper names against your own
folders, and the new session's commands cannot read the copies of the file that the server unpacked. A relative path
leads to those copies and to the new session's copy, so the file in your own project is not one that CAT denies for it:
name the key by an absolute path to deny it. A sandboxed session that the request server starts cannot read the folder
that holds the responses of all requests, so it cannot read another request's files or results. The one exception is
the evidence that its own request names.

Claude Code runs the `apiKeyHelper` command outside every sandbox, and runs it again while the session runs, so CAT
refuses to start a session in these cases. Each refusal names the settings file.

- The command names a program or script by a relative path, such as `./print-key`, `python3 gen.py`,
  `nohup ./print-key` or `sh < ./key.sh`, or the `PATH` that runs it names a folder by a relative path or has an empty
  entry. This applies to every launch. CAT finds such a name behind the programs that it knows to run code, such as
  `nohup`, `timeout`, `eval`, `sh`, `python3.12`, `php` or `awk -f`. For one whose options it does not read, such as
  `java` or `go`, the first later word that starts with `./` or `../`, or ends with a script's extension such as `.go`,
  counts as the script.
- A sandboxed session requests the launch, and the command is not one program followed by its arguments. The program
  is an absolute path, a `~/` path or a name without a folder. CAT refuses every shell construct: operators,
  redirections, expansions, command substitutions, here-documents, variable assignments, unquoted pattern characters,
  a `~` that does not start a path under `~/`, comments and shell words such as `if`.
- A sandboxed session requests the launch, and the program is none of these:
  - `cat`.
  - `op` as `op read ...` or `op item get ...`, `security` as `security find-generic-password ...` or
    `security find-internet-password ...`, or `secret-tool` as `secret-tool lookup ...`, with the words after the
    program's name as its first arguments. `op` and `security` can run other programs, and `secret-tool` can change the
    key store, so CAT refuses every other form, such as `op --account work read ...`, unless you added the name or the
    program is a script file as below. An `op` form is also refused when it writes a file: with `-o`, `--out-file`,
    `--file-mode`, `-f` or `--force`, or with one-letter options written together that hold `o` or `f`, such as `-no`.
  - A script file that the command names by an absolute path or a `~/` path and that starts with `#!`, or on Windows a
    `.cmd` or `.bat` file. It passes with any arguments, also when it is named `op`, `security` or `secret-tool`. A
    file named like a shell, an interpreter or a program that runs another command, such as `sh`, `env`, `timeout`,
    `python3.12`, `npx`, `git`, `ssh` or `docker`, does not count.
  - A program that you added to `~/.cat/key_helper_programs.json`, such as
    `{"format_version": 1, "programs": ["git"]}`. An added program passes whatever it runs. A missing or empty file adds
    no program. CAT reads the file only when no requesting session's commands can write it or move another file into its
    place. When they can, or when a file that is not empty does not have this form, a program that only the file would
    approve is refused.

  When the program is a symbolic link, the name of its final target must pass too: a `print-key` that links to `python3`
  is refused, unless it is a script file that links to another script file. The refusal names the program, the file to
  add it to and that an added program runs outside every sandbox. On Windows, a program that the command names by a path
  such as `~/bin/print-key` is `print-key.exe` when no file has the exact path, so CAT checks that file and its link,
  and refuses a session whose commands can write either path. For a Codex token command, CAT checks `print-key` and
  `print-key.exe` also when both exist, because Windows runs `print-key.exe` and a shell of Git for Windows runs
  `print-key`: each must pass, and your sandboxed sessions' commands must be able to write neither. For a Claude helper,
  CAT also checks both for a path that follows `cmd`, `powershell` or `pwsh` in the command: your sandboxed sessions'
  commands must be able to write neither `print-key` nor `print-key.exe`, whether or not they exist.
- The requesting session or the new session is sandboxed, and a word that names a program or script holds an
  expansion, such as `"$PWD/print-key"` or `~+/print-key`, so that CAT cannot know which file runs.
- The requesting session or the new session is sandboxed, and its commands can change a program, file or folder that
  the command names, or what a folder of `PATH` holds: by writing it, by writing the target of a symbolic link, or by
  writing a folder on the way to it. The command names a file or folder with an argument, with the part of an argument
  after `=` or after the colon of an option's name, or with a path that is attached to a short option, as in `-K/path`,
  `-F~/path` or `-Fssh.cfg`. A relative
  name is read in the folder that the helper runs in, the new session's project, which holds a copy of `--project` and
  `--workspace`: CAT checks the file or folder of that name in those folders and in the project. A program that gets a
  `~` as it stands, as from `"~/key"` or `-F~/path`, may read it as your home folder or as a folder named `~` in the
  folder that it runs in, so CAT checks both. In the folder named `~`, CAT also refuses a file that does not exist yet
  when your sandboxed sessions can create it: `cat "~/keys/api"` in a project that they can write is refused even
  without that file. Name such a file by its absolute path. An unsandboxed session adds no refusal here, because its
  commands can write everything. On Windows, the folders that CAT searches for a pattern of file names count too, even
  for a pattern that matches nothing, because a file created there later may match it: `jq .items[0]` is refused when
  your sandboxed sessions can write the folder that the helper runs in.
- The requesting session or the new session is sandboxed, and a relative path of the command names an existing file in
  a subfolder of `--project` or `--workspace`, also through a symbolic link, as in `cat keys/api.key` or
  `cat ./~/keys/api`. A sandbox hides a file by its path, which renaming a folder above the file changes: your sessions
  could rename `keys` and read the key. Move the key outside the project and name it by its full path. A file directly
  in `--project` or `--workspace`, as in `cat api.key`, passes this check. The case above, of a file that the
  requesting session or the new session can change, still refuses it for a sandboxed Claude Code session, which can
  change the copy that its helper reads.
- On Windows, the requesting session or the new session is sandboxed, and an argument, its part after `=` or a value
  attached to a short option starts with `/` and names no drive, such as `/tmp/key`, a switch such as `/q`, or
  `/c/../tmp/key`, whose `..` leads above drive C. So is what follows the colon of an option's name, which refuses
  `-FC:/keys/key`. A program of Git for Windows reads such a path from folders of its own, so CAT cannot tell which file
  it is. Name a file by a path that starts with its drive, such as `C:/Keys/key`, and write an option and its path as
  two words, `-F C:/Keys/key`. The one exception is `/dev/null`, which passes unless your sandboxed sessions' commands
  can create or write `\dev\null` on the drive of the home, a project folder or the results folder: a program of Git for
  Windows reads the null device under that name, another program reads that file, and CAT cannot tell reliably which of
  the two runs.
- On Windows, the requesting session or the new session is sandboxed, and a program, a script or an argument's file is
  named by a path that starts with two separators, such as `\\localhost\C$\keys\key` or `//server/share/key`, or an
  entry of `PATH`, `--home`, `--project` or `--workspace` starts with them, as in `--project \\server\share`. Such a
  path leads to a share or a device, through which the command reaches files that your sandboxed sessions' rules do not
  cover. When the requesting session or the new session is sandboxed, CAT also refuses a `--home` or `--harness-home`
  that starts with two separators, or that a symbolic link leads to such a path, whether or not a command reads a file
  there. This also covers your own home folder when a launch names no `--home`: pass `--home` with a folder on a drive.
  CAT tells that a path leads to a share only from two separators at the start of the path, or of what a symbolic link
  leads to, so it does not detect a drive letter that is mapped to a share. After `net use Z: \\server\share`, the path
  `Z:\keys\key` passes this refusal and the other refusals of shares that this document describes.
- On Windows, for every launch, the command names a file below the current folder of another drive than the new
  session's project, `--project` or `--workspace`, as in `D:key`, which CAT cannot know. Name the file by a full path,
  such as `D:/Keys/key`. CAT reads a parameter and its value in one word the same way, `-Method:Get` as `d:Get`: write
  them as two words, `-Method Get`.
- On Windows, for every launch, a word of the command, or a part of one, names a device, as `\\.\C:\keys\key` and
  `\??\C:\keys\key` do, a folder's index (`::$INDEX_ALLOCATION`), or a stream of another type than a file's content,
  as `keys\key::$BITMAP` does. CAT also refuses a name that starts with a drive and a separator, with two separators, or
  as `/c/` does, when it names a stream of a file that does not exist, as `C:\keys\missing:token` does without a file
  `C:\keys\missing`. CAT cannot check the file of such a name. As Windows does, CAT drops the periods and blanks at the
  end of a name, apart from those of a last part `.` or `..`, so it checks `keys\key::$DATA.` and `keys\key .` as
  `keys\key`.
- On Windows, for every launch, a word of the command, or a part of one, is a pattern of file names that starts with a
  drive or two separators, that may match a file in the folder that the command reads it from, or, for a pattern that
  starts with `~/`, that may match a file below your home folder. A word is a pattern when any part of its path holds
  `*`, `?` or a set of characters such as `[ab]`, and it holds no colon after its drive's and none of `< > | "`. CAT
  reads the words of the text that a shell of the command receives as code one by one, not the whole text as one pattern.

  Windows also matches a pattern against the short name that it gives a file, such as `API~1.KEY` of `api.key2`, so CAT
  counts more matches than Windows finds. In each part of the path that is a pattern, it takes the text ahead of the
  first `*`, `?` or set of characters, drops the periods and blanks at the end of that text and keeps at most its first
  two characters. A name matches if it starts with those characters, in any letter case. A short name drops blanks and
  periods and may hold `_` for each of `+ , ; = [ ]` and for a character outside ASCII, so a name also matches if it
  starts with those characters once its blanks and periods are removed and each such character is replaced by `_` (by
  two for a character such as an emoji, which Windows stores as two units): `keys\ke*` may match `keys\.key`, and `cr*`
  may match `.credentials.json`. Of a name with one character ahead of its extension, CAT compares only the first of
  the pattern's characters with that spelling, because the short name holds `~` or a hex digit after that character:
  `keys\k~*` may match `keys\k.key2`, whose short name is such as `K~1.KEY`. When no character remains, every name
  matches. So `keys\key.???` may match each
  name of `keys` that starts with `ke`, and `*.txt` may match every file. A pattern that matches nothing this way, such
  as the filter `.items[0]` in a folder where no name starts with `.i`, passes. CAT also refuses the launch when
  checking the command's patterns makes it read more than 10,000 entries of folders: name the files by their paths.

  CAT reads a parameter and its value in one word as above, `-Filter:*.txt` as the pattern `r:*.txt` on drive R: write
  them as two words, `-Filter *.txt`, which this check passes only when the folder that the command reads it from holds
  no file.

To pass these checks, move the command's logic into one script file that your sandboxed sessions cannot change, and name
that file by its absolute path. CAT neither checks a file that only the script names nor keeps your sessions from
reading it, so pass each file that holds a secret to the script as an argument.

These checks have limits, which your sandboxed sessions could use to change what the command does:

- CAT cannot tell a relative name of a file that does not exist from another word of the command, such as
  `op://vault/item`. A relative name, also one attached to a short option as in `-Fssh.cfg` or one in a subfolder as
  in `keys/token`, that names no file or folder when CAT starts the session therefore passes, although your sessions may
  create one there afterwards. A file created there later gets neither the owner-only check nor the read denial, so
  what the command then reads from it can come from your sandboxed sessions, and they can read what you put in it. The
  exception is a file in a folder named `~`, described above.
- CAT reads the words of the command as they are written and runs none of its shell code. It therefore does not find a
  file whose path the code builds as it runs, as in `cd keys && cat token` or `cat "$PWD/keys/token"`: neither the
  mode check, the read denial nor the refusal of a file in a subfolder applies to it. A command that a sandboxed session
  requests holds no such code.
- CAT does not check the files inside a folder that the command names, and reads no other way of naming a file, such as
  the `@/path` of curl's `-d`.
- CAT recognizes a program by its name and by the name of its link's final target, so a copy or a hard link of an
  interpreter under an approved name, such as `cat`, passes. CAT does not check what an approved script runs.
- CAT does not follow a program that it does not know to run code: it reads the words after such a program as that
  program's arguments, although the program may run one of them.

Before it starts the session, and with status 2, `claude-runner` refuses a source home that holds none of the
credentials above, a `/login` login alone included, a CAT credential file that is not `{"format_version": 1, "token":
"<token>"}` with a token that starts with `sk-ant-api`, `sk-ant-oat` or `sk-ant-usr`, a relative or missing `--home`, a
source `env` that selects another provider or profile (`CLAUDE_CODE_USE_BEDROCK`, `CLAUDE_CODE_USE_VERTEX`,
`CLAUDE_CODE_USE_FOUNDRY` or `ANTHROPIC_PROFILE`), a CAT credential file or token-holding `settings.json` that others
may access, and an `apiKeyHelper` command that fails a check above. Its message names the file, the option or the
setting, and never quotes a secret. The session's `control/session.json`, its receipt and each
response record the source home and the names of the parts that the session received, never their values.

A Codex session also uses the authentication of a source home, which a launch chooses with `--home <dir>` as for a
Claude session. Its Codex folder is `<dir>/.codex` with `--home`, and otherwise the folder that `CODEX_HOME` names when
the environment that starts the runner sets it, or else `.codex` in your home folder. CAT chooses the session's login
among these parts of that folder by Codex's own rules:

- the `model_provider`, `openai_base_url`, `forced_login_method`, `cli_auth_credentials_store` and `web_search`
  settings of `config.toml`, and the `[model_providers.<id>]` table of the provider that `model_provider` selects;
- the selected provider's own credential: the variable that its `env_key` names, an inline
  `experimental_bearer_token`, its `auth` token command, the `credential_export` command of its `gateway_oauth`
  sign-in, or the secret headers of its `http_headers` and `env_http_headers`;
- otherwise your Codex login: an API key or a ChatGPT sign-in in `auth.json`, as `codex login` writes it; the same
  login in the operating system's keyring (the Secret Service on Linux, the Keychain on macOS, the credential store
  on Windows, each under the name `Codex Auth`) when `cli_auth_credentials_store` is `keyring` or `auto`; or, when
  the store is `file` and the folder holds no `auth.json`, `CODEX_API_KEY` or `OPENAI_API_KEY` from the environment
  that starts the runner. An access token or a personal access token in `auth.json` is a key.

The session's `.codex` folder, the `CODEX_HOME` of its Codex and of its commands, never holds a login that can change.
Its `config.toml` sets `cli_auth_credentials_store = "ephemeral"`, so its Codex stores no login, carries the source's
`web_search` value (`cached` when the source sets none), and selects the session's copy of the provider without its
secrets, whose `auth` table runs CAT's token command. A key that cannot change, an API key or the value of `env_key`
or of `experimental_bearer_token`, goes into the session's key file, `cat-api-key` in the session's `.codex` folder,
readable by you alone, and CAT's token command prints it. Every other login is served by the login service of the
request server that serves your top-level session, and only that server reads the login or runs the source's
commands:

- A ChatGPT sign-in, in `auth.json` or in the keyring, is read read-only at each request, and the service serves its
  access token, which the session sends with your ChatGPT account's header. The service never refreshes the sign-in
  and never writes the file or the keyring item, so the session and your own Codex share it and your Codex alone
  refreshes it. When the access token has expired and the source holds no newer one, the session's turn fails with a
  message that names your login: open Codex on that source home, or sign in to it again, so that it renews the
  sign-in.
- A provider's token command and a `gateway_oauth` provider's `credential_export` command run in the server, with the
  source home as their home folder. The server keeps the token for the provider's `refresh_interval_ms`, or Codex's
  default of 300000 when it sets none, and runs the command for each request when it is 0. The session's settings and
  environment do not name the command. When a sandboxed session requests the launch, the server starts the program's
  file that the launch's `PATH` leads to from its name. On Windows, CAT refuses to run a batch-file (`.cmd` or
  `.bat`) token command whose path or arguments hold any of `% " & | < > ^ ,` or a line break, because `cmd.exe`
  reads a batch file's command line again. CAT refuses to start a session, naming the setting and its file, in these
  cases:
  - The command names a program or script by a relative path, or the `PATH` that runs it names a folder by a relative
    path or has an empty entry. This applies to every launch. CAT finds such a name behind the programs that run code
    as it does for the `apiKeyHelper` command above. As Codex does, CAT reads no `~` in a token command's program as
    your home folder, so it refuses a program such as `~/print-key` as a relative path. On Windows, it also refuses a
    command whose own program is a path such as `/c/tools/print-key`, which names no drive to Windows: write
    `C:/tools/print-key`.
  - A sandboxed session requests the launch, and the command's program does not pass, with the command's arguments, as
    a program of the `apiKeyHelper` command above, where a script file is named by an absolute path, not a `~/` path.
  - The requesting session or the new session is sandboxed, and a word of the command's inline shell code that names a
    program or script holds an expansion, such as `sh -c '"$PWD/print-key"'`.
  - The requesting session or the new session is sandboxed, and its commands can change the command's program, a file
    or folder that its arguments name, or what a folder of `PATH` holds: by writing it, by writing the target of a
    symbolic link, or by writing a folder on the way to it. On Windows, the folders that CAT searches for a pattern of
    file names count too, as for the `apiKeyHelper` command above. An argument names a file or folder as a whole, with
    its part after `=` or after the colon of an option's name, or with a path that is attached to a short option, as in
    `-K/path`, `-F~/path` or `-Fssh.cfg`. On Windows, a script that a program gets by a path such as `/c/tools/key.py`
    is checked both as `C:/tools/key.py` and as `\c\tools\key.py` on the drive of the command's working folder, where a
    native program opens it, also when no file is there yet. A relative
    name is read in the folder that the command runs in: its `cwd`, or else the source home. No shell reads the
    command's arguments, so the program gets an argument `~/key` or `--key=~/key` as it stands. It may read the `~` as
    your home folder or as a folder named `~` in the folder that the command runs in, so CAT checks both, and also
    refuses a file of that folder that does not exist yet, as for the `apiKeyHelper` command above. Within an argument
    that holds inline shell code, as in `sh -c 'cat ~/key'`, an unquoted `~/` path is in your home folder.
  - On Windows, the requesting session or the new session is sandboxed, and an argument holds a path that starts with
    `/` and names no drive, other than a `/dev/null` that passes as for the `apiKeyHelper` command above, where the
    drive is that of the command's working folder, or a program, a script or an argument's file is named by a path that starts with two
    separators, as for the `apiKeyHelper` command above, or the command's working folder or an entry of `PATH` starts
    with them. Name a file by a path such as `C:/Keys/key`.
  - On Windows, for every launch, the command names a file below the current folder of another drive than its working
    folder's, or a name or a pattern of file names that CAT refuses for the `apiKeyHelper` command above, with the
    pattern looked up in the command's working folder.
  - The requesting session or the new session is sandboxed, and a relative path of the command, read in its `cwd` or
    else the source home, names an existing file in a subfolder of `--project` or `--workspace`, also through a symbolic
    link, for the reason given for the `apiKeyHelper` command above. Move the key outside the project and name it by its
    full path. A file directly in `--project` or `--workspace` passes this check.
  - A sandboxed session requests the launch, and `PATH` leads a bare program name to no file.

  To pass these checks, move the command's logic into one script file that your sandboxed sessions cannot change, and
  name that file by its absolute path. CAT neither checks a file that only the script names nor keeps your sessions from
  reading it, so pass each file that holds a secret to the script as an argument. The limits of the checks of the
  `apiKeyHelper` command above apply to these commands too.
- A provider's secret headers are added by a forwarder of the server that listens on a loopback address: the session
  sends its requests to the forwarder with a token of its own, and the forwarder passes them on to the provider's
  `base_url` with the headers and the bearer token added and the session's token removed.
- A login in the keyring is served only when your top-level session can itself reach the keyring: when it runs
  unsandboxed; on Linux, when its sandbox lets its commands reach local services (Codex with full network access,
  Claude Code with `sandbox.network.allowAllUnixSockets`) and does not deny reading the session bus's socket; on macOS,
  when its sandbox lets its commands reach local services; and on Windows, only unsandboxed. Every launch, whichever
  nested session requests it, is checked against the policy of the top-level session's main thread.

The service listens on a socket in a new folder that only your user account can open. The request server creates the
folder below the configuration folder of your top-level session's harness, such as `~/.claude` or `~/.codex`, or else
below its temporary folder or, outside Windows, `/tmp`. It takes the first of these that it can tell your top-level
session's commands cannot change: neither that folder, nor a folder that holds it, nor a folder that holds a symbolic
link on the way to it. A command that could change one of them could put its own socket in the service's place and
receive the key that opens your login. On Windows, a folder on a share or a device does not qualify when your top-level
session is sandboxed. When no folder qualifies, the server starts without a login service and refuses
each session that needs one, naming each folder, why it does not qualify and what to deny. The server checks the folder
again before each launch, so once your settings let the session's commands change it, a launch that needs the service is
refused. The commands and file tools of every sandboxed session that the server's runners start or resume, Claude Code
or Codex, can neither read nor change the folder, also when the launch is refused the socket for that reason, except
that Codex's `unelevated` Windows sandbox cannot deny reads (see
[Sandboxes on native Windows](#sandboxes-on-native-windows)).

The socket's address, and the key with which a runner opens a session's login, go from the server to each runner, and
from each runner to the runners that it starts, in their environment alone, and are in no request, no response and no
file that a session reads. When a runner opens a session's login, the service issues a credential for that session
alone, which the runner writes into the key file; CAT's token command presents it, and the service answers with a bearer
token and nothing else. When the session's Codex app-server ends, the runner removes the key file and ends the
credential, so the service serves that session no more tokens; a resume writes a new key file and opens a new
credential. The service ends with the request server. A session's commands cannot run `codex login` or `codex logout`.

No hook, MCP server, profile or other setting of the source's `config.toml` reaches the session. The session's Codex
receives neither `CODEX_API_KEY` nor `OPENAI_API_KEY` from the environment that starts the runner, and a system or
managed Codex configuration that sets `openai_base_url`, `forced_login_method`, `model_provider` or `model_providers`
refuses the session, because it would replace the source home's credential or host. Every Codex session that a session
requests, directly or through a session of the other harness, uses the same source home.

CAT also checks the files that Codex reads from the machine for every session, and refuses a sandboxed Codex session
when they could give it more than its sandbox policy allows. Codex reads them from `/etc/codex` on Linux and macOS, and
from `OpenAI\Codex` in the program data folder on Windows: `config.toml`, `managed_config.toml` (Linux and macOS only),
`requirements.toml` (which the Windows registry value `RequirementsPath` can move), `hooks.json`, and the `rules`,
`agents` and `skills` folders. A refusal names the file or folder and says what to change.

CAT refuses the session when any of these holds:

- The commands of a sandboxed session that asks for it, directly or through other sessions, could change or create one
  of these files or folders, something in it or a folder above it, whether or not it exists yet.
- `config.toml` or `managed_config.toml` sets something that Codex `rust-v0.180.0` publishes and that CAT does not know
  to be harmless. The harmless settings are the model and its instructions; what Codex records and reports; its terminal
  interface and a few limits; permission profile and `sandbox_workspace_write` entries that give the session no more
  than its policy; `web_search` as `disabled` or `cached`; subagent limits and the default subagent model, but no
  subagent role; and the Windows sandbox selection. Of the published features, these files may set `fast_mode`,
  `ultrafast_mode`, `multi_agent`, `multi_agent_v2` and `prefer_mxc` to `true` or `false`, `network_proxy` to `true` (or
  `false` for a session without hosts), and a feature that gives a capability, such as `hooks`, `plugins` or
  `shell_tool`, to `false` only. A setting or feature that this Codex release does not publish passes and is not
  recorded.
- `managed_config.toml` sets `approval_policy` to anything other than `"never"`. `config.toml` may set any value.
- `hooks.json` declares a hook, or CAT cannot parse it.
- `rules` holds a `.rules` file, `agents` holds a `.toml` file at any depth, or `skills` holds a `SKILL.md` file that
  Codex can load, even if no session can change it. Remove the file.
- `requirements.toml` declares `hooks`; its `allowed_approval_policies` leaves out `never`; its
  `allowed_web_search_modes` allows a mode other than `disabled` but not `cached`; it sets `allowed_permission_profiles`
  or `default_permissions`; it sets anything in `permissions` other than `filesystem.deny_read`; it sets a `features` or
  `feature_requirements` value that `config.toml` may not set; or it sets another entry that Codex reads and CAT does
  not know to only restrict the session. Entries that only limit a session, such as `allowed_sandbox_modes`,
  `mcp_servers`, `plugins` and `rules`, pass.

CAT does not check requirements that macOS managed preferences or Codex's cloud configuration supply.

The secret files of a Codex source are the `auth.json` that the session's login uses and a `config.toml` that holds an
inline secret, and they pass the same mode check as CAT's credential file. The commands and file tools of the session,
and of every session that it requests, cannot read them, the session's key file, the folder of the login service's
socket, or a file that an argument of a token command or a `credential_export` command names by an absolute path, a `~/`
path or the relative path of an existing file, also after `=`, after the colon of an option's name, as in
`-Path:keys/api`, or attached to a short option, as in `-F/keys/api`, `-F~/keys/api` or `-Fkeys/api`. A relative path is
read in the folder that the command runs in: its `cwd`, or else the source home. An argument `~/key` also covers an
existing file `key` in a folder named `~` there. On Windows, `~\` names your home folder as `~/` does, and `\keys\api`
and, on the working folder's drive, `C:keys\api` are relative paths. There CAT also reads
a path such as `/c/keys/key` in these arguments as `C:/keys/key`, as the shell of Git for Windows does, also after `=`,
attached to a short option or inside shell code, and checks that file and denies reading it as it does for
`C:/keys/key`. A native program opens `/c/keys/key` as `\c\keys\key` on the drive of the command's working folder, so
when a program's argument names a file that exists there, CAT checks that file too and keeps your sessions from reading
it. CAT also reads each name in these arguments as Windows opens it, as for the `apiKeyHelper` command above. Which
words of a command by which `security`, `secret-tool` or `op` reads a value name a file is as for the `apiKeyHelper`
command above, and so is what the sessions can read of such a file that lies in `--project` or `--workspace`. The
sessions can still read a program that the command runs and whose mode grants its group or other users access, such as
`/usr/bin/cat`, and, on Linux and macOS, a named file that another user owns and every user can read, such as a
certificate file that `root` owns with mode `0644`. Every user can read a file when its mode grants other users read
access and every folder above it lets other users enter it. Every file that such an argument names must pass the same
mode check, unless the command runs it as a program or script. On Linux and macOS, a named file that another user owns
passes this check whatever its mode grants; unless every user can read it, the sessions cannot, and a symbolic link is
still refused. On Windows the check reads a file's access list, whoever owns the file, so it refuses a file that other
users may use, and its refusal names the same ways out as for the `apiKeyHelper` command above. Codex's `unelevated`
Windows sandbox cannot deny reads, as Codex says, so CAT gives its sessions no denied reads there (see
[Sandboxes on native Windows](#sandboxes-on-native-windows)).

Before it starts the session, and with status 2, `codex-runner` refuses a source home that holds no login that CAT can
serve, with a message that names the files that it read, the keyring item and the variables; a `model_provider` without
its table; a `gateway_oauth` sign-in without `credential_export`; an `env_key` or `env_http_headers` entry that names a
variable that the runner's environment does not set; secret headers without the provider's `base_url`, or with
`requires_openai_auth`; a `cli_auth_credentials_store` that names no store that CAT reads; a `forced_login_method` that
the source's login does not match; a secret file that fails the mode check; and a token command or `credential_export`
command that fails a check above. It also refuses a login that the login
service serves when the runner was not started by a request server, got no service from its request server, or cannot
reach the service, and a keyring login that your top-level session cannot reach, naming the keyring store and the
reason: start the top-level session with that access, set `cli_auth_credentials_store = "file"` in the source home and
sign in again, or name another source home with `--home`. Its message never quotes a secret. The session's
`session.json`, its receipt and each response record the source home, the names of the parts that CAT read, such as
`.codex/auth.json` or `keyring:Codex Auth`, never their values.

### The request server

A harness sandboxes its session's commands, and a sandboxed session cannot start a new session inside another sandbox.
Outside a nested session, a session therefore asks CAT's request server, `request-server` beside the launchers in the
plugin's `bin` folder, to start the new session. The request server runs outside the session's sandbox, and the install
lets it by adding the entries above. The entry matches only the request server's absolute path alone, with nothing in
front of it, such as a variable assignment or `env`, no arguments, and no pipe or redirection. The prompt optimizer's
trials go through the request server the same way.

Because a shell that runs the request server loads the shell startup files first, the install also keeps the session's
commands from writing them in your home folder (`.bashrc`, `.bash_profile`, `.bash_login`, `.bash_logout`, `.profile`,
`.zshrc`, `.zshenv`, `.zprofile` and `.zlogin`). A session that could write one could define a function under the name
of a wrapper word that the harness strips before it matches the request server, such as `nohup`, and the shell that
runs the next request-server command would load it and run the session's own code outside the sandbox. The install
protects `~/.cat/key_helper_programs.json`, the programs that you added for key helpers (see [Login](#login)), in the
same way: a session that could write it could add a program of its own choice, which would run outside the sandbox. In
Claude Code the protection is `sandbox.filesystem.denyWrite` and `permissions.deny` `Edit(//<file>)` entries. In Codex
it is `read` entries in the permissions profile that `default_permissions` selects, which the installer offers to create
when your configuration selects none (see Codex permission profile above); Codex without such a profile gets none.
`uninstall` removes what `install` added.

A runner launcher that a session runs stays inside the session's sandbox. It packs the launch as a request into the
session's CAT session directory, waits there for the request server's response, and writes the transcript, the receipt
and any kept run itself, so every file that the launch reads is one the session may read, and every file that it
writes is one the session may write. A runner launcher runs only from a Claude Code or Codex session: one that no
harness session runs, such as one that you run in a terminal or a script, refuses with status 2 and says to run it from
a Claude Code or Codex session.

The request server treats every request as the session's and checks it before it starts anything:

- It identifies the session from its harness process and the session or thread ID that the harness puts in the command's
	environment (`CLAUDE_CODE_SESSION_ID` in Claude Code, `CODEX_THREAD_ID` in Codex), finds the session's transcript by
	that ID in the harness's home, and takes the session's project folder from the working directory that the transcript
	names; a launch without `--project` uses that folder, not the command's working directory.
- It reads the session's sandbox policy from that harness's own settings and command line, never from the request,
	and whether that sandbox confines the command that asked from the command's probe file, as
	[Which sandbox a session gets](#which-sandbox-a-session-gets) describes; the value that a request carries only
	checks that file.
	Every path that the launch names for reading, such as the project, the input or the `--extra-permissions` file,
	must be one the session may read, and every path that it writes, such as the output, the conversation folder and the
	results folder, one the session may write.
- A launch whose project folder is your home folder or contains it exits with status 2 and starts nothing, and so does
	`--verify-artifact` with an artifact that the session may not read.
- A launch fails before the new session starts when the `--workspace` folder, or the new session's copy of the project,
	holds a `.git` entry at its top level, in any letter case. The copy leaves out the project's own `.git`, so for the
	copy this applies to other spellings, such as `.GIT`. CAT creates that session's Git repository itself, outside the
	sandbox of the session that asked, and Git run on a supplied `.git` could write to another repository or file.
- It removes the variables that make a program load other code, such as `LD_PRELOAD`, `LD_LIBRARY_PATH`, `DYLD_*`,
	`BASH_ENV` and the Java option variables.
- It starts the new session in the same type of sandbox as the session that asked for it, as
	[Which sandbox a session gets](#which-sandbox-a-session-gets) describes: inside that harness's own sandbox, so that
	the new session can read, write and reach no more than the session that asked for it, when the session that asked
	has a sandbox, and without one when it has none. It stops the new session's processes when the new session ends, or
	when the session that it serves ends.
- A launch that names an option that only CAT itself passes, such as `--policy-bound` or
	`--child-needs`, exits with status 2 and starts nothing. A launcher always runs its
	own CAT artifact and the `claude` or `codex` command that your `PATH` finds: a launch that names `--artifact` exits
	with status 2 and starts nothing. A runner launcher or request server run by the harness whose plugin did not
	provide it starts nothing and names the plugin to use instead.
- It refuses, with status 2, a session that it cannot identify: one whose environment names no session or thread ID,
	whose transcript it finds nowhere or more than once, or whose transcript the session's commands could write. A
	Codex session on Codex's shared background server, which Codex uses unless it starts with `--no-daemon`, takes the
	latest sandbox policy that its rollout records, and is refused until it records one, so start the request server
	after such a session's first turn.
- It refuses a launch with `--harness-home` when the session's sandbox lets its commands change what the harness reads
	there. The folder's configuration decides the new session's sandbox and which commands it runs outside it, so a
	session that could change it would choose what runs outside its own sandbox. CAT refuses the folder when the commands
	may write it, a folder that contains it, or anything in it. The harness reads its configuration, permission rules,
	hooks, plugins, agents, skills, commands and server settings from files whose names differ by harness and version, so
	the check does not list them: it resolves every symbolic link anywhere in the folder and checks its target by the same
	rule, so a link into the session's project is refused too. It skips only the folders where the harness keeps its own
	history and logs, Claude Code's `projects` and Codex's `sessions`, `archived_sessions` and `log`, which hold no
	configuration. CAT also refuses the folder when the commands may write a folder above it, or above a link's target,
	even where the sandbox denies writes to the folder or the target itself, because the commands could move it away and
	create another in its place. When CAT cannot read all that the commands may write, it accepts only a folder and link
	targets that the harness keeps the commands from changing. It checks each policy that it has read for the session on
	its own, such as the one that it read first and the one that the settings give now, and refuses the folder when any
	one of them refuses it.
	The refusal has status 2, starts nothing and names a path; deny the session's commands writes to that path, then check
	that folder for changes, start a new session and launch again. A resumed session keeps the harness home that it
	started with, and its runner checks that folder by the same rule before it starts the harness. On Windows, when the
	requesting session or the new session is sandboxed, CAT also refuses a harness home that starts with two separators,
	as `\\server\share\home` does, or that a symbolic link leads to such a path, because a sandbox's rules do not cover a
	share or a device: name a harness home on a drive instead. A launch in which neither session has a sandbox has
	neither check. A runner that starts a session in a harness home refuses a folder whose own configuration widens the
	session past the runner's policy, and never writes into the folder.
	The folder's configuration can also name commands that run outside every sandbox: a key helper, Claude Code's
	`apiKeyHelper` or the token or `credential_export` command of the provider that the folder's Codex configuration
	selects, and Claude Code's other credential commands, `awsAuthRefresh`, `awsCredentialExport`, `gcpAuthRefresh`,
	`otelHeadersHelper`, `proxyAuthHelper` and `customHeadersHelper`. When the session that asks or the new session has a
	sandbox, CAT checks each of them as it checks a source home's `apiKeyHelper` or token command (see
	[Login](#login)), denies the new session the key files that it names, and also refuses the launch when the session
	that asks may not read one of them. `~/` in a Claude Code command names the harness home, and in a Codex token
	command your home folder. A Codex token command without a `cwd` runs in the harness home. When neither session has a
	sandbox, the folder's commands run as they are.
	When the session that asks or the new session has a sandbox, each of these commands finds programs through the
	runner's `PATH`, not through the session's `PATH`, which `--stub-directory` starts with a folder of stand-in
	programs. Codex starts the program that the runner's `PATH` leads to from the token command's name. On Linux and
	macOS, `env` sets that `PATH` for a Codex token command, so CAT refuses the launch when the runner's `PATH` leads to
	no `env`, when the session's commands can change `env`, or when the path of the command's program holds `=`. On
	Windows, a program of CAT's sets the `PATH`, and CAT refuses a batch-file token command with an argument that holds
	any of `% " & | < > ^`, because `cmd.exe` reads a batch file's command line again.
- It refuses a Claude Code `--harness-home` folder that has CAT installed, whether or not a session has a sandbox: the
	folder's plugin install records name CAT, or its `settings.json` holds the `permissions.deny` `Edit` entry for
	`~/.cat/nested`. That entry keeps Claude Code's file tools from writing under `~/.cat/nested`, and CAT writes nothing
	in a harness home, so it cannot leave the entry out of the new session's settings. The launch starts nothing. It also
	fails when CAT cannot read the folder's install records or settings. Give a harness home without CAT, or none.
- It refuses, with status 2, a launch with a plugin, such as a prompt optimizer's trial, when the session's sandbox lets
	its commands change the plugin's original files. The new session runs the plugin's hooks outside the sandbox of the
	session that asks, so a session that could change them would choose what runs there. A plugin's original files are in
	the folder that the launch names, or, when that folder is a copy that the prompt optimizer made of a plugin, in the
	folder that it copied. CAT checks that folder by the same rule as a harness home, and also refuses one that holds
	anything that the session may not read. On Windows, CAT refuses a sandboxed session a plugin folder on a share or a
	device: copy the plugin to a folder on a drive. The new session loads the plugin from those original files, so CAT also
	refuses the launch when they differ from the copy that the request carries: copy the plugin again, such as by running
	`start` again for an optimizer run, then launch again. A sandboxed session cannot run a prompt optimizer's trials of
	a plugin that your project builds. Those trials load a copy that CAT builds from the plugin and the candidate being
	tried, in the optimizer run's storage, which the session's commands write. CAT refuses that launch and names the
	plugin: run the optimization from a session without a sandbox. A launch that names the folder where your project
	builds a plugin is also refused when the session may write that folder, which is usual for a build folder: launch the
	installed plugin instead, or deny the session's commands writes to the path that the refusal names, then check the
	plugin for changes, start a new session and launch again. A resumed session keeps the plugins that it started with,
	and its runner checks their folders again before it starts the harness. The request server and the runner that serves
	a session that it started apply these rules alike. A session without a sandbox has no such check.
	The check covers the folders of the original files only. The new session runs the plugin from a copy that CAT installs
	from them in the new session's home folder, which CAT keeps where the asking session's commands may be able to write,
	such as under the project's `.cat/sessions` folder, and CAT does not check that copy. A session that can write it can
	change it while the new session runs or before that session is resumed, and so still choose what the hooks run. CAT
	infers this from where it installs the copy; it has not been tried.
- It refuses, with status 2, a Claude Code session that a session with a sandbox asks for when the new session's
	project files are not the asking session's, or are files that the asking session's commands can write. Claude Code's
	settings, MCP configuration, skills, agents, commands and hooks can make a session run programs outside its sandbox,
	and the asking session chooses the new session's project. The refusal names the path and says what to do. A session
	without a sandbox has no such check.
	- The new session's `.claude/settings.json`, `.claude/settings.local.json`, `.mcp.json` and every file under
		`.claude/skills`, `.claude/agents`, `.claude/commands` and `.claude/hooks` must be identical to the asking session's
		project's. A file that only one of the two projects holds differs. A new session that you resume keeps the project
		copy of its earlier turns, so after a refusal request a new session.
	- A file that is identical in both sessions is refused too when the asking session's commands can change or replace
		the asking session's file: write the file, a symbolic link on the way to it, or any folder above either. A folder
		that they can write lets them move the next folder or file on the path away and put another one in its place, even
		where the sandbox denies writes to that folder or file. A symbolic link among the compared files of the asking
		session's project is refused in the same cases, wherever it leads. On Windows, a file of the asking session's
		project on a share or a device is refused too. When CAT cannot tell all that the asking
		session's commands may write, it counts them as able to write every folder. So a sandbox that lets its commands
		write the project folder has each of these files of that project refused, and protecting a file alone does not
		change that: from Claude Code 2.1.337, Claude Code's sandbox keeps its commands from writing these files in the
		project folder, but not the folders above them, and not at all while `sandbox.filesystem.disabled` is set. When CAT
		knows a folder that the commands can write, the refusal names the file and that folder: keep the commands from
		writing the file and every folder above it, remove the file from both projects, or request the session from a
		session without a sandbox. When CAT cannot tell all that the commands may write, the refusal names no such folder,
		and protecting one does not help: start the asking session, and each session with a sandbox above it, with sandbox
		settings and options that CAT knows, remove the file from both projects, or request the session from a session
		without a sandbox. The refusal of a symbolic link says to remove the link instead of the file.
	- CAT compares `.claude/settings.local.json` with the file that Claude Code reads for the asking session: the one in
		the root folder of the repository that holds its project, which for a linked Git worktree is the main checkout's.
		CAT compares with the project's own file instead when the repository's root folder holds no such file, and, as
		Claude Code does, on Windows, when the root folder is your home folder, and when you do not own the root folder or
		its `.git` or `.claude`. The asking session's commands must not be able to write the repository root's file, a
		symbolic link on the way to it, or a folder above either.
	- Claude Code also reads `.mcp.json` in every folder above a project. One above the new session's project and not
		above the asking session's must be a file with the content of the asking session's, or configure no server. One
		that exists above both projects is refused when the asking session's commands can change or replace it.
	- Claude Code also loads the skills and commands of a folder below a project, so each file under a
		`<folder>/.claude/skills` or `<folder>/.claude/commands` of the new session's project must be identical to the
		asking session's project's file at the same path. The asking session's project may hold more.
	- A file under `.claude/skills`, `.claude/agents` or `.claude/commands`, or a `.claude/settings.json` or
		`.claude/settings.local.json`, of a read-only folder that the new session adds must be identical to the asking
		session's project's file at the same path.
	- A symbolic link among the compared files is refused, even if the contents match, when the asking session's commands
		or the new session's can write what it leads to, or a link on the way there. A path that an agent can write can
		change after CAT compares it. A link that leads to another compared file of the same project is excepted only from
		this check of what it leads to: a link of the asking session's project, and what it leads to, must still be out of
		reach of the asking session's commands, as above.
	- A link in the new session's project, or in a read-only folder that it adds, that leads outside that project or
		folder is refused when the asking session's commands can write what it leads to, anything below it, a folder above
		it or a link on the way. This holds for a link to a file, to a folder or to no file, even when no `.claude` folder is
		there: Claude Code loads skills and commands from the `.claude` folder of a folder that it works in, and the
		commands could add such a folder, or put one in place of a file, after CAT compares.

	The comparison does not cover every program that these files can run. A hook or an MCP server that identical
	settings name can run a script in the project, which CAT does not compare; the asking session's own hooks already
	run such scripts from a project that it can write. CAT does not check whether the asking session's commands can
	write the files of the new session's project, or of a read-only folder that it adds; commands that can write them can
	change them after CAT compares them. CAT also does not check for a `.mcp.json` that is absent above both projects
	when it compares, which commands that can write such a folder could create later.
- When CAT cannot read a session's sandbox policy safely, such as a settings file that cannot be parsed, a settings
	file that the session's sandbox lets its commands write, or a harness option that CAT does not know, it starts
	nothing and says what failed and how to fix it. Fix it, then start a new session.
- When the sandbox the session already has does not allow the few writes outside the session folder and the model host
	that the requested session needs, or the writes and hosts that `--extra-permissions` names, it starts nothing and
	lists each missing path and host and the entry that grants it. A path inside a path that the sandbox denies writing
	is reported as that denial, because allowing the folder would not help. Add the entries, then start a new session,
	because a running session keeps the policy it started with.

When the asking session has a sandbox, a symbolic link in a new session's project opens nothing that the asking
session may not read. The request server refuses a request for a new Claude Code session whose project holds such a
link. Any other such link, one of a new Codex session's project or one that no request carried, such as a link that a
session creates before you resume it, gets no permission to read or edit what it leads to, and the session starts or
resumes anyway. A link to a folder that holds a file that the asking session may not read keeps its permission, and that
file stays unreadable.

No link of a new session's project opens what the launch itself hides from that session, with or without a sandbox:
a login folder, a harness's login or configuration file, a file of the login that the session uses, such as a key file
that its token command reads, a copy of a secret, or the results folder with the runner's records, such as a link that
leads from the project to `control` in the session's own folder. The link gets no permission to read or edit what it
leads to, and the session starts anyway.

The launch's read denials are the paths that its `--deny-read` names and, when the asking session has a sandbox, the
paths that this sandbox denies it reading. Each one covers everything below it, and no permission that CAT adds undoes
it. The only exceptions are what lies in the session's own folder and what lies in a folder that CAT chose itself when
it started the session, such as the one with the responses to the session's requests or one with the results of earlier
sessions. Claude Code enforces the denials with or without a sandbox. A Codex session that has no sandbox is denied no
reading. Neither is one that runs under Codex's `unelevated` sandbox on native Windows, which cannot deny a read: CAT
does not enforce the paths that `--deny-read` names there, and refuses to start or resume such a session when the asking
session's sandbox denies it reading a path.

At the start of a session, a symbolic link cannot move an exception. When the session's own folder, or a folder that
CAT chose for it, leads elsewhere by the time the session starts than when CAT chose it, such as a folder of responses
that the requesting session replaced with a link into a denied folder, CAT does not start a session that has launch read
denials, and names the folder. A link that was already on the way to the folder, such as a linked home directory, keeps
working. A resume with launch read denials likewise starts only in the folder that the session was created in: CAT does
not resume it below a `claude` or `codex` folder of the results folder that has since been moved and replaced with a
link. This check covers only the start of the session: a requesting session that can write such a folder may replace
it with a link after the check, and whether the sandbox then follows that link is untested.

CAT keeps a requested session's files in a slot, a folder that the asking session can write. The runner that CAT starts
there refuses a symbolic link in place of the slot's `claude` or `codex` folder, with or without launch read denials,
because the asking session could plant one in an emptied slot and have the requested session write outside what the
asking session may write.

While a slot holds a symbolic link directly in its folder, such as in place of `claude` or `codex`, or holds one in
place of a session's folder or of that folder's `control`, or lies behind one in place of the slot's folder or of the
folder that holds the slots, CAT follows no such link and neither empties the slot nor gives it to a session, including
when the session that used the slot ends. CAT still ends the processes that the slot's manifests record, where it
reaches a manifest without following a link. A new session starts in another slot, and in no slot while the folder that
holds the slots is a link. A resume, a discard or a recovery of a retained session that such a slot holds is refused,
with the slot's folder and the link in the reason.

CAT's request server, which runs outside the asking session's sandbox and hands the requested session's results back to
it, takes only the folder that the slot's own session identifier names. It refuses a symbolic link, including one that
leads to nothing, in place of the folder that holds the slots, the slot's folder, its `claude` or `codex` folder, the
session's folder, or that folder's `control`, `artifacts`, `artifacts/session-transcripts` or `retained-turn` folder, so
that the asking session cannot have the server hand it another session's files. The request then ends with a response
that names the link and holds nothing from where the link leads.

The asking session can also write the folder of responses. The request server refuses a symbolic link in place of that
folder or of a request's response folder when it takes the request, before it starts the runner, when the runner ends,
before it copies the session's transcripts or retained turns, and after it hands on the results. It creates the folders
for the results, the session's transcripts and the turn copies itself, and refuses whatever already lies there. The copy
of the results and of the transcripts does the same for the folders and files below them. Before the server writes a
response, it replaces such a link with a folder, leaves what the link leads to unchanged, and reports in the response
that the request was refused or failed, with the link's path.

While the runner runs, it writes into the response folder by path, so a link that the asking session plants in place of
that folder during the run receives what the runner writes. Before the runner removes and copies the turn copies of a
completed turn, it refuses a link in place of their folder, of its `artifacts` folder, or of a folder that it replaces
there.

The runner creates `transcript.jsonl` itself and refuses whatever already lies there, including a link. The server
follows no link in place of that file when it appends to it, or in place of `receipt.json` when it reads it. Nor does
CAT follow a link in place of a harness's response that it copies into a nested session.

A check-then-use race remains while the slots and the responses lie where the asking session can write: it may put a
link or another folder in the place of a folder after CAT has checked it and before CAT has used it. This applies to the
folders of a response, to the slot's folder and to every folder below it, including all folders below the session's
folder. When the server moves the session's results into the response, a link planted below the session's folder can
also make the server remove the files that it reaches through the link from where they lie. When a folder is swapped for
a link while the server empties a slot, the emptying can delete folders outside the slot. After the server copies the
completed turns of a retained session into a response, it checks the slot's folders for links again and checks that the
session's folder is the one from before the copy, and it removes the copy if either check fails. The asking session can
read that copy in the response folder before the server removes it. These checks miss a folder that was swapped out and
back during the copy, and can miss a new folder that was created in the place of a deleted one. The server does not
check the slot's folders again after it copies the session's transcripts or results.

A sandboxed session writes its own session requests, so nothing in a request loosens a launch read denial. A path that a
requested launch names with `--deny-read`, such as a folder of held-out files, is a launch read denial of the requested
session.

- CAT refuses a launch, at its start and at a resume, whose `--deny-read` names all of the project or of the
	workspace, a folder that holds one of them, or the folder that one of them is a copy of. A denial that CAT adds
	itself, such as one of `--cat-deny-read`, does not refuse a launch.
- The new session's copies of its project and of its workspace hold nothing of a path inside them that the launch names
	with `--deny-read`, and so neither do the copy of the project as the session received it, which CAT keeps with the
	session's results, and the first commit of the Git repository that CAT creates for the project. The copies leave out
	CAT's own denials too. CAT matches a denied path both as written and by where its links lead when the launch starts,
	and copies no file through a link that replaced it during the copy. A requested session's project and workspace are
	copies that its request carries, so a denied path inside the original project or workspace also denies, and leaves
	out, the same path of that copy.
- A login file or key file that the launch names with `--deny-read` is left out like any other file. When the
	`apiKeyHelper` of a Claude Code session reads its key by a path relative to the project, CAT then refuses the launch,
	naming the file, because the helper could not read it. A login file that only CAT denies is copied or left out as
	[Login](#login) describes.
- A requested session receives each read denial of its requester's launch. A path that the requester's `--deny-read`
	names is a `--deny-read` path of the requested session. A login file or key file that only CAT denies the requester
	stays a denial that CAT adds: unlike a `--deny-read` path, it makes the requested session filter Git data only when
	it lies inside the requested session's project or workspace. The requested session cannot read such a file, its
	copies leave the file out, and CAT refuses the launch when its `apiKeyHelper` reads the file by a path relative to
	the project.
- CAT filters Git data when the launch names a path with `--deny-read`, wherever that path lies, also outside the
	project and workspace. It also filters when a denial that CAT adds itself covers a path inside the workspace, or a path
	inside the project that is in neither its session state folders (`.cat/sessions`, `.claude/sessions` and
	`.codex/sessions`) nor a results folder inside it. This includes the denial of a login file or key file that exists,
	also when the copies take the file, because a Git repository in one of their folders may have recorded it. For example,
	when the project holds your home folder and that folder is a Git repository of your dotfiles, the copies leave out its
	history. A denial of the project's or workspace's `.git`, or of a path inside it, is such a denial, although no copy
	takes that folder: a file elsewhere, such as a copy of one of its packs, can hold the same content. In any other
	launch the copies take a Git repository in one of their folders as it is.
- Git data can hold the content of a denied file, so when CAT filters, the copies leave out every `.git` in a folder of
	the project or of the workspace, whether it is a folder, a file or a link, the Git folder that a `.git` file or link
	names, and every bare repository, which is a folder that holds `HEAD`, `objects` and `refs`. The session then has the
	files of such a repository's folder without their history, also when that history holds nothing that the launch
	denies. CAT runs no Git on these repositories and changes nothing in them.
- Git can keep a repository's objects in another folder, which an `objects/info/alternates` file, a `commondir` file or
	a link names, and that folder can name a further one. When CAT filters Git data, the copies also leave out each folder
	inside them that such a name leads to, however many names lead there. They follow the names of the repositories that
	they leave out, and of the repository at the top of the project, of the workspace, or of the folder that one of them
	is a copy of. For example, when the project's `.git/objects/info/alternates` names the project's folder `store`, the
	copy has no `store`. CAT refuses such a launch when a file that names these folders is larger than 1,048,576 bytes,
	and names the file.
- A repository anywhere, also one outside the project and workspace, can keep its objects in a folder inside them, so no
	file that CAT reads need name that folder. When CAT filters Git data, the copies therefore also leave out each folder
	inside them that holds Git objects, whether or not any Git data names it. A folder holds Git objects when its `pack`
	folder holds a `.pack` or `.idx` file whose name starts with `pack-` or `loose-`, or when a folder in it that is named
	with two hexadecimal digits holds a file named with 38 or 62 hexadecimal digits. When the project or workspace is
	itself such a folder, the copies leave out that `pack` folder and those two-digit folders.
- A single file can hold Git objects in any folder, so the copies of such a launch also leave out, wherever it lies:
	- each file whose first 8 bytes are a Git pack header (`PACK`, then version 2 or 3 as a 4-byte big-endian number),
		whatever its name, such as a pack that you renamed to `backup/old.pack`, and each link that leads to such a file;
	- each file whose name ends in a hyphen, 40 or 64 hexadecimal digits, then `.pack` or `.idx`, such as
		`backup/old-pack-0123456789012345678901234567890123456789.pack`;
	- each file named `tmp_obj_` plus 6 characters, the temporary file in which Git writes a loose object;
	- each file named with exactly 38 or 62 hexadecimal digits, as Git names a loose object.

	CAT ignores case in these names. When a link has such a name, the copies also leave out what it leads to inside the
	project and workspace.
- CAT treats a Windows junction as a link. A copy that walked through a junction could reach a denied path, so when a
	launch denies reading a path, inside the project and workspace or not, CAT refuses the launch at a junction below a
	folder that it copies, and names the junction, unless the copies already leave the junction out. CAT refuses in the
	same way while it packs the folders of a session request that names a path with `--deny-read`.
- The copies still hold a hard link to a denied file, under its other name, and the history of the original repository
	outside the session stays readable where the sandbox allows the session to read it. CAT recognizes Git objects by
	their file names and, for a pack, by its first 8 bytes, and reads no further into a file. A copy can therefore hold
	the content of a denied file in another form, such as a Git bundle, an archive, or a loose object that was renamed,
	for example to `backup/object.bin`.
- When CAT filters no Git data, no `--deny-read` names a path, and no denial that CAT adds itself covers a path inside
	the project or workspace, outside the folders that the rule above excepts. The launch can still deny other paths, such
	as ones outside the project and workspace or in those folders, and the read denials of the asking session's sandbox do
	not make CAT filter. Git data in the copies can still hold the content of such a path, for example when someone
	committed a copy of that file to a repository in a folder of the project, or kept a backup of a `.git` folder in the
	project.
- A resume keeps the copies that the session's start made. CAT therefore refuses, before the session changes, a resume
	that denies a path that those copies may hold: a file, folder or link at that place in the session's project or in the
	copy of the project as the session received it, except in the `.git` of the session's project, which is the repository
	that CAT created for it, or Git data in either of them that the rules above leave out when CAT filters, such as the
	`.git` of a repository in one of their folders. They may also hold it when either of them has a file or folder at a
	place that Git data in the project or workspace names, at the time of the resume, as holding a repository's data. CAT
	does not search a project or workspace that no longer exists. When the session's start filtered no Git data and either
	copy holds such Git data, CAT also refuses a resume that names a path with `--deny-read`, also one outside the project
	and workspace, and a resume for which CAT itself denies a login file or key file inside the project or workspace,
	outside the folders that the rule above excepts. Such a refusal names the denied path and says to start a new session.

	A resume also keeps the repository that CAT created for the session's project, whose commits and indexes hold files
	that `git show` prints. CAT therefore refuses, before the session changes, a resume that denies a file that this
	repository holds. The denial can be a `--deny-read` of the file or of a folder above it, or CAT's own denial of a
	login file or key file. For example, when your settings name the project's `later.key` only at the resume and the
	start committed it, `git show HEAD:later.key` would print it. The refusal names the denied path and says to start a
	new session.

	CAT records what every launch of the session so far, its start and each resume, kept the session from reading. A
	resume searches the repository only for what it denies beyond that record: a denied file that some earlier launch
	could have read, wherever the file lies, also outside the project and workspace. A resume that denies nothing beyond
	the record is not searched. For example, the start denies `notes.txt`, a resume allows it and a later resume denies it
	again: the last resume searches for it, because the session could read it during the second launch. A folder that a launch denies does not cover what the launch still
	let the session read inside it, such as the session's own folder: when the start denies the folder that holds the
	session's folder and a resume's settings first name a key file that the session committed in its own project, the
	resume searches for that file.

	No launch denies every path at which nothing is yet. Codex's sandbox denies only files that exist, and for a Claude
	Code session CAT does not deny a login file that does not exist in a folder where Claude Code keeps a login. A resume
	treats such a path as newly denied once a file is there, so it searches for a login that someone first stored after
	the session started. The record covers nothing once a launch left the denied files readable, as an unsandboxed launch
	does, when the resume does not leave them readable, and when the record is missing or cannot be read.

	The search looks in these places, and ends at its first finding:
	- every commit that the repository's object store holds, whether or not a branch, another ref or a reflog entry
		reaches it, for a file at the place that a newly denied path has in the project, the workspace or the session's
		project;
	- the index of the repository and of each linked worktree that it records, for a staged file at such a place;
	- the whole object store, for the content that each newly denied file has at the time of the resume, under any name.
		A file that holds the same content for another reason, such as a one-line file that the project also commits
		elsewhere, therefore refuses the resume too.

	On macOS and Windows, a denied place also covers names that differ from it only in the case of ASCII letters. A file
	does not count when the session's start never copied it, or removed its copy from the session's project, whatever the
	session has since committed or staged at that place. In the session's project, a file at or below a place that the
	copy of the project or of the workspace left out counts only when the other copy put a file or folder at the file's
	own place. A copy that the start kept in the session's project counts, also when the first commit leaves it out.

	CAT also denies a session paths of its own, with `--cat-deny-read` or `--cat-folder-deny-read`. For example, the
	request server denies a requested session its responses folder, which holds copies of the asking session's files.
	When a resume keeps the session from reading such a path that some earlier launch did not, the search looks in the
	object store for the content of the files there, not for their places. It leaves out the session's own folder, what a
	launch let the session read, the folders that the project and the workspace were copied from, and the inputs of the
	resume request, which are the copies of the files that the asking session sent with it, such as a plugin. Content that
	the session was given does not count: content that is also in the copy of the project as the session received it, or
	in a file outside its own folder that a launch let it read.

	The read denials of the sandbox of the session that asks for the resume count too, as they stand at the time of the
	resume. CAT records them at the start and at each resume. When one keeps the session from reading a path that some
	earlier launch did not, CAT refuses the resume if the session's project, or the copy of it as the session received it,
	holds a file or link at a place that is newly denied, or Git data that may record one, or if a newly denied file
	exists, as the next paragraph describes. What that sandbox allows again inside such a denial does not count. For
	example, you add a read denial of the project's `notes.txt` to your settings after the session started, and the
	start committed that file: the resume is refused.

	Below a folder that this sandbox denies, CAT does not go by single names, so that the asking session cannot learn
	which files the folder holds by naming one with `--deny-read` or `--cat-deny-read`, or by writing one into the record.
	What the record says about a path below such a folder is not counted, unless the resume lets the session read that
	path. Where the record says that a launch let the session read a path below the folder, that launch counts as one that
	let the session read the folder, so the resume searches the whole folder. A path below the folder that
	`--cat-deny-read` or `--cat-folder-deny-read` names is searched as part of the folder. For example, an earlier launch
	let the session read `~/keys/note` and your settings now deny `~/keys`: the resume is refused if `~/keys` holds any
	file that the asking session may not read, whichever names you or that session give. A name below the folder that is a
	link leading outside it still counts as what it leads to.

	CAT never reads or hashes a file that the asking session's own sandbox does not let that session read. Otherwise the
	session could learn whether its guess of the file's content is right: it could name the file with `--cat-deny-read`,
	or remove it from the record of what earlier launches denied, put the guess in the repository, and see whether CAT
	refuses the resume. So when a resume would have to compare the content of such a file, CAT refuses it before it
	searches the repository, with the same message whatever the repository holds, unless the next paragraph applies. This
	holds for a file that `--deny-read`, `--cat-deny-read`, CAT's login denials or that sandbox names, also for an empty
	file. A file that the record lists as denied at every earlier launch is not read and does not refuse the resume, unless
	it lies below a folder that the asking session's sandbox denies and that some earlier launch did not deny. For
	example, you add a read denial of `~/notes.txt` to your settings after a sandboxed session started a nested session:
	when the first session asks to resume the nested one, CAT refuses, even if the nested session never held that content,
	and the way on is to start a new session. A nested session that asks for a resume can read its own folder, also where
	its settings deny a folder that holds it, such as `~/.cat/nested`. One that is confined to its own folder cannot read
	the folders of other requested sessions, so the refusal applies to their files too.

	A folder that CAT's `--cat-folder-deny-read` names, and that neither `--deny-read` nor `--cat-deny-read` names, is the
	exception: CAT neither reads nor compares what the asking session may not read in it, and does not refuse the resume
	for it. CAT passes that option itself and can name new folders at each resume, so a refusal would stop ordinary
	resumes. The cost is that CAT does not notice when the session's project repository already holds content of a file in
	such a folder. When `--cat-deny-read` names the folder too, or names a file in it, CAT refuses as the paragraph above
	describes. For a resume that no sandboxed session asks for, CAT reads every file that it has to compare.

	CAT refuses a resume that it searches when it cannot tell what the repository holds, names what failed, and says that
	the session can be resumed once that is repaired. The refusal names a denied path only as the launch or the settings
	name it, never an entry below a denied folder. This happens when:
	- a newly denied file, or one below a newly denied folder, cannot be read or hashed;
	- anything below the session project's `.git` folder cannot be read, or is a link, a Windows junction or a special
		file, such as a named pipe;
	- `.git` holds a `commondir` file, `objects/info/alternates`, a `shallow` file, `info/grafts` or a `modules` folder,
		with which Git reads files outside `.git` or can miss part of what the repository holds;
	- a `config` or `config.worktree` file of the repository or of a linked worktree is larger than 1 MiB, or holds an
		`include`, `includeIf` or `extensions` setting, none of which CAT writes;
	- the repository's configuration names more than 1,000 hooks or sets more than 1,000 filter entries;
	- the folder of a linked worktree has no `commondir` file that leads to this `.git`, or `.git` records more than 100
		worktrees;
	- an index of the repository or of a linked worktree is a sparse index, which has one entry for a whole folder, as
		`git sparse-checkout set --sparse-index` writes it, holds more than 10 million entries or more than 256 MiB of names,
		or is not a file that CAT can read as a Git index;
	- Git cannot read the history, an index or an object;
	- a commit or an index lists a path at a denied place with a `..` part, which would name a file outside the folder that
		holds it;
	- CAT cannot create the search's empty Git home below `.cat/search-homes` in your home directory, which keeps every
		Git configuration outside the repository from applying;
	- the search takes more than 5 minutes, or Git lists more than 10 million entries.

	A resume goes ahead when the copies do not hold the denied path and the search finds neither a file at its place nor
	its content. The search does not find:
	- content that no commit or index lists at a denied place whose file counts, when the file has since changed or no
		longer exists, or when Git stored the content with other bytes than the file has, such as with converted line
		endings;
	- content that a denied folder reaches only through a link to another folder, unless a commit or index lists it at a
		place below the denied folder;
	- what the session holds outside its repository, such as in its conversation.

	The search relies on records and on the copy of the project as the session received it, which the session's own
	folder holds. A requested session's folder lies in a slot that the asking session can write, so an asking session can
	change the records in `control` that name what the launches denied and the start left out, and with them what the
	search looks for. This limit stays while requested sessions' folders lie where a sandboxed asking session can write.
- A link in the new session's project that leads to a denied path, or to something inside one, gets no permission. A
	link to a folder that holds a denied path keeps its permission, and that path stays unreadable.
- Read-only evidence that is a denied path, or lies inside one, gets no permission, as with `--read-only-evidence` on a
	file and `--deny-read` on that file or its folder. A requested session reads a copy of its evidence, so where the
	original lies decides, also when the request names it through a symbolic link. The copy holds nothing that lies under
	a denied path, so evidence that is a folder holding a denied path is copied without it. CAT filters no Git data in
	evidence: unless a denial covers it, a `.git` inside an evidence folder is copied whole, and its history can hold the
	content of a denied file. A file or folder that the asking session's sandbox allows it to read inside a folder that it
	denies, such as one file of a denied folder, stays in the copy, unless a `--deny-read` of the request or of the asking
	session's launch covers it.
- CAT adds no write permission inside a denied path. It leaves out a dependency cache or a link target there, and it
	refuses a launch whose `--extra-permissions` file lets the session write there, naming both paths.
- A session that the new session requests is denied the same paths. The request server refuses such a request when it
	names a plugin folder, or is for a Claude Code session whose project holds a link, that leads to a denied path, into
	one or to a folder that holds one.

CAT also hides folders from a session for its own purposes, such as a results folder or the host project of a prompt
optimizer's trial. Those are not launch read denials: the session still reads the evidence that the launch names inside
them and the other files that it needs from them. Hiding a folder that way opens nothing below a launch read denial,
also when it names the denied folder, a folder inside it or a symbolic link to either.

The files and folders that CAT hides because they hold logins, configuration or session records are different. Evidence
that is one of them, or lies inside one, gets no permission, so the session cannot read it. For example, to let a
session read a file in Claude Code's `~/.claude/backups` folder, copy the file elsewhere and name the copy as evidence.

A resume of a session permits only the link targets that its first start permitted. A link that is added or pointed
elsewhere afterwards, such as one that the session creates, opens nothing more. The runner records those targets in the
`control` folder of the session's own folder, which a sandboxed session can neither read nor write.

A path that CAT keeps a Codex session from writing, such as one that the asking session may not write, stays unreadable
when it lies in a folder that the session may not read, unless it is evidence that the session still reads there, or
lies in a folder inside the denied one that the session writes, such as its home.

CAT applies these rules to a new session whose own folder lies under `~/.cat/nested`:

- A new Claude Code session does not take over the asking session's `permissions.deny` `Edit` entry for
	`~/.cat/nested`, which would keep it from writing its own folder.
- When the asking session has a sandbox, a new Claude Code session may read nothing under `~/.cat/nested` outside its
	own folder, and in that folder only what it works with, such as its project, its home, the responses to its requests,
	the evidence that its launch names and what its links lead to. It may not read the runner's records there, or the
	folder of the sessions that it requests, which holds their login keys. This holds whether it starts or resumes:
	- Its sandbox denies its commands each other file and folder that is there when it starts or resumes, and its `Read`
		deny rules also cover what is created there later. The folder of the sessions that it requests is denied as a
		whole, so that the denial covers the sessions that it requests later.
	- The sessions that it requests are bounded by the same denial of what is there when it starts or resumes.
	- CAT denies its commands writing the responses to its requests, also when a write that its launch names holds them.
	- What was probed, with Claude Code 2.1.358 on x86-64 Linux under WSL2 (kernel 6.18.58.1): two sessions that were
		started and not resumed, each allowed one session request that it did not make. One session's launch named no write,
		and the other's named a write that held `response-area`. Their commands listed `responses`, could not append to or
		delete its `limits.json`, create a file in it or rename it, and could not rename `response-area`. They could not read
		a file in a session folder of the same requester, or of another requester, that was created under `~/.cat/nested`
		after they started.
- When the asking session has a sandbox, a new Codex session may read nothing under `~/.cat/nested` except what it
	works with, such as its project, its home, the responses to its requests and what its links lead to. It may not read
	the runner's records in its own folder, or the folder of the sessions that it requests. This holds whether it starts
	or resumes:
	- Its sandbox denies `~/.cat/nested` as a whole, so that the denial covers what is created there later, except under
		Codex's `elevated` sandbox on native Windows. When `~/.cat/nested` or your home folder is a symbolic link, the
		sandbox denies the folder that the link leads to.
	- The responses to its requests are in `response-area/responses` in its own folder. CAT lets its commands read them
		and denies their writes. CAT refuses to start or continue the session when a symbolic link or a file lies in place
		of `response-area` or `responses`, and names it.
	- On Linux, its commands can also write the rest of `response-area`. CAT grants this because Codex's Linux sandbox
		shows a read-only folder inside a denied one only when that folder lies in a writable one. On other operating
		systems, CAT grants no write there.
	- What was probed, with Codex 0.180.0 on x86-64 Linux under WSL2 (kernel 6.18.58.1), in three sessions that were
		each started and resumed once:
		- one without `bwrap` on `PATH`, allowed one session request at its start and at its resume;
		- one started that way and resumed with `/usr/bin/bwrap` (bubblewrap 0.9.0) on `PATH`, allowed no request after
			the resume;
		- one without `bwrap` on `PATH`, allowed no session request.

		A session that was allowed a request at its start wrote a valid one, which CAT accepted, but no requested session
		ran, because the probe's plugin folder held no runner. After each start and resume, another session folder of the
		same requester and one of another requester were created under `~/.cat/nested`, with files standing for project
		files, a response and a login key. The session's commands read `responses`. They could not create, change, delete or
		rename files in it, rename it or rename `response-area`. From a nested user and mount namespace, they also could not
		create, delete or rename files in it, also after they tried to remount, unmount and bind mount it. They could not
		read the files in the two other session folders, directly or from such namespaces, or change those of the same
		requester, and no listing of `~/.cat/nested` showed anything but the folders that lead to the session's own.
	- On Linux without bubblewrap, the sandbox cannot show the session evidence inside a folder that it denies as a
		whole. CAT therefore refuses to start or continue a session there whose launch names evidence under
		`~/.cat/nested`. Install your distribution's `bubblewrap` package to run it.
	- Under Codex's `elevated` sandbox on native Windows, the session is denied only what is there when it starts or
		resumes, so it can read what is created there later. Codex's `unelevated` sandbox there denies no reading.
- When the asking session has a sandbox, for a new Claude Code or Codex session:
	- The request server refuses a request of the new session whose project links to something under `~/.cat/nested`
		outside the new session's own folder, or that names a plugin there, also in a folder that is created after the new
		session started.
	- A symbolic link of its project that leads under `~/.cat/nested` outside its own folder, or to a folder that holds
		`~/.cat/nested`, gets no permission to read or edit what it leads to. The session starts anyway.
- When the asking session has a sandbox, CAT refuses a new Claude Code or Codex session whose commands may write a
	folder that holds `~/.cat/nested`, such as your home folder, or a folder under it outside the new session's own
	folder, because they could then write other sessions' folders. A Codex session's writes include what its project's
	links lead to, when the asking session may write it. Name only writes outside `~/.cat/nested` that do not hold it,
	such as a folder beside `~/.cat`.

A session that a runner starts can start sessions of its own only when its run was given `--session-requests`, and
`--request-depth` bounds the levels below it. Without `--session-requests`, its launchers exit with status 2 and say
that the run lets it request no sessions. Such a session's launchers ask the runner that started it to start the new
session outside the session's sandbox.

The responses to such a session's requests are in `response-area/responses` in the session's own folder. When you
resume a session whose folder holds a `responses` folder directly in it, CAT moves that folder there. It does not
rewrite the paths that the responses hold, such as `transcript`, `receipt`, `session_transcripts` and `results_copy`,
so these still name the old folder. Read such a file at the same place under `response-area/responses`.

A sandboxed session's protection of these responses was probed only on x86-64 Linux under WSL2, not on native Linux or
native Windows. On macOS, it was not probed whether a sandboxed command can rename or replace `response-area`.

The request server refuses to serve when it finds that it runs inside the session's sandbox. It exits with status 2 and
a message that begins "CAT cannot start the request server:" and names each cause that it finds:

- A session that was already running when CAT was installed or updated has no exception for the request server. Start
	a new session; when Claude Code's user settings or Codex's rules folder hold no exception at all, install CAT again
	first.
- A command that does not match the exception, such as one that runs the request server by another path, behind a
	variable assignment or with arguments, stays sandboxed. Run the absolute path that the message names as a command
	of its own.
- Codex 0.160.0 runs a command that a rule allows outside its sandbox only when the session's filesystem permissions
	deny no reads ([openai/codex#38318](https://github.com/openai/codex/issues/38318), an open issue, last confirmed on 0.160.0). When the permissions profile
	denies any read, the message names the profile and each denied path and pattern. Remove those entries and start a
	new Codex session.
- A session of a CAT run, such as a trial, that runs the request server stays sandboxed: a run's Codex session always
	denies some reads, so Codex keeps the server inside the sandbox whatever rule allows it, and the run's thread keeps
	no rollout that could name them unless its caller keeps the session's transcripts. The message says that no request
	server serves a run's session. Such a session requests sessions through a runner launcher or `request-session`,
	which the nested session's runner serves when its caller passes `--session-requests`.

A Codex session whose sandbox has network access off cannot start runner sessions, because a session that it started
could not reach its model either. CAT then starts no session for it. On Linux, `codex-runner` needs bubblewrap
(`bwrap`) on `PATH` to start a session that reads earlier sessions' results, such as a prompt optimizer's judge: it
lets that session read those results while it hides the rest of the project.

### Which sandbox a session gets

Every session that CAT starts gets the same type of sandbox as the session that starts it, on Linux, macOS and native
Windows. Claude Code and Codex apply their sandbox to each command separately, so the sandbox that counts is the one
that confines the command that asks for the new session, and CAT tests it at that command instead of reading it from
the settings:

- Before it sends its request to the request server, each command that asks for a session, a runner launcher, a
	prompt optimizer command or the `sandbox-status` command, creates a file named by the request, holding a random
	value that the request also carries, in the session's probe folder: `plugins/data/cat-cat/sandbox-probes/<session>`
	in the configuration folder that the session's marker in `.cat/sessions/<session>` records, Claude Code's
	configuration folder or the Codex home of a Codex session. The marker lies in the project, which a sandboxed command
	may be able to write, so the request server reads the probe folder there only where the marker names, after links,
	the configuration folder that the server finds itself, and otherwise in its own, where a command that followed the
	marker created no file. Claude Code's sandbox denies that
	folder to every sandboxed command whatever its settings grant, and Codex's sandbox denies it unless the
	configuration grants the Codex home. The request server deletes the folder and creates it empty when it starts, and
	reads and deletes the one file that a request names when it takes the request, so concurrent requests never share a
	file; a session start removes the probe folders of ended sessions. The server reads the file without following a
	link and counts only a regular file that holds exactly the request's value.
- A file that holds the request's value shows that no sandbox confines the command, and the new session gets none. A
	missing file, or one that holds anything else, shows that the sandbox confines it, and the new session gets that
	harness's sandbox with the part of the policy that CAT reads from the current settings or configuration that it
	needs, whatever Claude Code's `sandbox.enabled` says. A request without a value, or with a value of another form,
	counts as one whose file is missing. A command cannot turn a sandboxed session into an unsandboxed one: a sandboxed
	command cannot create the file, and a request without the file or without a value gets a sandbox. Every check that
	the server makes for the request, of the new session's policy, of the targets of the links in the request's project
	and of the paths of a worktree operation, uses the reading that the probe selects, which the server takes before
	the first of them.
- On native Windows, where CAT cannot reproduce Claude Code's sandbox, a Claude Code command whose file is missing is
	refused a new session, and the message asks you to run Claude Code in WSL2, or the command without a sandbox; a
	command whose file is present gets a new session without a sandbox.
- The probe proves nothing where the policy that CAT reads for the session lets its commands write the probe folder,
	as when a Codex permission profile or `writable_roots` names the Codex home, or when Claude Code's managed
	`sandbox.enabledPlatforms` leaves the platform out. The settings then decide, as the next items describe, and so they
	do for the trials of Codex's prompt optimizer, whose launcher Codex runs outside its sandbox, so that a probe there
	would always write its file: their requests carry no value, and a Codex request whose file is missing gets
	what the session's configuration gives it.

The probe tests the command, not the session. A request from a command that Claude Code runs through
`dangerouslyDisableSandbox` or a matching `sandbox.excludedCommands` entry, or that Codex runs outside its sandbox after
you approve an escalation, gets a new session without a sandbox, while the session's other commands stay sandboxed. The
probe relies on Claude Code's sandbox denying its plugin folder under every setting, which CAT read from Claude Code
2.1.337's program and observed in one configuration; a later release must be checked again.

Where the settings decide:

- A Claude Code session has a sandbox when its settings enable `sandbox.enabled` and the managed
	`sandbox.enabledPlatforms` does not leave its platform out
	([Claude Code sandboxing](https://code.claude.com/docs/en/sandboxing)).
- A Codex session has a sandbox when its sandbox mode or permission profile confines its commands, and none under
	`danger-full-access` or `--dangerously-bypass-approvals-and-sandbox`. Each of Codex's Windows sandboxes counts as a
	sandbox (see [Sandboxes on native Windows](#sandboxes-on-native-windows)). On native Windows the configuration of a
	Codex session that CAT starts holds the `[windows] sandbox`, `[windows] allow_mxc` and `[features] prefer_mxc` that
	apply to the session that started it, from its configuration files, its profile and its `-c` overrides, so that Codex
	picks the new session's implementation from the same settings. Those settings decide whether the new session is
	denied what the asking session is denied reading. So when the asking session's sandbox denies it reading a path, or
	denied it one when the request server read it earlier, CAT refuses the request if the asking session's commands can
	change, or create, a configuration file or requirements file that it reads the settings from, or can move a folder
	above such a file, and names the file. This includes the `.codex/config.toml` of a trusted project, so a session that
	is denied a read and whose commands may write its trusted project folder gets no new Codex session. A session can
	also change which project files Codex reads: a `project_root_markers` entry, such as `.git`, that it creates in its
	working folder moves the project root down to that folder. CAT therefore also checks, for such a session, the
	`.codex/config.toml` of each folder at or above the working folder that Codex does not read but that is, or lies
	below, a folder that the configuration trusts. A folder whose own entry says `untrusted` is left out. CAT refuses the
	request if the commands can change or create such a file, or if the file sets one of these three settings and the
	configuration of the asking session does not set it to the same value. Remove the setting from the file, give it
	the value that this configuration sets, if it sets one, or remove what marks the folder below it as a project root.
	On the same conditions, CAT also
	refuses to run a hook in Codex's sandbox, such as a hook of a prompt optimizer trial. CAT never sets `mxc` itself.
	CAT refuses to start a Codex child session on
	native Windows when no layer sets `[windows] sandbox` and the requirements set neither `[windows] require_mxc` nor
	`allowed_sandbox_implementations`, and its message asks for `[windows] sandbox`. CAT's reason is that Codex then runs
	the session read-only and rejects every command; that is CAT's understanding of Codex, not a behaviour that CAT's
	checks verified.
- A session in the other harness gets that harness's sandbox when the session that starts it has one, and none when it
	has none. On native Windows CAT refuses to start a Claude Code session for a Codex session that has a sandbox,
	because it cannot keep the new session's commands within their parent's reach.

Within that type, the new session's policy is the part of its parent's policy that it needs. A session whose parent has
no sandbox runs without one: Claude Code with `sandbox.enabled` false and Bash allowed by a permission rule, because no
one can answer an approval prompt, and Codex with `danger-full-access`. Its commands run with your permissions, as its
parent's already do, and the limits that only a sandbox enforces do not hold for them: they can read the session's own
login copy and key file. Claude Code's permission rules still govern its file tools.

A Codex session on native Windows that runs in Codex's `unelevated` sandbox is the one other exception to those limits:
that sandbox cannot deny reads. CAT refuses to start or resume such a session, and to run a hook in that sandbox, when
the parent's sandbox denies reading a path. Otherwise it starts the session without denied reads, and the session's
commands could read its own login copies and key file, and every other file that CAT otherwise denies, as its parent's
commands can read your files (see [Sandboxes on native Windows](#sandboxes-on-native-windows)).

**Prompt optimization needs a sandbox.** Each trial runs in the same type of sandbox as the session that runs the prompt
optimizer, and the sandbox is what keeps a trial from reading the held-out test cases or changing files outside its
workspace. So, on every platform, `start` and every command that continues a campaign are refused, and change nothing,
when the session has no sandbox as [Which sandbox a session gets](#which-sandbox-a-session-gets) decides it, which for
Claude Code includes a command whose probe file shows that no sandbox confines it, when the session is a Claude Code
session on native Windows, or when the transcript of a Claude Code session holds Claude Code's report that its sandbox failed to start
(see [A Claude session whose sandbox does not start](#a-claude-session-whose-sandbox-does-not-start)). The request
server also refuses each trial that the prompt optimizer requests from a session without a sandbox. On Windows, run
prompt optimization from Claude Code inside WSL2 ([install WSL](https://learn.microsoft.com/windows/wsl/install)).
From Codex, CAT allows it under any of Codex's Windows sandboxes, but use `mxc` or `elevated`, because under
`unelevated` CAT gives a trial no denied reads, so its commands could read the held-out test cases, and CAT runs no
hook of a trial there when the asking session is denied reading a path. No Windows sandbox
has yet run a prompt optimizer trial in CAT's checks (see
[Sandboxes on native Windows](#sandboxes-on-native-windows)).

### Sandboxes on native Windows

Codex has three Windows sandboxes, `mxc`, `elevated` and `unelevated`, which `[windows] sandbox` selects
([Codex on Windows](https://learn.chatgpt.com/docs/windows/windows-sandbox)). CAT recommends `mxc`, because Codex recommends it
and in CAT's checks it kept connections to public addresses closed where `elevated` did not. It is not free of known
weaknesses: under `mxc` an existing hard link let a command read a file whose reading the policy denies, which
`elevated` refused. To use it, add this to Codex's `config.toml`:

```toml
[windows]
sandbox = "mxc"
```

It runs on Windows 11 24H2 build 26100.9278 or later and 25H2 build 26200.9278 or later
([MXC compatibility](https://learn.chatgpt.com/docs/windows/windows-sandbox#mxc-compatibility)); Microsoft's
[support table](https://github.com/microsoft/mxc/blob/main/docs/backends/process-container/os-version-support.md)
lists those Windows 11 releases and later ones, and no Windows Server release. Codex's documentation gives the command
that checks whether a machine runs it: `codex -c windows.sandbox=mxc sandbox --include-managed-config
--permission-profile :workspace -- cmd.exe /d /c echo MXC_OK`.

On native Windows, when the sandbox that Codex applies is not `mxc`, or CAT cannot tell which it is, the install's
message and the `sandbox-status` report recommend `mxc`, and CAT continues with the sandbox that
Codex applies. A session start recommends nothing. CAT reads the sandbox for that recommendation from the configuration
that Codex applies and does not probe the machine for it: the
requirements' `[windows] require_mxc`, which CAT's own code reads as `mxc` (Codex's Windows page names only
`prefer_mxc`, `allow_mxc` and `allowed_sandbox_implementations`, so CAT claims nothing more about what Codex does with
it); otherwise the last `[windows] sandbox` among the machine-wide
`config.toml`, your `config.toml`, the file of the profile that the session names
([profiles](https://learn.chatgpt.com/docs/config-file/config-advanced)) and the session's `-c` overrides, and Codex
puts the profile below the project's `.codex/config.toml` and the `-c` overrides, a layer that CAT does not read; native
Windows has no machine-wide managed configuration file to read. CAT cannot tell when any of them or the requirements
set `[windows] allow_mxc`, when one sets `[features] prefer_mxc`, when the requirements list
`allowed_sandbox_implementations`, or when it cannot read one, because Codex then chooses by rules that CAT does not model.

CAT counts each of the three as a sandbox and refuses none of them. When Codex refuses a session or a command under one,
CAT shows Codex's reason and changes no policy to suit it. Their known weaknesses come from CAT's own checks, on
GitHub-hosted runners with Codex 0.172.0 and no Codex credential: `mxc` on Windows 11 Enterprise 25H2 build 26200.9974
(ARM64), `elevated` and `unelevated` on Windows Server 2025 build 26100. CAT adds no protection of its own against them.

**`mxc`** runs commands in Microsoft's process isolation, at low integrity, without setup by an administrator: Codex's `mxc`
notes say that it "never invokes MXC's AppContainer dispatcher, edits host ACLs, creates sandbox users, runs setup, or
requests elevation"
([Codex's `mxc` notes](https://github.com/openai/codex/blob/rust-v0.172.0/codex-rs/mxc-sandbox/README.md)).

- A hard link that already exists in a folder that the session may write lets its commands write and read the file
	that the link names, even one outside the folders that they may write or one that they may not read. In CAT's checks
	`cmd`, PowerShell and `node` wrote a file outside the session's folders through such a link, and read and copied a
	file whose reading the policy denies. Codex accepts this limitation: "Hard-link names retain independent path
	permissions"
	([Codex's `mxc` notes](https://github.com/openai/codex/blob/rust-v0.172.0/codex-rs/mxc-sandbox/README.md)), because
	a hard link is another path to the same file
	([hard links](https://learn.microsoft.com/windows/win32/fileio/hard-links-and-junctions)). A command inside `mxc`
	could not create such a link: `mklink /H`, `fsutil hardlink create` and PowerShell's `New-Item -ItemType HardLink`
	were each refused with "Access is denied", for a file inside the session's folders, outside them and one that it may
	not read. So the gap needs a link that a process outside the sandbox made. Untested: creating a link with `node`'s
	`fs.linkSync` or a direct `CreateHardLinkW` call, and a link to a file in the folder that CAT protects for the
	session's requests.
- Name lookups reach real DNS servers. Under a policy whose network allowed only `127.0.0.1`, .NET and `node` resolved
	public names, because a lookup goes to Windows' DNS Client service
	([DNS queries](https://learn.microsoft.com/windows-server/networking/dns/queries-lookups)). CAT infers that the
	service runs outside the sandbox; what it observed is that the service answered the sandboxed commands' lookups.
	A direct DNS query, `nslookup`'s own UDP, timed out, and connections to public addresses were refused, as
	[Codex's `mxc` notes](https://github.com/openai/codex/blob/rust-v0.172.0/codex-rs/mxc-sandbox/README.md) say, and
	connections to loopback addresses worked, which those notes also allow.
- Listing a folder shows the names of the files in it that the commands may not read; their content stays unreadable.
- Reading a denied file through a file symlink, a junction or a directory symlink was refused, and so was writing
	outside the session's folders through a file symlink or a junction.
- Every observation above came from a command that `codex sandbox` ran under the profile of a session that CAT starts,
	or from `codex exec` against a stub model, not from a session that CAT started.
- Untested under `mxc`: a session that CAT starts, with its writes, reads, network and nested launches; `mxc` on x64 Windows, because all the evidence above
	comes from ARM64; CAT's launchers and Java runtime running inside it, and the request server, which runs outside
	the sandbox through the installer's rule; two sessions at once, a standard local user and the end
	of the harness; which sandbox Codex applies
	for each combination of the settings above, and whether CAT's reading names the same one; the other forms of writing
	outside the session's folders (`..`, a different letter case, an 8.3 short name, the `\\?\` form, an alternate data
	stream) and of reaching the paths that CAT protects; the network with access off; and the machine-wide configuration
	and requirements narrowing a session as on Linux; a turn against a real model host; and the Windows sign-in paths,
	Credential Manager and the ChatGPT login.

**`elevated`** runs commands as separate sandbox users that Codex creates in a setup that an administrator approves
([Codex on Windows](https://learn.chatgpt.com/docs/windows/windows-sandbox)). It starts each command
runner with `CreateProcessWithLogonW`
([Codex's source](https://github.com/openai/codex/blob/rust-v0.172.0/codex-rs/windows-sandbox-rs/src/elevated/runner_client.rs),
[`CreateProcessWithLogonW`](https://learn.microsoft.com/windows/win32/api/winbase/nf-winbase-createprocesswithlogonw)).

- A hard link in a folder that the session may write let `cmd`, PowerShell and `node` write the file outside that folder
	that it names. Reading a denied file through a hard link was refused. This was observed in a command that `codex
	sandbox` ran under the profile of a session that CAT starts, not in a session, and the host made the link; whether a
	command under `elevated` can create a hard link is untested.
- Under a policy whose network allowed only `127.0.0.1`, a name lookup, a connection to a public address and a
	connection to a loopback port all worked, for .NET and `node`, in a command that `codex sandbox` ran. Whether
	`codex sandbox` started Codex's managed network proxy there is not established.
- On the hosted runner, every command of a session that CAT started failed with `CreateProcessWithLogonW failed: 267`,
	Windows' "The directory name is invalid"
	([system error codes](https://learn.microsoft.com/windows/win32/debug/system-error-codes--0-499-)). In CAT's reproduction it happened only when
	the session that starts the new one has used a folder that holds the new session's folder, such as the project that
	holds `.cat\sessions\<uuid>\slots\<slot>`, and the new session's policy denies reading an ancestor of its working
	folder. Codex then gave its sandbox group `CodexSandboxUsers` an inheriting write permission on the first folder and
	an inheriting denial of reads on the ancestor. It skips its own write permission on the new session's project,
	because the inherited one counts, so the nearer inherited denial keeps the sandbox user out of the working folder
	that Codex passes to `CreateProcessWithLogonW`
	([Codex's source](https://github.com/openai/codex/blob/rust-v0.172.0/codex-rs/windows-sandbox-rs/src/acl.rs)).
	That the logon fails for this reason is CAT's inference, and no log names the cause. Whether the first failure, in
	the original run of a session that CAT started, had the same cause is not established: the access lists that run
	recorded had no denial on any folder of the slot chain, while the explanation above relies on an inherited denial
	on an ancestor. The case that started differed
	from the case that failed in one thing, an explicit allow entry for `CodexSandboxUsers` on the project folder, but
	its command ran in `C:\` rather than in its working folder. The commands also started without the first permission,
	without the denial of the ancestor, with only the entries beside the chain denied, and with the project outside the
	denied folder; some of those started in `C:\` as well, and others in their working folder. Linux and macOS do not
	start commands through `CreateProcessWithLogonW`, so CAT does not expect the failure there (not checked). Whether
	commands under `mxc` and `unelevated` fail this way is untested.

	CAT now denies only the entries beside the chain, the shape under which a hosted check that reproduced the
	session's folders with Codex alone started with its working folder intact. A session that CAT itself starts this way
	under `elevated` is untested. Under `elevated` it denies the results
	folder entry by entry instead of as one folder, so no ancestor of the session's working folder is denied. Each entry
	that Codex denies is one that exists when the session starts: Codex denies through the entries that exist, so a file
	that CAT created in the chain's folders later would be readable. CAT therefore writes the files that it replaces
	while a session runs, such as the nested session's manifest and turn checkpoint, in the nested session's `control`
	folder, which exists, and is denied, before the session starts. What the session's commands can and cannot read
	under `elevated` is then CAT's policy, untested in a session:

	- Denied: the other entries of the results folder, the harness folders and nested sessions beside the session's, the
		session's own `control`, `artifacts` and lock entries, and every file and folder that CAT denies elsewhere.
	- Readable: the session's own project and home, the read-only evidence that CAT grants it, and the names of the
		folders on the chain to its working folder, which the session can list. A file that something other than CAT
		creates directly in one of those folders after the session starts is readable too.
	- Not covered: a session started with a generated slot rather than a fixed slot, and a folder that the caller denies
		other than the results folder, keep the denial of the whole folder, and so can still fail with the error when the
		folder holds the working folder. The reading of denied files, the network and the nested launches of such a
		session's own commands are untested.

- Two sessions that ran their first `elevated` command at the same time failed in Codex's setup with
	`orchestrator_helper_incomplete`; a later pair collided the same way after a first session that ran alone in another
	Codex home, and later sessions in other Codex homes failed with logon failure 1326, Windows' "The user name or
	password is incorrect"
	([system error codes](https://learn.microsoft.com/windows/win32/debug/system-error-codes--1300-1699-)).
- Untested under `elevated`: whether a command can create a hard link; whether a fixed-slot session starts, and its writes,
	reads, network and nested launches; a standard local user, whose Codex setup needs elevation; the machine-wide configuration and requirements
	narrowing a session that CAT starts (they narrowed the session that started it); a turn against a real model host;
	and the Windows sign-in paths, Credential Manager and the ChatGPT login.

**`unelevated`** runs commands with a restricted token derived from your own user
([restricted tokens](https://learn.microsoft.com/windows/win32/secauthz/restricted-tokens)), and has weaker network
isolation than `elevated` ([Codex on Windows](https://learn.chatgpt.com/docs/windows/windows-sandbox)).

- It cannot deny reading a file, so Codex refuses a session or a command whose policy denies any read: "windows
	unelevated restricted-token sandbox cannot enforce deny-read restrictions directly; refusing to run unsandboxed"
	([Codex's test](https://github.com/openai/codex/blob/rust-v0.172.0/codex-rs/core/tests/windows_sandbox.rs)). So when
	the asking session's sandbox denies it reading a path, CAT refuses to start or resume a session that Codex would run
	under `unelevated`, also when nothing exists at the path. The refusal names a denied path: select `mxc` or `elevated`,
	or remove the asking session's read denials, then start the session again. CAT refuses in the same way, and with the
	same message, to run a hook in Codex's sandbox, such as a hook of a prompt optimizer trial. Otherwise CAT starts the
	session without
	any denied read, whether the launch names it with `--deny-read` or CAT adds it on every platform. Nothing keeps the
	session's commands from reading its own login copies and key file, the results folder and the session log, as the
	commands of the session that started it can read your files, and a prompt optimizer trial under `unelevated` could
	read the held-out test cases. This is CAT's inference, from Codex's
	statement that `unelevated` "doesn't support denied read paths" and from CAT giving it no denied reads; no read under
	`unelevated` has been observed, because no CAT child has started under it. A session that Codex runs in another
	implementation, one whose implementation CAT cannot tell, and every session off native Windows keep every denied
	read. CAT reads the implementation as it does for the recommendation of `mxc`, from the settings that the session
	takes from the session that started it, under the machine-wide configuration and requirements.
- Reads, writes, network and the nested launches of a session under `unelevated` are untested under CAT's policies, as are
	whether Codex starts such a session and runs its commands, the machine-wide configuration and requirements narrowing
	a session that CAT starts (they narrowed the session that started it), a turn against a real model host, the Windows sign-in paths, the end of the harness, and a standard local
	user, whose child session failed to start in CAT's check ("failed to initialize sqlite state runtime").

**No sandbox.** A Claude Code session whose settings turn `sandbox.enabled` off
([Claude Code sandboxing](https://code.claude.com/docs/en/sandboxing)) and that Claude Code runs without a sandbox, and a
Codex session under full access mode
(`danger-full-access`; Codex's page says "The agent runs without sandbox restrictions. This removes the filesystem and
network boundaries", [Codex sandboxing](https://learn.chatgpt.com/docs/sandboxing)) or under the
`--dangerously-bypass-approvals-and-sandbox` flag (alias `--yolo`; the table in
[Codex's approvals and security](https://learn.chatgpt.com/docs/agent-approvals-security) lists it as "No sandbox; no
approvals"), run their commands with your permissions, unconfined. The sessions that CAT
starts for them run without a sandbox too, as [Which sandbox a session gets](#which-sandbox-a-session-gets) describes,
and prompt optimization refuses to run there.

### A Claude session whose sandbox does not start

Claude Code confines a session's commands in a sandbox on Linux, WSL2 included, and on macOS. When that sandbox cannot
start, Claude Code reports the failure as the result of the session's first Bash call, and then runs every later command
without the sandbox, even though CAT's settings forbid unsandboxed commands. CAT therefore checks twice, and each check
runs once per session, never once per command.

**Before the session starts**, `claude-runner` refuses the launch with status 2 when a known cause would stop the
sandbox. It creates no session and makes no model call, and its message names the check, the value that it found and the
fix. On Linux it checks that:

- the temporary folder of the Claude process, which is `/tmp` because CAT passes the process no `TMPDIR`, or a `TMPDIR`
	that a project or managed settings file's `env` sets, has a path of at most 72 bytes, because the sandbox puts
	sockets in it and a Unix socket's path has a length limit;
- `bwrap`, or the file that a settings file's `sandbox.bwrapPath` names, is executable, and `socat` is in a directory of
	the Claude process's `PATH`;
- `bwrap --unshare-user --dev-bind / / true` succeeds, so that unprivileged user namespaces work; and
- the temporary folder is a directory in which CAT can create and remove a file.

On macOS it checks that `/usr/bin/sandbox-exec` exists and runs `/usr/bin/true` under `(version 1)(allow default)`, and
that the temporary folder's path has at most 68 bytes.

**While the session runs**, the runner reads the result of the session's first Bash call. When it is Claude Code's report
that its sandbox failed to start, the runner stops the Claude process at once and sends it no further input. The report
has one of two forms, whatever the reason. The runner's sessions require their sandbox, and Claude Code reports
`Sandbox is required but failed to initialize: <reason>. Restart to retry. Running it outside the sandbox
(dangerouslyDisableSandbox) is not allowed either.` A session that does not require it gets `Sandbox is enabled but
failed to initialize: <reason>. Sandboxing is disabled for the rest of this session; restart to retry.` The turn ends as
an infrastructure failure, never as a pass or a fail outcome. Its reason quotes the report and says whether a Bash
result followed it, which shows whether a command ran after the report. This covers causes that the checks before the
start cannot see, such as a sandbox that does not finish starting in time on a slow machine. Fix the cause and start a
new session.

**Known limitation.** The runner can read the report only once Claude Code has printed it. Bash calls that the model
issued in the same message as the call that receives the report could run outside the sandbox, with your permissions,
before the runner stops the session. This window opens only when the sandbox fails for a cause that the checks before the
start did not catch. In a measured run with the stop, none of the other calls ran: the stream ended after the report, and
no file outside the project was written. Without the stop, two other calls of the same message ran unsandboxed. Treat the
measurement as an observation, not a guarantee.

### Git inside a Codex runner session

The Codex runner gives each session an independent repository in its copied project. The session can stage, commit,
create branches and child worktrees, and merge. Child worktrees go inside the copied project. The repository's
`.git/config` and `.git/hooks` remain read-only, so per-command settings such as the commit identity go through Git's
`-c` command options. A `--deny-read` that names the copied project also keeps the session from reading this `.git`
folder. A retained project is session-produced evidence: treat its Git refs, objects, `info/` and worktree metadata as
untrusted when you run Git on it after the session ends.
