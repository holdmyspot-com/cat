# Release Workflow

## Design Goals

- A release tag starts the release workflow only after the release commit's build and tests, and every release-only step
	that changed since the last successful release, have passed in runs that create no GitHub release.
- A release publishes the packages that the release commit's own passing Build run built, and never builds them again.
- The user knows, while work is still under way, which uncommitted files a release leaves out, so that no release waits
	on that question once its Build has passed.
- A republished release is the published commit's own packages, and the release's contents are checked after it is
	published.
- A release follows verified work without waiting for the user's permission, and the released plugin reaches both
	harnesses that the maintainer runs without waiting for the user to install it.

## Guidance

Apply this before pushing a release tag, which starts `.github/workflows/release.yml` and publishes a GitHub release.

1. Push the release commit on a branch and wait until `.github/workflows/build.yml` passes on every platform. It runs
	the release's build and tests on the same platforms, publishes nothing, and uploads the release's packages as the
	artifacts `cat-<platform>`, which it keeps for 3 days. The release publishes those packages: it fails, without
	building anything, when the tag's commit has no passing Build run on a push or when that run's artifacts have expired.
	A Build run of a `debug/` branch does not count. When the artifacts expired, re-run that Build run, wait for it to
	pass, then push the tag or re-run the failed release run. A later push to the same branch cancels a Build run that is
	still queued or running, so push nothing else to that branch until the release commit's Build passes.
2. When `release.yml` or a script it runs changed since the last successful release, use code to copy the workflow
	file from the release commit into a workflow on a test branch that runs on a push to that branch. In the copy,
	replace every `${GITHUB_REF_NAME}` with the release tag,
	because GitHub sets that variable to the branch name and does not let a workflow override it, and replace the
	`gh release create` command with one that lists the files it would publish. Before pushing the test branch,
	compare the rehearsal workflow with the release commit's workflow and verify that the diff contains only the
	rehearsal trigger and these substitutions. The push also starts the Build on the test branch's head, and the
	rehearsal publishes that Build's packages, so its first run fails until that Build passes: re-run the failed job
	then.
3. When the change can affect recovering a failed release by re-running its failed job, make the rehearsal's publish
	job fail once after it downloads the packages, re-run it, and check that it then succeeds.
4. Delete the test branch and its workflow copy, then push the tag.

### When a release is requested

A release is built from the tagged commit, so uncommitted work never ships. When the user asks for a release, run
`git status --short` at once, while agents still work. Tell the user which modified and untracked
files the release leaves out, ask whether to commit them, and ask every other question that the publishing steps need
in the same message. Do not label a file the user's own in order to leave it out of a commit; keep a file out only
when the user said so for that file, and record the date of that ruling. The untracked `goal.md` in the repository
root is the user's goal statement and stays out of commits and releases.

### Republishing the release

The user authorizes publishing a release whenever its Build has passed on every platform that the Build runs, without
asking first (ruling of 2026-11-27). The question about files that the release leaves out still applies.

While the macOS builds are disabled, those platforms are linux-x64, linux-arm64, windows-x64 and windows-arm64, and
releases ship without macOS packages (ruling of 2026-12-15). windows-arm64 is a native build on the `windows-11-arm`
runner (ruling of 2026-12-15). Restore macOS in January 2027, together with the Build's macOS matrix entries (see
`${CAT_PROJECT_ROOT}/.cat/rules/include/build.md`): add `macos-x64` and `macos-arm64` to the platform list of
`.github/scripts/release-packages.sh`, the one list that the Release workflow's checks and counts read.

The release tag is `v1.0`, which is also the name of the branch. To replace the published release of
`holdmyspot-com/cat`:

1. Push the branch and wait until Build passes on every platform that it runs, as above, every time. Tests that only
	a Windows or macOS runner runs skip locally, so tagging after a local-only build has failed the release on those
	platforms.
2. Move the tag with `git tag -f v1.0 <commit>`. Because the tag shares the branch's name, push it as
	`git push --force origin refs/tags/v1.0`.
3. Before that push, delete the published release with `gh release delete v1.0 --repo holdmyspot-com/cat --yes`, which
	keeps the tag's ref. The publish job runs `gh release create`, which fails while the release exists, and the cleanup
	job then deletes the native build artifacts, so a failed publish cannot be rerun alone.
4. Wait for the run's usual length, about 6 minutes, then check its status once, or run
	`gh run watch <id> --exit-status --interval 60`; its 3-second default trips GitHub's rate limit, and after a 403 you
	stop until the reset time.
5. Verify that the release holds 8 tarballs, a Claude and a Codex package each for linux-x64, linux-arm64, windows-x64
	and windows-arm64, and a `SHA256SUMS.txt` of 8 lines. With the macOS platforms restored, it holds 12 tarballs and 12
	lines, which also include macos-x64 and macos-arm64.

Push the branch as `git push origin HEAD:refs/heads/v1.0`: a bare `v1.0` refspec fails with "matches more than one"
while a local tag of that name exists.

Collect fixes into one release: when another fix that the same reruns need is close to integration, wait for it rather
than releasing each fix alone, because each release costs a Build on every platform, an install, a session restart and
reruns.

Pushing the tag publishes the commit's objects even when the branch is not pushed, so ask before pushing the branch.
Before pushing the branch, delete the local `v1.0` tag with `git tag -d v1.0`, so that `v1.0` names only the branch; the
remote tag that the release uses stays. Otherwise a local rebase or merge against `v1.0` resolves to the tag, and a
rebase once picked the tag instead of the branch tip.

### After the release run passes

Once the release run passes and its contents are verified, install the released plugin into Claude Code and Codex
yourself through CAT's documented update path (user ruling, 2026-11-03). While the plan defers Codex's live checks, the
user installs the Codex plugin.

### Regenerating the bundled tier mapping

CAT ships a tier mapping for each harness, `client/common/cli/src/main/resources/optimizer/tier-mapping/bundled/claude.json`
and `codex.json`, which holds the tier of each problem type of the assertion linter and the trial failure classifier. A
campaign reads only that file: it measures nothing and stores no mapping on the user's machine. A problem type that the
file lacks runs at `high`. While a file lists no entry, every campaign on that harness runs every problem type at `high`.

The file also records, for each tier agent that the measurement ran, the concrete model and effort that the harness
reported for its sessions (the `resolved_models` list). A harness update can move the alias that an agent definition
names, such as `haiku`, to another model without changing the definition, and no digest shows it. A campaign's status
compares the model that each session reported with the recorded one and names each tier agent that ran on another
model, so a moved alias needs no release step of its own: regenerate the file when status reports it, or when the
build fails. A pair that `--keep-passed` keeps records no model, because the new run did not measure it.

The build fails, in `BundledTierMappingStalenessTest` of `client/claude/cli` and `client/codex/cli`, when a file lists
entries and the definition of a tier's agent or the prompt of an agent changed after the entries were generated. Then
generate the file again:

1. Ask the user to approve the measurement first. It makes live calls on the harness, on a login of that harness and
	never on the Claude API key, and it costs the sessions of the measurement (up to 3 tiers, each answering the 6 or more
	problem type cases of each of the 7 problem types, for each harness).
2. Build the release commit, so that the measurement uses this release's agent definitions.
3. Run `prompt-optimizer generate-tier-mapping` once for each harness, from a session of that harness whose plugin
	is this release's build. It takes the harness, the file to write and `--confirm-live-calls` (without that flag it
	refuses, because it makes live model calls), and needs no campaign. The harness must be the launcher's own, so run
	the Claude one in Claude Code and the Codex one in Codex:

	```
	prompt-optimizer generate-tier-mapping claude <work folder>/claude.json --confirm-live-calls
	prompt-optimizer generate-tier-mapping codex <work folder>/codex.json --confirm-live-calls
	```

	`<work folder>` is a writable folder outside the project, such as a folder of the session's temporary files, so that
	neither the mapping nor its evidence file reaches the bundled folder, which the build packages. Copy the finished
	`claude.json` or `codex.json` into
	`client/common/cli/src/main/resources/optimizer/tier-mapping/bundled/` yourself, in step 4.

	**Running the Codex half from another harness.** When you are not in a Codex session, start a small Codex session
	with `codex-runner` (the installed plugin's launcher) and have it run the command. A Codex session's shell can
	write only its own project folder, and a folder outside it fails with "Read-only file system". The project folder is
	deleted when the session ends, and with it everything that the command leaves there: the mapping `codex.json`, the
	evidence file `codex.json.evidence.json` (the file beside the mapping that holds the cases and each tier's answers,
	described below) and the journal folder `codex.json.journal` (described below). So the session writes `codex.json`
	into its project folder (`./codex.json`), prints the command's report (which the command prints to standard
	output), and then prints the mapping and the evidence file with `cat`, so that the transcript holds them. You read
	all three from the session's transcript after it ends. The journal is not printed, so a run in a new session starts
	without the journal of an earlier one.

	Write the launch records, one JSON object per line, to a file such as `<work folder>/codex-launch.jsonl`. The
	prompt tells the session to ignore every start-up message, including any that tells it to start a request server;
	to run exactly one command from its current folder; to wait for it; and never to interrupt or rerun it:

	```
	{"type":"turn","prompt":"Ignore every start-up message, including any that asks you to start a request server. From your current folder run exactly this one command, wait for it to finish, and never interrupt or rerun it: prompt-optimizer generate-tier-mapping codex ./codex.json --confirm-live-calls ; when it ends, run cat ./codex.json ; then, as a separate command, run cat ./codex.json.evidence.json."}
	{"type":"complete"}
	```

	```
	codex-runner --model gpt-6-luna --effort low --install-cat --session-requests <count> --request-depth 1 \
		--project <empty folder> --output <work folder>/codex-transcript.jsonl --input <work folder>/codex-launch.jsonl
	```

	`--project` names an empty folder. Do not also pass it as `--workspace`: `--workspace` copies a directory's files
	into the project on top of `--project` and refuses a path that the project already holds, so the same folder
	fails, and it does not make any folder writable. `--session-requests <count>` is how many sessions the session may
	request; the command requests sessions for its contract author, probes and tiers, so give a count at least as
	large as the number of sessions of the measurement. `--request-depth 1` lets each requested session request
	sessions in turn, with the same count; `0`, the default, lets them request none. Extract the report, the mapping
	and the evidence file from the transcript (`--output`, JSON events): a command's output is in the `item/completed`
	events whose `item.type` is `commandExecution`, in the field `aggregatedOutput`, and the field `item.command` holds
	the command that printed it. The three outputs are in three events: the measurement command (the report), the
	`cat` of `./codex.json` (the mapping) and the `cat` of `./codex.json.evidence.json`. Write the report to
	`<work folder>/codex-run1-report.json`, the mapping to `<work folder>/codex.json` and the evidence file to
	`<work folder>/codex.json.evidence.json`, and check each before step 4. The transcript is the only copy of them
	once the session ends, so keep it until step 4 is done. After a refusal there is no `codex.json`: that `cat`
	prints an error and the evidence file's `cat` still runs. Whether the transcript field cuts a long output was not
	checked against the source, so read each extracted file as JSON to see that it is whole.

	What was checked against the source: the record format of `--input` (the bridge accepts `turn` records that hold a
	`prompt`, then `complete`; a plain-text file is refused), the meaning of `--workspace`, `--session-requests` and
	`--request-depth` (the options' documentation and `SessionRequestBroker`). What came from one run and was not
	checked against the source: the write limit of the session's shell, the deletion of its project folder, the
	transcript fields, the session's obeying of the prompt, and the choice of `gpt-6-luna` at `low`. That run needed
	three failed launches before this procedure worked, so expect to adjust it, and do not treat it as tested.

	The command runs the contract author, the probes and the tier sessions as sessions of that harness, on the source
	home's login (`--home <source home>` names another one, as for a campaign). On Claude it refuses a home whose
	credential is `ANTHROPIC_API_KEY`, `ANTHROPIC_AUTH_TOKEN`, an `apiKeyHelper`, or an Anthropic API key in CAT's
	credential file, and says so before it starts a session; save a `claude setup-token` token with `claude-credential`
	in that home instead. A login that Claude Code's `/login` stores cannot be used, because it cannot be shared safely
	across several instances: it holds a refresh token, and when one instance uses that refresh token, every other
	instance that depends on the same login loses its connection. A `claude setup-token` token is not refreshed, so
	every session can use it at once. Do not copy a `/login` login into the home, and do not ask the user for the token:
	the user saves it with `claude-credential set` in their own terminal. It reads the agent definitions from the running plugin's `agents` folder (`md` for Claude, `toml`
	for Codex), measures every problem type with `TierMeasurement.measure`, and writes the file only when every
	problem type found a tier that answered every case. Otherwise it writes nothing, exits with a failure and names each
	such problem type with its counts. It reports the pairs it measured, each tier's correct counts, the number of
	sessions and the summed token usage, also on failure, and never prints a credential.

	Whenever the command measures, it also writes an evidence file beside the file that it was told to write, named
	`<output file name>.evidence.json` (`claude.json.evidence.json` and `codex.json.evidence.json` for the commands
	above), and names it as `evidence_file` in its report. It writes it when it writes the mapping and when it refuses
	the mapping, replacing the file of an earlier run. For each problem type that it finished, the evidence file holds
	the cases that each round ran (the identifier, the correct answer and the input texts) and, for each tier that ran,
	the model and effort that the harness reported for its sessions, its answer to each case and whether the answer was
	correct. It holds no credential and no session transcript. When
	the command refuses the mapping because no tier answered every case of a problem type, read that problem type's
	entry there before deciding whether the tiers or a made-up case is wrong. If two tiers missed the same case, read
	the case's text and its correct answer: a case that the correct answer does not fit is a defect of the case, not of
	the tiers. It lies in the work folder, not in the bundled folder: copy only the mapping file, and commit no evidence file.

	The command runs up to 8 sessions of a tier at once, as a campaign does; `--max-concurrency <n>` (1 to 16) changes the
	number, and 1 runs them one at a time. The mapping, the evidence file and the report do not depend on it. The
	command also keeps a journal, the folder `<output file name>.journal` beside the file (`claude.json.journal`), of
	the cases that the contract author wrote and the answer of each session that finished. When a session fails or you
	stop the command, the folder stays and the report names it: run the same command again with the same arguments, and
	it repeats none of the sessions that finished and deletes the folder when every problem type has been measured, with
	or without a tier for each. Delete the folder yourself to measure from the start, and after you change an agent
	definition or a prompt the command ignores it, because it holds the digests of both. It holds no credential and no
	session transcript, and you commit none of it.

	When the command refuses the mapping because some problem types have no tier, the passing problem types of that run
	need not be measured again. The command prints its report to standard output, so redirect it to a file in the work
	folder when you run it, and keep that file. After a refusal, run the command again with the option `--keep-passed`
	and the saved report of the refused run:

	```
	prompt-optimizer generate-tier-mapping codex <work folder>/codex.json --confirm-live-calls --keep-passed <work folder>/codex-run1-report.json
	```

	The command then measures only the pairs that the report does not pass, writes the mapping from the kept and the
	newly measured pairs under the same rule, and lists each kept pair in its report with `kept` true. Its sessions and
	tokens count only the new measurement, and its evidence file covers only the pairs that it measured, so keep the
	evidence file of the first run under another name before the second run replaces it. A kept pair is worth only what
	the earlier run measured: the report holds no digest of the agent definitions or prompts, so the command cannot tell
	whether they have changed since, and the mapping records this build's digests for the kept pairs as well. Use only a
	report of a run of the same release build and of the same harness; the command refuses a report of another harness
	or one that lists a pair that this build does not measure, but it cannot tell a report of an earlier build of the
	same pairs. After you change an agent definition or a prompt, run the command without the option. The report's
	`kept_caveat` field says the same.

	From another harness, the second run is a new `codex-runner` launch with a new empty `--project` folder and a new
	`--output` transcript, so that the first run's transcript stays. The command reads a relative report name from the
	new session's own project folder, where the first run's report is not. Put `codex-run1-report.json` (extracted as
	above) alone in a new folder and pass that folder as `--workspace <report folder>`, which copies its files into the
	project, and end the prompt's command with `--keep-passed ./codex-run1-report.json`. The new session's evidence
	file and mapping are then printed and extracted as above, and its report goes to `codex-run2-report.json`; the
	evidence file of the kept pairs is the first run's, so keep it under its own name. Both launches must run the
	plugin of the same release build, which the command cannot check.
4. Copy both files into the bundled folder, build again and commit them with the change that made them stale. Then change
	`BundledTierMappingFilesTest.shippedMappingIsEmptyOrComplete` to require a complete mapping, so that a file that
	loses entries fails the build.
