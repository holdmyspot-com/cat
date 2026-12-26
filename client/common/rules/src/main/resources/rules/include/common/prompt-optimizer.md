# Prompt Optimizer

## Design Goals

- Let the user certify a prompt file through a campaign that the `prompt-optimizer` launcher owns,
	while the user keeps every decision: the contract, each pause and the final outcome.
- Relay the launcher's results in full, without adding statistics, estimates or verdicts of the agent's own, so that
	every claim the user sees is one that the launcher made and the user confirms and chooses only from text that the
	reply shows.
- Start a campaign only where each trial can run in a sandbox of its own, and otherwise show the launcher's reason and
	stop.
- Let a campaign continue after the session that drove it ends, without discarding it or starting another for the same
	target unless the user chooses.
- Start a new campaign with the user's choice of evaluation harnesses and continue an existing campaign with its
	recorded choice. If the user has yet to choose for a new campaign, ask and wait for their answer before starting it.
- After every launcher result, including one read after a pause or a refusal, continue the campaign without the
	user's answer only by the command that the result's `continuation` names, and otherwise ask the user, wait,
	report or point to the owning session as it says, so that no command runs because of a status, a summary or a
	result that the agent remembers.
- When the agent reads a campaign's state with `status`, the campaign advances only if the user asked to start,
	continue or resume it, or the agent's own background command for it just ended. A request for state or progress,
	a resumed session and a recovery after a context reset or a compaction show what the campaign permits and change
	nothing.

## Evaluation harnesses

For a request to start or continue optimization, identify the target prompt file first. If the user named a directory,
ask which prompt file to optimize and end the turn. For a new campaign, use the evaluation harnesses the user explicitly
selected. For an existing campaign, use its recorded selection.

If the user omitted the selection and the conversation leaves it unclear whether they are starting or continuing a
campaign, call `status <target>`. A result with `lifecycle` `active` or `cancelled` identifies a campaign that
can continue. Follow its `continuation` as the Workflow section describes. A result with
`lifecycle` `finished` or `closed`, a prompt certification history with a null `campaign`, or a refusal with
`reason` `no_campaign_or_certification_record` lets you proceed with the new campaign procedure. For any other
refusal or error, show its `message` and stop.

If a new campaign still needs a selection, ask which harnesses the prompt should support. Offer all three choices:
Codex only, Claude Code only, and both. If an input tool returns the user's explicit selection, use it. If the question
is pending, end the turn. If an input tool is unavailable or its call fails, ask in your reply and end the turn.
Proceed to request-server setup and `start` only after receiving the user's choice.

## Supported environments

Prompt optimization needs a sandbox, in both harnesses and on every platform: each trial runs in the same type of
sandbox as this session, so that it cannot read the held-out test cases or change files outside its workspace. When
this session runs its commands without a sandbox, when Claude Code runs the launcher's command outside its sandbox,
when its Claude Code sandbox failed to start, or when it is a Claude Code session on native Windows, where CAT cannot
reproduce Claude Code's sandbox, the launcher refuses `start` and every command that continues a campaign, and changes nothing. There, run step 1's `start` as usual,
show its `message` to the user, which names the cause and the fix, and stop. Do not start a campaign any other way.

Trials also need CAT's request server, `bin/request-server` beside the launcher, which starts every trial's session
outside this session's sandbox, inside that harness's own sandbox. After settling the evaluation harnesses and before
step 1's `start`, start the server once by its absolute path as a separate command with no arguments, using the shell
tool's own background mode; in Codex, start it directly rather than through `run-part`. It serves this session until the
session ends. When a result says no request server serves this session, start it that way and run the command again.
When the request server exits with status `2` because this session is a nested session that a CAT runner started, skip
the request server: that runner starts the sessions that this session requests. Continue with step 1. When it exits with
status `2` for any other reason than another request server already serving this session, or a result shows a reason
that contains "CAT cannot start the session:", show that reason to the user, which says what to do, such as starting a
new session, and stop. Do not change sandbox settings yourself and do not start trials any other way. When the user
continues in a new session, continue the campaign as the end of this procedure describes for a session that is gone.

## Workflow

The launcher is `${CAT_PLUGIN_ROOT}/bin/prompt-optimizer`; run it by its absolute path. Use the shell tool's own
background mode with `--background`, accepted only by `start`, `continue`, `request-changes` and `decide`, when it can
keep a command running after your turn ends, never shell `&` or `nohup`. Otherwise, and for every other command such as
`approve`, use the foreground with a tool timeout of 600000 milliseconds. On the exit notice call `status` and follow
its `continuation`.

Each command prints one JSON object. Exit code 0 means its `status`
is the campaign's state. Exit code 1 or 2 means a refusal, an error or invalid input; show its `message` to the user.
When that result holds `current`, `current` is the campaign's decision now: follow it as the latest result, as the
next paragraph describes. `current` holds the `continuation` and the fields that it names, without the campaign's
`summary`: where a step tells you to show the `summary`, run `status <campaign>`, which changes nothing, show the
`summary` of its result and take nothing else from that result. A refusal for any other reason, such as a request
server that does not run, holds no `current`, because the campaign is still as the latest result described it:
stop, unless this procedure explicitly says how to continue after that result.

Every result with exit code 0 holds a `continuation`, which the launcher derives from the campaign's stored state
and from the session that asks. After every command, do what the latest result's `continuation` says. Never choose
the next command from `status`, `summary`, `message` or a result that you remember, and never repeat a command
because an earlier result named it. Show the user each field that `continuation.show` names, in that order, as the
step for its `operation` says, then act on the `operation`:

- `"run"`: run `continuation.command` with exactly its arguments, in the execution mode below, and ask the user
	nothing first, unless the `continuation` is informational, which the paragraph after this list covers. In
	background mode, append `--background` and nothing else. Step 3 describes these runs.
- `"ask"` with `decision` `"contract_confirmation"` or `"contract_feedback"`: follow step 2.
- `"ask"` with `decision` `"choice"` or `"direction"`: follow step 4.
- `"wait"`: follow step 5.
- `"resume_owner"`: another session owns the campaign. Show the named fields, which say how to resume that
	session, and stop. Run no command that advances or changes the campaign from this session.
- `"report"`: follow step 6.

A `continuation` whose `informational` is `true` comes from `status`, which only reads the campaign: it says what
the campaign's stored state permits and is not an instruction to advance the campaign. Show the fields that it names
and act on `"ask"`, `"wait"`, `"resume_owner"` and `"report"` as above. Run the command of an informational `"run"`
only in two cases: the user asked to start, continue or resume the campaign, in the request that made you call
`status` or in a message after its result; or you called `status` on the exit notice of a background command that
you started for the campaign. In every other case, such as a request for the campaign's state or progress, a resumed
session, or a recovery after a context reset or a compaction, show the named fields, tell the user that the campaign
continues when they ask, and stop: do not run `continuation.command`.

For requests about an existing campaign, use the status, stop or acceptance procedure below as the request
requires. Do not start another campaign to answer such a request.

To show the user a launcher field, or the file that a field names, means to put its text in your reply verbatim,
however long it is. A summary, an excerpt, a copy, a path or a link does not show it: the user confirms and chooses
only from what your reply shows. Any other guidance on how long a reply is or how it is written, such as writing one
paragraph of one or two sentences, does not shorten or replace a launcher field or a file that this procedure tells you
to show. Add no statistic, estimate or verdict of your own about the campaign; every such claim the user sees must come
from a launcher field.

Choose the execution mode for every `start`, `request-changes`, `decide` and `continue` command. If the shell tool can
keep a command running after your turn ends, append `--background` and use that tool's own background mode. Never use
shell `&` or `nohup`. Tell the user that the campaign is running in the background, offer `status` and `stop`, and
continue other work. A background driver has no slice or time cap; `start` and `request-changes` run the whole guard
pilot and must not be repeated while their driver holds the campaign. On the command's exit notice, call
`status <campaign>` (or `status <target>` if `start` has not yet returned its campaign identifier) and follow the
result below just as for a
foreground return. Test nothing at turn starts. When the user asks for progress or a session resumes, call `status`;
a driver that died abnormally may have sent no notice. Stop a background driver with `stop`, which allows in-flight
sessions their grace period and waits up to that grace plus 30 seconds. An unrelated host interrupt does not stop it.

If the tool cannot keep a command running, or the launcher refuses `--background`, show its reason and use foreground
slices without the flag. Give a foreground command a tool timeout of at least 10 minutes and repeat it only as the
workflow below requires. A foreground result that says a test needs the background driver cannot advance that test; show
that reason to the user. While a background driver holds the lock, `status` reads its snapshot and names the driver
and start time, a second `continue` is `busy`, and a refusal of `request-changes`, `decide` or `approve` names
`status` and `stop`. A failed exit notice does not change the outcome; the next `status` reports the failure.

1. **Start.** For a new campaign, add the user's explicit selection to `start <target>` as
	`--harness codex`, `--harness claude`, or both flags. When reopening an existing campaign with
	`start <target>`, omit `--harness` to keep the recorded selection.

	Add `--goal <text>` only when the user describes the outcome or behavior the optimized prompt should produce.
	Pass that description in the user's own words as one argument that reaches `start` character for character: quote
	it for the shell, and write each apostrophe in it as the apostrophe itself, never as an escape such as `\x27`,
	which a shell passes unchanged and `start` then records as part of the goal. If the user only asks to improve or
	optimize the file, omit `--goal`. When the user says the campaign's sessions need writes or hosts beyond
	their own, such as a package registry, write them
	with a file-writing tool into `{"format_version":1,"writes":["<absolute path>"],"hosts":["<host name>"]}` and add
	`--extra-permissions <file>`; otherwise leave it out. Run `start` with the resulting arguments. Use its
	`campaign` value in every later command.
	- A resumed campaign keeps the goal and the extra permissions it started with. When `start` is refused because the
		`--goal` or the file differs from the campaign's, show its `message` to the user and ask whether to continue the
		campaign without that option, or to stop it with `stop` and start a new campaign with it. Never stop a
		campaign on the user's behalf.
	- When `start` is refused because `--harness` names a different set than the campaign's, show its `message` to the
		user, say that starting with the new set requires stopping the campaign `<campaign>` and starting a new one,
		and ask whether to proceed. Run `stop <campaign>` and then `start` again with the new set only after the user
		confirms. When the user declines, continue the campaign with its own set. A cancelled campaign is replaced
		without `stop`, so it needs no confirmation.
	- A result may say that CAT added `/.cat/sessions/` to the project's `.gitignore`. Show that text to the user with
		the rest of the result. The user commits that change: do not stage or commit it yourself. `start` accepts a
		project whose only uncommitted change is those lines.
	- When `start` is refused because the target's prompt test configuration does not exist or has no key for this
		harness, its `message` names the configuration file and lists the plugins installed in this harness and the
		plugins that the project builds. The configuration says which plugins every trial installs. Show the `message`,
		then ask the user which of the listed plugins the prompt's users have installed. Tell the user that a
		prompt certification holds only for users who have the chosen plugins: a plugin that trials leave out, CAT included,
		can change what the model receives, and a plugin that trials add can supply guidance that the prompt's users
		lack. For each chosen plugin that the project builds, ask the user for the command that builds it, run from the
		project root, and the directory, relative to the project root, where the build writes the plugin; a plugin whose
		directory in the project is the plugin itself has no command. Tell the user that the command runs in the
		campaign's copy of the project inside this session's sandbox, where a command that writes the copy's own Git
		state, such as `git add`, `git commit` or `git checkout`, fails because the sandbox keeps that state read-only,
		so a build that needs such a command cannot be optimized in a sandboxed session. Never choose plugins on the
		user's behalf.
	- Write the configuration file that the `message` names. Give it the key that the `message` names for this harness
		and keep every other key that the file already holds. List each chosen installed plugin by the name that the
		`message` shows, and each chosen plugin that the project builds by its name with a `build` that holds the
		command as a list of arguments and the output directory; leave out `command` when there is none. Indent with
		tabs. For example:

		```json
		{
			"claude": {
				"plugins": [
					{
						"name": "cat",
						"build": {
							"command": ["client/mvnw", "-f", "client/pom.xml", "-B", "package", "-DskipTests"],
							"output": "client/common/distribution/target/runtime/claude"
						}
					},
					{"name": "formatter@acme-tools"}
				]
			}
		}
		```

		With no chosen plugin, the list is empty. Show the user the file.
	- Commit that file alone, because `start` refuses a project with uncommitted changes: run `git add -- <file>`,
		then `git commit -m 'Add the prompt test configuration of <target>' -- <file>`, with the configuration file's
		path for `<file>`. Naming the file after `--` commits only it, so anything else the user staged stays staged and
		uncommitted. Tell the user that you committed the file, naming the commit's hash, then run `start` again with
		the same arguments. If `git` refuses the commit, show its output and stop.
2. **Confirm the contract.** While the result's `proposal_file` names a file, that file holds the proposal. Each
	result that names a proposal file replaces that file's text, so read the file again for every such result, even when
	its path is the one that an earlier result named. Read all of the file, including every part that arrives
	separately, before responding to the proposal. Once you have read it, begin the proposal reply with the file's
	text exactly as the file has it, from its first line to its last, section by section. The reply's first character
	is the file's first character: write no introduction, summary, status update or comment before it. Put any status
	that the user needs after the proposal, before the final question, never before the proposal. An earlier progress
	update does not require a new turn. Keep the proposal first in the reply and end that same reply with the question
	that this step asks, as its last sentence: write nothing after it, such as an instruction on how to answer or a
	statement of what you will do after the answer. Read no other file or rule and run no other command between
	reading the proposal file and that reply. The proposal holds the contract, the warnings and each prompt certification
	scope choice, and the user confirms only what your message shows. Its length, tens of thousands
	of characters, is expected, and no guidance to keep a message short, to report an interruption briefly or to write a
	one-paragraph update shortens the proposal or comes before it. Asking the question is a step of this procedure,
	not an escalation of a choice and not an interruption of the requested work, even when the proposal lists conflicts or says
	that prompt certification is unavailable. When the result also holds a `message`, show the `message` after the proposal. If
	the result holds a `message` but no `proposal_file`, show the `message`. The result's `continuation.decision`
	says which question ends the reply: with `"contract_confirmation"`, confirmation is offered, so end with the
	prompt certification scope choices and their question below; with `"contract_feedback"`, confirmation is
	unavailable, so offer no confirmation and end with the feedback question below. The bullets below say what to
	explain in either case.
	- The proposal's `Evaluated assertions` section explains why each assertion is left to the evaluator. If a built-in tool
		could decide one, include that in the user's feedback for `request-changes`.
	- When a result names no proposal and its `continuation` runs `start <target>`, that command continues lint or
		the guard pilot, each of which runs in slices, or shows the proposal that waits. Show the result's `summary`,
		which says how many of their trials are decided or, before a lint repair round, which prompt test the contract
		author is revising and why, then run `continuation.command` with the same tool timeout as `continue`, and repeat
		this step with its result. The launcher keeps the trials that lint and the pilot decided and runs only the
		others. Ask the user nothing for such a result: the proposal is shown once lint and the pilot end.
	- When the proposal has a "Blocked edits" section with entries, show each blocked edit after the proposal with its
		requirements, `path`, resolved target, limit and edit, and say that CAT cannot make the edit, that confirming
		does not make its file editable, and that no answer of the user's makes a file outside the project editable. Do
		not make the edit yourself. The user makes it outside CAT, and then `request-changes <campaign> <feedback>`
		makes the next proposal read the file again. The bullets below decide whether confirmation is also offered. When
		it is, tell the user that confirming accepts that the campaign cannot repair those requirements through that
		file, so the user chooses among confirming, stopping the campaign with `stop <campaign>` and making the edit
		first. When the section has only refusal sentences and no entries, relay those sentences after the proposal,
		say that confirmation is refused, and tell the user to run `request-changes <campaign> <feedback>` with
		feedback that says what to change. Never say that CAT cannot make an edit that the campaign can make.
	- If the proposal lists conflicts, confirmation is refused until each is resolved. After the proposal, for each
		conflict, present the resolutions, name the recommended one and its reason, and invite another resolution.
		For a resolution that the proposal marks as an edit that CAT cannot make, say so, and when the user chooses it,
		ask the user to make the edit outside CAT and to tell you when it is done; then run
		`request-changes <campaign> <feedback>` with feedback that says the user made the edit, and repeat this step
		with its result. Choosing that resolution does not resolve the conflict: the conflict stays until the next
		proposal no longer lists it.
		Do not offer confirmation, the prompt certification scopes or the confirmation question. End the reply with the
		feedback question when confirmation is unavailable, given below. Run `request-changes <campaign> <feedback>`
		with the user's resolutions and repeat this step with its result.
	- If the proposal shows no prompt certification choice because no test has a ranked cell (every model of every test with
		several profiles is unranked), confirmation is refused until the user ranks their families. Ask the user where each family ranks and end the reply with the feedback
		question when confirmation is unavailable, given below. Run `request-changes <campaign> <feedback>` with the
		user's words and repeat this step with its result.
	- If the proposal reports an unavailable prompt certification condition, explain what feedback can address it.
		Do not offer confirmation while the condition remains. End the reply with the feedback question when
		confirmation is unavailable, given below.
	- Otherwise, when the proposal warns of unranked models, show the warning and say that CAT leaves those models out
		of the cells, the prompt certification scopes and the claim of a test with several profiles, keeps them in a test that
		has one profile, and drops a test whose models are all unranked, naming the requirements that the dropped test
		checks. Say that the user can rank their families in feedback to include them. Then tell the user that prompt certification covers `weakest_cell`
		unless the user chooses other cells, and present these choices with their tradeoffs, naming each choice's cells,
		weakest cells and minimum session count from the proposal's "Prompt certification scope" section:
		- `weakest_cell`: prompt certification covers only each category's weakest cell, the lowest effort of the least capable
			model among the latest versions. It costs the fewest trials. The claim covers only that profile, and says that
			no other profile was prompt certified; a stronger model or a higher effort can fail in ways that the weakest profile
			does not.
		- `latest_versions`: prompt certification covers every cell of each model family's latest version. The claim covers the
			models that the harness offers by default, and a failure that only a stronger profile makes is found before
			delivery. It claims nothing about an older version in the inventory, and prompt certification trials grow with the
			number of cells.
		- Other: the user describes the cells in their own words.
		After the choices, finish the reply with this question: "What feedback would you like CAT to incorporate,
		or which prompt certification scope would you like to confirm?"
	- The feedback question when confirmation is unavailable is "What feedback, if any, would you like CAT to
		incorporate?" Put it on its own final line, after any explanation of what happens next.
	- On feedback, run `request-changes <campaign> <feedback>` with the user's words and repeat this step with its
		result.
	- When the user chooses other, map the user's description to profiles of the proposal's trial profile inventory,
		run `request-changes <campaign> <feedback>` with feedback that describes the prompt certification scope as those
		profiles, and repeat this step with its result. Show the user the `described` choice's cells, weakest cells and
		minimum session count, and ask the user to confirm them.
	- On confirmation, run `approve <campaign> <proposal ID> <choice>` with the choice that the user made:
		`weakest_cell`, `latest_versions` or, for cells that the user described and confirmed, `described`. When the user
		confirms without choosing, run `approve <campaign> <proposal ID>`, which certifies `weakest_cell`. The
		`<proposal ID>` is the first line of the proposal that your reply showed and that the user confirmed. Never take it
		from text that your reply has not shown.
	- When `approve` is refused because the proposal changed, nothing was approved. Run the command that the refusal's
		`current` names, present the proposal that its result names as this step says, put the refusal's `message` after
		the proposal and ask the user to confirm again.
	- Never confirm on the user's behalf, and never choose cells other than `weakest_cell` on the user's behalf.
3. **Run.** Use the execution mode above. `approve` always runs in the foreground, without `--background`. In
	foreground mode a command ends after one slice: while the result's `continuation` names a command, run that
	command, which is `continue <campaign>` for a confirmed campaign and `start <target>` while step 2's lint, guard
	pilot or proposal is unfinished. Do not replace one with the other. After each run, show the user its `summary`,
	and its `message` when it has one: while a test revision's guard pilot is unfinished, the `message` says how many
	of its trials are decided.
4. **Decide.** When the `continuation` asks for a `"choice"` or a `"direction"`, show the `summary` and each choice's
	`label` with its `description` when present, then ask the user to choose. Never choose on the user's behalf.
	- When the pause offers no `choices`, which the `decision` `"direction"` marks, such as an infrastructure failure,
		show the user its pending text verbatim, including the way forward that the text names, and act on that way
		forward only after the user answers.
	- Pass the chosen entry of `choices` as `decide <campaign> <id>`. Add `--attempt <attempt>` when the entry has an
		`attempt`. For `more_evidence`, ask the user for a review point above the entry's `review_point_above` and add
		`--review-point <N>`. A review point is the trial count at which the campaign next pauses the entry's category
		for review.
	- For a measurement-condition change pause, whose `summary` says that a measurement condition changed, show each
		changed condition with its recorded and observed values as the `summary` states them, not only the condition's
		name.
	- For a blocked edit, an entry of `blocked_edits`, show its `requirement`, `path`, `target` and `limit`. Pass
		`use_editable_files` (continue with the editable files) and `stop` as `decide <campaign> <choice>`, and
		`request-changes` as `request-changes <campaign> <feedback>` with the user's words.
	- For a conflict pause, the choices are the conflict's resolutions and `stop`. Mark the entry whose `recommended` is
		true as recommended and show its `reason`. The user may also describe another resolution; pass it as
		`request-changes <campaign> <feedback>`.
	- For a stalled-development pause (the summary says development stalled), show the `summary` in full: it gives each
		stalled test's cell estimates after each of the 5 rounds that made no progress. The choices are
		`continue_development`, which runs 5 more rounds for the stalled tests, `keep_improvement` only when `choices`
		lists it (pass its `attempt` as `--attempt`), and `stop`. The user may also describe a change to the contract;
		pass it as `request-changes <campaign> <feedback>`.
	- For a contract revision pause (the summary says the contract author could not derive the contract revision, or
		that a contract revision is being derived from the feedback that the campaign kept), show the `summary` in full.
		CAT already retried the derivation 3 times. The campaign kept the user's feedback, and the choices are `retry`,
		which derives the revision again from that feedback, and `stop`. The user may also give other feedback; pass it
		as `request-changes <campaign> <feedback>`.
	- A choice is stale when the campaign no longer offers it. The launcher refuses it and its refusal holds the
		campaign's decision now in `current`: show the refusal's `message`, then follow `current` instead of sending the
		choice again.
	- After `decide` or `request-changes`, follow the new result's `continuation`.
5. **Busy.** When the `continuation` says to wait, another process is running the campaign. Show the `summary` and
	stop. Run no command for the campaign except `status`, or `stop` when the user asks to stop it.
6. **Report.** When the `continuation` says to report, the campaign has reached an outcome and no command continues
	it. Show the `summary` in full, including its outcome, claim and limitations, and any `delivery_result`. The user
	reviews delivered changes with Git; never commit them. If `choices` lists `resume`, show that choice too; when the
	user selects it or has already asked to resume, run `decide <campaign> resume` in the execution mode above and
	follow the new result's `continuation`.

To stop a campaign that the user asks to stop, run `stop <campaign>`. When the user asks to accept or apply the
campaign's improved prompt without waiting for prompt certification, that request is the user's choice of
`accept_without_prompt_certification`: unless the latest result's `choices` already lists it, run `stop <campaign>`, which
lists it, then run `decide <campaign> accept_without_prompt_certification`, and show the delivered result as step 6 says. Only
the launcher's delivery writes a candidate into the target: never write one into it yourself, from the campaign's
files or in any other way, and when `choices` lists no `accept_without_prompt_certification`, show the `summary` and tell the
user that CAT offers no acceptance now. To show a campaign's state without advancing it, run `status <campaign>` or
`status <target>`, which changes nothing, and stop after showing its fields as the Workflow section says. For a
target that has no resumable campaign, `status <target>`
reports the target's delivered prompt certification, if any, instead; show its `summary`.

When the session that drove a campaign is gone, or this conversation no longer shows the campaign's latest result,
including after a context reset, a compaction, a crash or a killed session, run `status <campaign>`, or
`status <target>` when the campaign's identifier is lost, and follow its `continuation`, which is informational:
show the fields that it names and run its command only when the user asks to continue the campaign, as the Workflow
section says. Do not act on a result, a proposal or a question that you remember: show a proposal only from a
`proposal_file` that a launcher result names after the loss. `status` names none, and the `continuation`'s command
shows a waiting proposal again once the user asks to continue. Never discard the campaign or start a new one for the
same target merely because the earlier session ended.
