# External Waits

## Design Goals

- When a task needs a state change that something else produces, such as a hosted build finishing, a background
	process exiting or a subagent returning, one wait per change, started as soon as the change is needed, is the only
	check of whether it has occurred. The agent keeps doing in-scope work that does not depend on the change and blocks
	on the wait once that work runs out, instead of checking the state or reporting progress at intervals.
- A wait's check reports that the operation has not finished only after reading the operation's state, and one run
	before the wait starts shows that it does, so a check whose lookup fails ends the wait with that failure instead of
	holding the agent until the deadline. That run tests the check; it is not a check of whether the change has occurred.
- A wait never outlives the process that would end it: no wait runs on after the command that was to produce its
	result has exited, and none waits for a word that nothing is left to write, so that no agent is held open by a wait
	that cannot end.
- While the agent waits with no other work, it wakes only when a wait limit passes or the awaited change occurs.
- When the agent has no other work, and the user did not ask for the wait in the background, its wait holds the tool
	call open, so that the result of an operation that ends within the tool's limit arrives in the same turn, also in a
	session that nothing resumes once that turn has ended. A wait that it started in the background to do other work
	moves to the foreground for this once that work is done.
- A command that sleeps or polls for a change that something else produces counts as a wait, even when it runs once and
	returns within one tool call, so that a sleep of a guessed length never takes the place of a check with a deadline.
- A query for a fact other than whether the change has occurred, such as a failed job's log, stays available whenever
	the agent's work needs it.
- A wait that reaches its deadline ends with the last state it observed, while one that has not exited five minutes
	after its deadline is terminated and started again, so a stuck wait neither holds the agent indefinitely nor ends
	before the operation's result or deadline.
- When any of several state changes would let the agent continue, the agent acts on the first one to occur without
	waiting for the others.
- When a waited operation has parts that run at once and the failure of any part changes what the agent does, such as
	the jobs of a hosted workflow run, the wait ends on the first part to fail as well as when the whole operation
	finishes, so that the agent starts diagnosing instead of learning of the failure when the slowest part ends. Before
	it waits again, the agent decides whether the other parts continue, and it waits again only for the parts that it
	keeps.
- A script that you write to chain waits, such as one that waits for a hosted run, then drives a worker, then waits for
	a file, ends on its own limit: no step in it blocks without a bound, and the whole script runs under a time limit equal
	to the sum of its steps' deadlines plus five minutes, so that a step that cannot end never holds the agent for hours
	with nothing to wake it.
- A script that stays in the project, such as one that the user asks the agent to keep, waits through `wait-until` with
	a deadline, by a path that works in the shell that runs the script later, and keeps that wait across updates of CAT.

## Guidance

This rule applies as soon as a task needs a state change that you do not produce yourself, including while other
in-scope work remains. A command that sleeps or polls until something else has produced the change is a wait, even when
you run it only once and it returns within one tool call. For example, instead of `sleep 30; sh status.sh`, give
`wait-until`, described below, a `--check` that runs `sh status.sh` and turns what it reports into the exit statuses
below: 0 for success, 1 for failure and 75 while it is not finished. The rule does not apply to a command that does the
work itself and returns its result within one tool call, such as a short build, or to other work that you perform
yourself.

When the state change is a process exiting or a subagent returning, and that process or subagent offers a documented
wait operation, wait on that operation. Otherwise, such as for a hosted build, a deployment or a review, wait with
`"${CAT_PLUGIN_ROOT}/bin/wait-until"`:

- Give it the operation as `--check '<command>'`: a command that looks up the operation's state once, through its
	documented status interface, prints that state, and exits with 0 when the operation succeeded, 1 when it failed, or
	75 while it has not finished. Exit with 75 only when the command read the operation's state and that state says it
	has not finished. When the lookup itself fails, such as a missing log, a wrong URL, or a refused request, exit with
	another status, such as 2, so that the failure is not reported as "not finished". When an operation has one part, or
	the failure of one part would not change what you do, and a documented command already blocks until the operation
	finishes and exits with its result, such as `gh run watch <run> --exit-status` for a run with one job, give it as
	`--watch '<command>'` instead. For an operation with several parts that run at once, do not use such a command, as
	`--watch` or otherwise: the paragraph on several parts below applies. The commands run in your shell, in the current
	folder.
- Give it `--deadline <duration>`, such as `--deadline 40m`: the operation's own time limit, such as a workflow job's
	`timeout-minutes`, plus a margin. When the operation declares no limit, base the deadline on its observed or
	documented duration and state that basis. A check repeats every 30 seconds unless you give another
	`--interval <duration>`.
- `wait-until` exits as soon as the operation finishes, printing `succeeded: <command>` or `failed: <command>` and the
	command's last output, with status 0 or 1 respectively. When the deadline passes first, it prints each command's last
	output and exits with 124. When a command cannot start, or a check exits with another status three times in a row,
	it prints that command's output and exits with 3. It also exits with 3 when a process of a command that it stopped
	does not exit: standard error names that command, and an outcome that it printed still holds.

Never wait with a loop that you write yourself, such as `until grep -q done build.log; do sleep 10; done`. It has no
deadline, and it runs for ever when the word never reaches the file, for example because the build that was to write it
exited with another last line, was started again with a new log, or was never started. When the change is a command that
you started ending, wait on that command's process, or give `wait-until` a `--check` that reads the log and reports a
state: 0 for the success line, 1 for the failure line or when no process of yours still writes the log, and 75 only
while that process runs. Confirm that a process of yours will write the file before you wait on it. When the harness
lists a wait loop that you started, stop it by its process ID once the command that it waits on has ended, before you
hand back or reply, as the background commands rule says.

Prefer one wait for each change, started one after the other, to a script that chains several. A script or command that
you write to wait, such as one that waits for a hosted run, starts a helper in the background and waits for the
helper's result, follows this rule too: each of its waits is a `wait-until` call with a `--deadline`, since a loop with
a counter or a time check is still a loop that you write yourself. Make every step of such a script end on its own, and
bound the whole script:

- To end a process that the script started in the background, send it its stop signal, such as the file or signal that
	its documentation names, then wait for it to exit with a `wait-until` whose `--deadline` is short, such as
	`wait-until --deadline 1m --check "kill -0 $pid 2>/dev/null && exit 75 || exit 0"`, and terminate it by its process
	ID if it still runs. Never wait for it with a bare `wait` or `wait <pid>`, not even to reap it after the kill: when
	the stop signal does not reach it, for example because the script wrote the stop file to the wrong folder, that wait
	never returns.
- Start the script under `timeout <limit>`, where the limit is the sum of every `--deadline` in the script plus five
	minutes, and write that sum in a comment at the top of the script. For example, deadlines of `30m`, `1m` for the
	helper's exit and `10m` give `# limit: 30m + 1m + 10m + 5m = 46m` and `timeout 46m sh script.sh`. Do not end your
	turn so that the script's exit wakes you while your reply needs its result: this limit is what ends a script whose
	step is stuck. When it ends the script, report the last output that the script printed.

A script that stays in the project, such as one that the user asks you to keep, waits this way too. Write in it the
absolute path of `wait-until`, with this session's CAT plugin directory written out in place of `${CAT_PLUGIN_ROOT}`,
because the shell that runs the script later defines no such variable, and give each of its `wait-until` calls a
`--deadline`. An update of CAT deletes the folder that the path names. Write the path all the same, and put no loop or
search for the folder in its place: CAT's `repoint-cat-paths` command, which an agent runs after an update, repoints it.

Before starting the wait, run each `--check` command once yourself and confirm that it prints the operation's current
state. This one run is part of building the wait, not a completion check: it tests the command that the wait will
repeat. If it prints an error instead of a state, correct the command before starting the wait. For example, a hosted
job's log endpoint may return an error while the job runs; a check that searches that log never sees the job's state
until the job ends, so a check that reports the error as "not finished" holds the wait until its deadline.

Start the wait before any other work. Whether you have in-scope work that does not depend on the awaited change, such as
another part of the request, decides how you start `wait-until`, or a script that waits:

- While any such work is left, even one short edit, start it in the background: as a process whose exit the harness
	reports to you, or else as one that you can later wait on through the harness's wait operation. Then do that work. A
	wait in the foreground would hold that work up until the operation ends.
- When no such work is left, and the user did not ask for the wait in the background, run it in the foreground, with
	the longest limit that the shell tool allows, so that its result arrives in this turn. Do so even when its deadline
	is longer than that limit: the deadline says when to give up, not how soon the operation finishes, and when the limit
	passes first and the command keeps running, it is still your one wait; when the tool terminated it, run it again in
	the foreground with the time left as its deadline. This rule, and not the background commands rule, decides where a
	wait runs.

Neither needs a monitor tool: when you have none, because it is not among your tools or a call to it fails as
unavailable, wait this way, and do not stop or report the wait as blocked for that reason. Until the wait ends, it is
the only check of whether the change has occurred: do not check completion yourself, whether through the status command,
the wait's output, another script, or a check between other tasks. Keep doing in-scope work that does not depend on the
awaited change, and block on the wait once no such work remains. Block with the longest limit that the wait operation
and your other instructions allow: a shorter limit adds wakeups without telling you anything sooner, because the wait
returns as soon as the process exits. When that limit passes first, wait on the same process again with the same limit,
with no message or other tool call in between. Such a continuation is part of the one wait, not a completion check.

When `wait-until` runs in the background, your other work is done, and no operation of the harness blocks on a
background process, move the wait to the foreground: stop that `wait-until` by its task or process ID, then at once run
the same command again in the foreground, with `--deadline` set to the time that is left, as the second bullet says.
This loses nothing: `wait-until` only watches the operation, and the new run exits at once when the operation has
already finished. Move only `wait-until` itself, never the operation that you wait on or a script that does more than
wait, and leave the wait where it is when the user asked for it in the background.
When a script that does more than wait runs in the background, your other work is done, your reply needs its result and
no operation of the harness blocks on a background process, wait in the foreground with one `wait-until` on the
script's process ID until the script exits; this wait is not a second completion check.

Never leave a wait in the background in order to end your turn: when nothing resumes the session after that turn, the
result reaches no one. Do not end your turn while your reply needs the result that the wait is for, as the background
commands rule says.

When the awaited operation is long-running work that a nested session or a background command carries out and that can
stall without exiting, lazy load `supervising-long-work.md`: its reads of the work's progress signal are queries for a
different fact, and the stall it defines is one more state change for the wait to end on.

A query for a different fact is not a completion check, such as a failed job's log or the details of a step that your
current work needs; run it when that work needs it. When the wait ends without the operation's result, such as when
`wait-until` exits with 3, one status query to establish the current state is part of handling that outcome.

Before blocking, send one line that names what you are waiting on and when the deadline passes. Then send nothing about
the wait until it ends, and send no progress reports. When the user asks a question during the wait, answer it, then
resume the same wait. When a turn starts without a message from the user while the wait runs, such as a goal
continuation, the running wait is already verified: block on the same wait process again, with no status query and no
message, and do not end the turn while your reply needs the result.

When `wait-until` exits with 124, the wait ends: report the last state that it printed.

Give your own wait a limit five minutes longer than the deadline that you gave `wait-until`. When the longest limit that
your wait operation allows is shorter, such as a monitor's timeout, give it that longest limit, and each time it passes
while `wait-until` still runs, wait on the same process again: these waits are one wait, and you start no second
`wait-until` for the operation while the first runs. Once the deadline plus five minutes has passed since you started
`wait-until` and it has not exited, terminate it by its process ID, start the same command again and block on it as
before. If the operation finished in the meantime, the new run exits at once with its result; otherwise it waits until
its own deadline.

When any of several state changes would let you continue, wait for whichever comes first through one wait. Give every
operation that `wait-until` covers to the same `wait-until`, one `--check` or `--watch` each: it exits when the first
one finishes and stops the others. When the changes include a process or subagent with its own wait operation, and the
harness reports each one's exit to you or its wait operation accepts several of them, wait on all of them together
and block until the first one ends. Act on the result. If you still need one of the other changes, start a new wait
for those that remain.

When the operation has several parts that run at once and the failure of one would change what you do, such as the
jobs of a hosted workflow run, wait for the first failed part as well as for the whole operation. A command that
returns only when the whole operation ends, such as `gh run watch <run> --exit-status` or a script that prints nothing
until every job has ended, does not do this, even when the task or the project offers it as the way to wait: it reports
a failed job when the last job ends, and a job that waits for runner capacity can hold it for much longer than the
failed job ran. Do not wait on it, through `--watch` or by running it yourself. Give `--check` a command that reads
each part's state from the operation's per-part status interface, such as the jobs of a run through the hosting
service's jobs interface, and prints each part's state. It exits with 1 as soon as any part has concluded with failure,
naming that part, or when the whole operation has ended without every part succeeding; with 0 when every part has
succeeded; and with 75 otherwise. Test it once before starting the wait, as above. Give `--deadline` the whole
operation's time limit plus the time that its queued parts can wait for capacity.

When the wait ends because a part failed, before you start any new wait, lazy load `expensive-verification-runs.md`
and apply its decision on whether the other parts continue. Then start diagnosing and fixing the failure at once, while
any part that continues runs; do not wait for it to end first. Start a new wait only for the parts that the decision
keeps and whose result you still need, with a check that ignores the parts that have already been reported.
