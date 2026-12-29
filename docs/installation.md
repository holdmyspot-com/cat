# Get started with CAT

Install CAT once for each harness you use (Claude Code or Codex), check it, and keep it current. Run every command in
your own terminal, or at a Claude Code prompt after `! `. An AI agent follows the
[agent instructions](agent-installation.md) instead.

## Requirements

- Claude Code 2.1.277 or later (earlier versions run a command chained after CAT's installer outside the sandbox), or
  Codex.
- Linux x64 or ARM64, macOS x64 or ARM64, or Windows x64 or ARM64.
  *Temporary:* while CAT's macOS builds are disabled (revisit in January 2027), a release publishes no macOS package,
  and its installer on macOS says so and changes nothing. Install CAT on Linux or Windows until macOS packages return.
  On Windows ARM64, CAT installs its native ARM64 package, whether your PowerShell runs natively or under x64 emulation.
- The harness's program on your `PATH`: check with `claude --version` or `codex --version`.
- Linux and macOS: `curl`, `tar`, and `sha256sum` or `shasum`. Windows: PowerShell 5.1 or later.
- On native Windows, CAT's runners start sessions in both harnesses, each in the same type of sandbox as the session
  that starts it. CAT cannot reproduce Claude Code's sandbox there, so the sessions that a Claude Code session starts
  there run without one, and only a command that Claude Code runs without its sandbox can start them: CAT tests each
  command that asks for a session with a file that Claude Code's sandbox keeps it from creating, and refuses a command
  that could not create it (see
  [Which sandbox a session gets](security-model.md#which-sandbox-a-session-gets)). A Codex session
  that runs in a sandbox cannot start Claude Code sessions there, because CAT cannot keep their commands within its
  reach, and prompt optimization, which needs a sandbox, runs from Claude Code inside WSL2 (install your harness and CAT
  there and follow the Linux steps). From Codex, CAT allows it under any of Codex's Windows sandboxes, but use `mxc` or `elevated`,
  because under `unelevated` CAT gives a trial no denied reads, so its commands could read the held-out test cases.
  No Windows sandbox has yet run a prompt optimizer trial in CAT's checks. Codex
  runs its sessions, and those that CAT starts for it, in the Windows sandbox that its configuration selects, or in none
  under full access mode, and CAT recommends `mxc`. CAT refuses to start a Codex session there when no layer sets
  `[windows] sandbox` and the requirements set neither `[windows] require_mxc` nor `allowed_sandbox_implementations`;
  its message asks you to set `[windows] sandbox`, because CAT understands that Codex would otherwise run the session
  read-only and reject every command. See
  [Sandboxes on native Windows](security-model.md#sandboxes-on-native-windows) for what each one leaves open.

## 1. Install

The command downloads only that release's plugin for your harness and platform, checks it against a SHA-256 digest that
the command contains, and installs it. The release is the one in the command's address. Before you run it, compare the
signing-key fingerprint in the release notes through a source you trust.

Linux and macOS:

```bash
curl -fsSL https://github.com/holdmyspot-com/cat/releases/download/v1.0/claude-installer.sh | sh
curl -fsSL https://github.com/holdmyspot-com/cat/releases/download/v1.0/codex-installer.sh | sh
```

Windows, in PowerShell:

```powershell
irm https://github.com/holdmyspot-com/cat/releases/download/v1.0/claude-installer.ps1 | iex
irm https://github.com/holdmyspot-com/cat/releases/download/v1.0/codex-installer.ps1 | iex
```

Run only the line for each harness you use. Each release has one installer script for each harness, so the script takes
no argument and installs only its own release. Git Bash on Windows also runs the `claude-installer.sh` command for
Claude Code, but Codex on Windows needs `codex-installer.ps1`. Each harness gets its own installation, which never changes the other's and may run a
different CAT release. You copy no settings: the installer adds the entries described in
[What the installer adds, and why](#what-the-installer-adds-and-why).

- If the install stops part-way, run the same command again.
- If it names a path it cannot write, run it outside your agent's sandbox.
- It refuses a release older than the CAT data that an earlier installation left, and names the release to install.

### Install into another harness home

By default CAT installs into `~/.claude` or `~/.codex`. To install elsewhere, put an assignment before `sh` (Linux and
macOS) or a statement first (PowerShell). The installation records its harness home, so later changes to these
variables do not redirect an update.

```bash
curl -fsSL https://github.com/holdmyspot-com/cat/releases/download/v1.0/claude-installer.sh | CLAUDE_CONFIG_DIR=/path/to/claude-home sh
curl -fsSL https://github.com/holdmyspot-com/cat/releases/download/v1.0/codex-installer.sh | CODEX_HOME=/path/to/codex-home sh
```

```powershell
$env:CODEX_HOME = 'C:\path\to\codex-home'
irm https://github.com/holdmyspot-com/cat/releases/download/v1.0/codex-installer.ps1 | iex
```

| Variable | What it changes | Default |
| --- | --- | --- |
| `CLAUDE_CONFIG_DIR` (Claude Code), `CODEX_HOME` (Codex) | The harness home, an existing absolute folder. It holds CAT's plugin folders, plugin data and permission entries. | `.claude` or `.codex` in your home folder |
| `HOME` (`USERPROFILE` on Windows) | Your home folder, an absolute path. It holds the default harness home and `~/.cat/locks`. | Your account's home folder |
| `TMPDIR` (the `.sh` scripts), `TEMP` (the `.ps1` scripts) | Where the script downloads and unpacks the plugin, and deletes it afterwards. `TEMP` must be set. | `/tmp` |

A variable that your terminal already exports applies to the command. On Windows, the `.ps1` scripts take the default harness
home from your user profile folder, so `USERPROFILE` moves `.cat\locks` but not the harness home; set `CLAUDE_CONFIG_DIR`
or `CODEX_HOME` for that.

### One environment per harness home

A harness home is installed for one environment at a time: your home folder (`HOME`, or the user profile on Windows)
and the other harness's home (`CLAUDE_CONFIG_DIR` or `CODEX_HOME`, otherwise the default folder under your home folder).
The entries that protect your shell startup files, your list of
[key helper programs](#programs-that-a-key-helper-may-run) and the other harness's CAT folders name those folders, so an
install from a terminal whose values differ from the sessions that already use the harness home would replace the
entries that those sessions need. The installer therefore records both values when it installs, updates or repairs, and
a later run whose values differ changes nothing and says `refused`. Its message names each recorded and current value
and gives two complete commands:

- To keep the recorded environment, run the same command from it, with the recorded values assigned in front of the
	launcher (`HOME=/home/u CODEX_HOME=/home/u/.codex ...` on Linux and macOS, `$env:USERPROFILE = '...'; ...`
	statements in PowerShell on Windows).
- To make the current environment the only one that uses this harness home, run the same command with
	`--switch-environment` before `install`. The install then replaces the entries, records the current environment and
	warns that sessions started with the earlier values are no longer protected.

Your agent reports both commands and runs the second only when you ask it to. `status` reports a differing environment
as inconsistent, with the same message. An installation that an earlier release made records no environment, so the
first run adopts the current one without a refusal. The entry command takes no argument, so when the refusal comes from
the entry command the commands name the release that it downloaded. The switch command runs the downloaded release's
installer. Whenever the installed version is not that release, including when no installer is installed, that installer
is not installed yet, so the refusal says to run the keep command first, which installs it, and the switch command
after it. The keep command then runs your installed version's installer, or, when none is installed, is the entry
command itself with the recorded values assigned.

## 2. Answer the Codex prompts (Codex only)

**Permission profile.** CAT's runners need Codex's sandbox to let commands write `~/.cat/locks`. What happens depends
on your `config.toml`:

| Your `config.toml` | What the installer does |
| --- | --- |
| Defines the permission profile that Codex uses | Adds `~/.cat/locks` to that profile without asking. Every other project that uses the profile can then write that folder too. |
| Uses a built-in profile (`:workspace` or `:read-only`) | Asks `Allow this change? [y/N]`. Answer `y`: it creates a CAT profile that extends yours, adds only write access to `~/.cat/locks`, and selects it. Uninstalling removes the profile and restores your selection. If you answer `n`, or it cannot ask, the install refuses. |
| Sets `sandbox_mode` to `workspace-write` or `read-only`, with no profile | Asks the same question. If you answer `n`, or it cannot ask, it installs anyway, adds `~/.cat/locks` to your writable folders, and leaves your shell startup files and `~/.cat/key_helper_programs.json` writable by sandboxed commands. |

When your agent ran the install, the refusal names the command that gives the permission: your agent asks you first,
and your harness then asks you to approve it.

**Hook trust.** Codex runs a plugin's hook only after you trust it. The first time you install CAT, Codex asks you to
review CAT's hooks; trust them, or CAT's runners and subagents lose those hooks. An update or repair keeps the trust
that you gave, even though the hooks' hashes change, and Codex asks you only about a hook that you did not trust or
that the update adds.

## 3. Restart the harness and check CAT

Start or restart Claude Code or Codex. Then either ask your agent "Which CAT version is active?", or run the
installer from a version folder. `status` reads the active version and changes nothing; add `--verbose` to also list
the entries that the install added.

In a home that a nested session's runner installed CAT into, such as a trial session of the prompt optimizer, there is
no installer policy. `status` there reports CAT's installed version as installed by the runner, which the installer
cannot update or repair, and does not contact the release source. `install` and `uninstall` there refuse for that
reason. A home with neither a policy nor the runner's marker still refuses every operation and tells you to run the CAT
entry command again.

Every installer command prints a report for you to read. Give `--json` as its last argument to get the result as one
line of JSON instead, as your agent's rules do.

Linux and macOS:

```bash
installer="$(ls -d "${CLAUDE_CONFIG_DIR:-$HOME/.claude}"/plugins/cat-marketplace/plugins/cat/*/bin/installer | head -n 1)"
"$installer" status --harness claude
```

```bash
installer="$(ls -d "${CODEX_HOME:-$HOME/.codex}"/plugins/cache/cat/cat/*/bin/installer | head -n 1)"
"$installer" status --harness codex
```

Windows, in PowerShell:

```powershell
$harnessHome = if ($env:CLAUDE_CONFIG_DIR) { $env:CLAUDE_CONFIG_DIR } else { "$HOME\.claude" }
$installer = (Get-ChildItem "$harnessHome\plugins\cat-marketplace\plugins\cat\*\bin\installer.ps1" | Select-Object -First 1).FullName
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $installer status --harness claude
```

```powershell
$harnessHome = if ($env:CODEX_HOME) { $env:CODEX_HOME } else { "$HOME\.codex" }
$installer = (Get-ChildItem "$harnessHome\plugins\cache\cat\cat\*\bin\installer.ps1" | Select-Object -First 1).FullName
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $installer status --harness codex
```

Each installer accepts only its own harness. Any version folder's installer reports the same active version.

## 4. Update or install another release

Ask your agent: "Update CAT" installs the latest release that your policy approves, "install CAT v1.1" installs the
release you name, and "Go back to CAT v1.0" installs that earlier release, unless CAT's data structures changed since
it. Each install goes into a new version folder; restart the harness afterwards.

Without an agent, use the `installer` variable from step 3 (on Windows, `powershell.exe -NoProfile -NonInteractive
-ExecutionPolicy Bypass -File $installer` in place of `"$installer"`):

```bash
"$installer" install --harness claude
"$installer" install --harness claude v1.1
```

The first command installs the latest release that your policy approves. The second installs release `v1.1`, which must
satisfy the policy. Your agent can install, update and check CAT without asking you, because those commands cannot name
a download source or change what the installation trusts. The [security model](security-model.md) lists what an agent
can and cannot do.

### Scripts that name a CAT version folder

A script or configuration file of your project can name a file inside CAT's version folder, which an update replaces.
After an update that your agent ran, or gave you the command for, the agent runs CAT's `repoint-cat-paths` command,
which points those paths at the new version and prints the files that it changed and the old paths that it left, with
the reason. If you updated while a session was open, quit and resume that session.

Without an agent, set the `installer` variable again as in step 3 after the update, then run the command that lies
beside the installer with your project's absolute folder. It repairs the paths into that harness's CAT folders.

Linux and macOS:

```bash
"$(dirname "$installer")/repoint-cat-paths" /path/to/project
```

Windows, in PowerShell:

```powershell
& (Join-Path (Split-Path $installer) 'repoint-cat-paths.cmd') 'C:\path\to\project'
```

## Uninstall

Run the uninstall in a terminal outside your harness, after you end every session of that harness. A session that is
running while its plugin is removed keeps using the removed files and fails on them, so no agent runs the uninstall
and the installer adds no entry that lets one run it. Ask your agent to "uninstall CAT" in the harness you use: it asks
whether to also delete CAT's plugin data, which is kept by default, and then gives you the exact command. Or use the `installer` variable from step 3 (on Windows,
`powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File $installer` in place of `"$installer"`):

```bash
"$installer" uninstall --harness claude
"$installer" uninstall --harness claude --delete-data
```

The first command keeps CAT's plugin data; the second deletes it. Uninstalling removes only this harness's CAT
installation:

- the entries that the install added (in Codex also the profile and the hook trust that an update carried forward);
- the plugin's registration;
- the plugin files, with every version folder, and the Codex custom agents that CAT owns;
- in Claude Code, the token that you saved with `claude-credential set` in `~/.cat/claude/.credentials.json`, whether or
  not you delete the plugin data, because it is a long-lived secret that nothing uses without CAT. The report names the
  file. A token that you saved for another home folder with `--home <dir>` stays; remove it with
  `claude-credential remove --home <dir>` before you uninstall. If `HOME` (`USERPROFILE` on Windows) is not set, the
  uninstall cannot find your home folder: it removes everything else, leaves the file, and its report tells you to
  delete `.cat/claude/.credentials.json` in your home folder yourself.

It never deletes unrelated settings, your own files, or your rules in `~/.cat/rules`. CAT's plugin data stays in
`plugins/data/cat-cat/` in the harness home unless you delete it. A file or folder that the uninstall would delete
and that is already gone does not stop it. If CAT's `policy.json` is missing, the installer removes the plugin files
and any applicable CAT credential file from your home. The report tells you how to remove the plugin registration
and any settings entries CAT added. If the uninstall stops, run it again. When the
harness program that the install recorded is gone, the harness may still list the plugin, and the installer tells you
the commands that remove it. To install CAT again, repeat [step 1](#1-install); it reuses the plugin data that you kept.

## What the installer adds, and why

The installer adds entries to your harness's settings so that CAT's agents can work inside the harness's sandbox
without asking you for each step. Uninstalling removes them.

### Claude Code

These go in `settings.json` in the harness home.

- **Run `install` and `status` of CAT's installer outside the sandbox, without asking.** The sandbox blocks the writes
  an install needs, and each command would prompt you. With this entry your agent can update and check CAT on its own.
  No entry names `uninstall`, which you run in a terminal outside the harness.
- **Run CAT's `request-server` outside the sandbox, without asking (Linux and macOS).** CAT's runners start Claude Code
  and Codex sessions for your agent. A sandboxed command cannot start another sandboxed session itself, so the request
  server does it for the command. Without it, runners cannot start sessions.
- **Let sandboxed commands write `~/.cat/locks`.** Each session that a runner starts takes a capacity lock in that
  folder. Without write access, the runner cannot start a session.
- **Keep sandboxed commands from writing the other harness's CAT installation.** Otherwise a session in one harness
  could change the CAT files that the other harness runs.
- **Keep sessions from writing your shell startup files, such as `~/.bashrc` and `~/.zshrc` (Linux and macOS).** Your
  shell reads them whenever it starts a command, including CAT's installer and request server, which run outside the
  sandbox. A session that could edit them could plant code that later runs outside the sandbox.
- **Keep sessions from writing `~/.cat/key_helper_programs.json`.** It lists the
  [programs that you let a key helper run](#programs-that-a-key-helper-may-run), and a key helper runs outside the
  sandbox. A session that could edit the file could add a program of its own choice.

### Codex

These go in `rules/cat-installer.rules` and `config.toml` in the harness home.

- **Run `install` and `status` of CAT's installer, and `request-server`, outside the sandbox without asking
  (`request-server` on Linux and macOS).** The reasons are the same as for Claude Code. No rule names `uninstall`, which
  you run in a terminal outside the harness.
- **Let sandboxed commands write `~/.cat/locks`**, through your permission profile or writable folders. The reason is
  the same as for Claude Code; [step 2](#2-answer-the-codex-prompts-codex-only) shows when the installer asks first.
- **Keep sandboxed commands from writing your shell startup files and `~/.cat/key_helper_programs.json`**, in the
  profile that the installer creates or extends. The reasons are the same as for Claude Code. Without a profile that
  CAT can extend, these files stay writable.
- **Keep sandboxed commands from writing Claude Code's CAT installation**, in the same profile. The reason is the same
  as for Claude Code. A Codex session whose sandbox can write it cannot start a Claude Code session, and the refusal
  says how to fix it.
- **Carry forward the trust that you gave CAT's hooks.** An update rewrites the hash of each hook that you trusted, so
  that Codex does not ask you again. It writes no trust for a hook that you did not trust, so a hook you do not trust
  does not run.

## Let sessions run CAT's runners

CAT's `claude-runner` and `codex-runner` start an isolated Claude Code or Codex session. They need no configuration,
but the session that starts them needs a credential, and a working sandbox only to run the prompt optimizer. For the
credential:

- A Claude session uses the Claude credential of your home folder: an `apiKeyHelper` or a token in the `env` of the
  `settings.json` of your Claude folder, the one that `CLAUDE_CONFIG_DIR` names when it is set, or else `.claude` in
  your home folder; or else the token in CAT's credential file, `.cat/claude/.credentials.json` in your home folder,
  which you save with `claude-credential set`. Sessions do not use your `/login` login. With a subscription and no
  gateway, run `claude setup-token` and save the token that it prints with `claude-credential set`, or save a token that
  your Claude account issued for sessions (it starts with `sk-ant-usr`) the same way. To bill another credential, such
  as an API key, have the agent name another home folder with `--home <dir>`, whose `.claude/settings.json` holds, for
  example, only an `apiKeyHelper`. CAT's credential file and a `settings.json` that holds a token must be readable by
  you alone, such as after `chmod go= <file>`. The session's commands cannot read those files, or a key file that the
  `apiKeyHelper` command names by an absolute path, a `~/` path or the relative path of an existing file, such as
  `api.key` in your project, not even in the copy of your project that a session works in. Such a key file must be
  readable by you alone too. A program or script that the command runs need not be, and on Linux and macOS neither need
  a file that another user owns, such as a certificate file that `root` owns. The session's commands can read such a
  file only when every user can, as with a system's certificate file. The runner refuses to start a session without such
  a credential. When the session that starts the runner or the new session has sandboxed commands, the runner refuses a
  helper that names, by a relative path, a file in a subfolder of your project, such as `keys/api.key`: move such a key
  outside the project and name it by its full path. "Login" in the [security model](security-model.md#login) gives the
  details.
- A Codex session uses the Codex login of your home folder, as your own Codex chooses it from your Codex folder, the one
  that `CODEX_HOME` names when it is set, or else `.codex` in your home folder: a ChatGPT sign-in or an API key in its
  `auth.json` or in the operating system's keyring, or the credential of the model provider that its `config.toml`
  selects, such as an `env_key` variable set in the environment that the agent runs in, an inline
  `experimental_bearer_token`, a token command, a `gateway_oauth` provider's `credential_export` command or header
  secrets. No session holds your login: a key goes into a key file that the session's commands cannot read, and every
  other login is served by the request server of your top-level session, which reads your sign-in without refreshing or
  changing it, so your own Codex keeps working on it. A login in the keyring is used only when your top-level session
  can reach the keyring itself; otherwise set `cli_auth_credentials_store = "file"` in your Codex `config.toml` and sign
  in again. To bill another credential, have the agent name another home folder with `--home <dir>`, and when the
  provider's `base_url` or `openai_base_url` names a gateway, tell the agent the kind of login that it bills, as for
  Claude. The `auth.json` that the login uses, and a `config.toml` that holds a secret, must be readable by you alone.
  The session's commands cannot read those files, or a key file that an argument of a token command names by an absolute
  path, a `~/` path or the relative path of an existing file, not even in the copy of your project that a session works
  in. Name a key file by its absolute path: Codex starts the command without a shell, so a program such as `cat` reads
  an argument `~/key` from a folder named `~`, not from your home folder. Such a key file must be readable by you alone
  too. A program or script that the command runs need not be, and on Linux and macOS neither need a file that another
  user owns, such as a certificate file that `root` owns. The session's commands can read such a file only when every
  user can, as with a system's certificate file. As for Claude, when the session that starts the runner or the new
  session has sandboxed commands, the runner refuses a token command that names, by a relative path, a file in a
  subfolder of your project. "Login" in the [security model](security-model.md#login) gives the details.
- A Codex session that a runner starts reaches its model, so Codex's sandbox needs network access on. On Linux,
  `codex-runner` also needs bubblewrap (`bwrap`) on your `PATH`.

### Programs that a key helper may run

A key helper is a command of yours that CAT's runners run to get a key or token: Claude Code's `apiKeyHelper`, or a
Codex provider's token command or `credential_export` command. It runs outside every sandbox. When the session that
starts a runner has sandboxed commands, the runner accepts the key helper only if its program is one of these:

- `cat`.
- `op` to read a value, as `op read ...` or `op item get ...`, without the options that write a file: `-o`,
  `--out-file`, `--file-mode`, `-f` and `--force`.
- `security` to read a password, as `security find-generic-password ...` or `security find-internet-password ...`.
- `secret-tool` to look up a secret, as `secret-tool lookup ...`.
- A script file that the command names by an absolute path (for Claude Code, also by a `~/` path) and that starts with
  `#!`, or on Windows a `.cmd` or `.bat` file. It passes with any arguments, also when it is named `op`, `security` or
  `secret-tool`. A script named like a program that runs other code, such as `npx`, `docker` or `python3`, does not
  count.
- A program that you added to `~/.cat/key_helper_programs.json`. Create the file if it does not exist. To add `git`:

  ```json
  {"format_version": 1, "programs": ["git"]}
  ```

  An added program passes even when it is a shell, an interpreter or a program that runs other commands. It runs outside
  the sandbox with whatever arguments your command gives it.

The words after `op`, `security` or `secret-tool` in these forms must be the program's first arguments. For example,
`op --account work read ...` is refused, unless you add `op`.

When the program is a symbolic link, the name of the file that it leads to must pass too. For example, when `python3`
links to `python3.12`, add both names. A session without sandboxed commands may use any program. Whatever the program,
the [security model](security-model.md#login) lists the other ways in which a key helper can be refused.

### Save a Claude token for sessions

When your Claude settings name no credential, such as with a subscription and no gateway, save a token in CAT's
credential file with the Claude Code plugin's `claude-credential` command. Run it in your own terminal: it refuses to
run inside a session that a runner started. Find it as the installer in step 3, then run `claude setup-token` and save
the token that it prints, or save an Anthropic API key or a token that your Claude account issued for sessions:

```bash
credential="$(ls -d "${CLAUDE_CONFIG_DIR:-$HOME/.claude}"/plugins/cat-marketplace/plugins/cat/*/bin/claude-credential | head -n 1)"
claude setup-token
"$credential" set
```

On Windows, in PowerShell:

```powershell
$harnessHome = if ($env:CLAUDE_CONFIG_DIR) { $env:CLAUDE_CONFIG_DIR } else { "$HOME\.claude" }
$credential = (Get-ChildItem "$harnessHome\plugins\cat-marketplace\plugins\cat\*\bin\claude-credential.cmd" | Select-Object -First 1).FullName
claude setup-token
& $credential set
```

Each form acts on `.cat/claude/.credentials.json` in your home folder, which `CLAUDE_CONFIG_DIR` does not move:

- `"$credential" set` asks for the token without showing what you paste, saves it in a file that only you can read,
  replacing an earlier token, and prints the file's path and whether it replaced one; it prints no class of login, for a
  token that starts with `sk-ant-usr` as for any other. It accepts an API key (it starts with `sk-ant-api`), a
  `claude setup-token` token (it starts with `sk-ant-oat`) or a token that your Claude account issued for sessions (it
  starts with `sk-ant-usr`), and refuses any other token. It never takes the token as an argument; from a script, pass
  it on standard input instead, as in `"$credential" set < token.txt`.
- `"$credential" status` reports whether a launch can use the file: `usable` with its path, `absent`, or `unusable`
  with what to fix, such as the permissions to clear. It changes nothing.
- `"$credential" remove` deletes the file, and `.cat/claude` when that leaves it empty.

Add `--home <dir>` to act on `<dir>/.cat/claude/.credentials.json` instead, the file that a launch with `--home <dir>`
reads; when a runner refuses a launch for want of a credential, its message gives this command with the folder to use.
Add `--json` to get the result as one line of JSON. `--home <dir>` and `--json` follow `set`, `status` or `remove` in
either order. The command exits with 0 when `set` saved the token, `status` found a usable file or `remove` left no
file; with 2 when it refused before changing anything, or when `status` found no usable file; and with 1 when a read or
write failed, which leaves the earlier file unchanged.

### Claude Code sandbox requirements

When the session that starts a runner has Claude Code's sandbox, every Claude Code session that the runner starts runs
inside it. CAT tests whether the sandbox confines the command that runs the runner, with a file that the command
creates in a folder that Claude Code's sandbox denies, so a command that Claude Code runs without its sandbox, such as
one through `dangerouslyDisableSandbox` or a matching `sandbox.excludedCommands` entry, starts sessions without one
(see [Which sandbox a session gets](security-model.md#which-sandbox-a-session-gets)). On native Windows, where CAT
cannot reproduce Claude Code's sandbox, no session that the runner starts runs in that sandbox, and a command that the
sandbox confines starts no session. macOS needs no setup. On Linux, install `bubblewrap` and `socat`:

```bash
sudo apt install bubblewrap socat
```

On Fedora and similar, use `sudo dnf install bubblewrap socat`.

On Ubuntu 24.04 and later, AppArmor keeps bubblewrap from creating the user namespaces that the sandbox needs. A
session that a runner starts then stops with "cannot start the session's sandbox" or "bubblewrap could not start its
sandbox". Save this AppArmor profile as `/etc/apparmor.d/bwrap` on Ubuntu 24.04, or as `/etc/apparmor.d/zz-bwrap` on
Ubuntu 26.04, where the file must sort after Ubuntu's own `bwrap-userns-restrict` profile, then reload AppArmor:

```bash
sudo tee /etc/apparmor.d/bwrap > /dev/null <<'EOF'
abi <abi/4.0>,
include <tunables/global>

profile bwrap /usr/bin/bwrap flags=(unconfined) {
  userns,
  include if exists <local/bwrap>
}
EOF
sudo systemctl reload apparmor
```
