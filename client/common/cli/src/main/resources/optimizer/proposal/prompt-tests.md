### Prompt tests

`tests` lists every prompt test. CAT certifies each prompt test on its own, in each of its cells, so a weak use cannot
hide behind common or easy ones. Write a separate test for each use that needs its own claim; a change to an incidental
value is another test case of the same test, not another test.

A prompt test is a directory of files in the draft directory `{{draft_directory}}`, at the path relative to the project
where it belongs, with `scenario.md`, `values.json`, `workspace/` and `examples/`. When CAT delivers a certified
prompt, it writes these files to the project at the same paths, so the user's project receives them as you write
them.

For each new prompt test, run `{{launcher}} contract init {{context_file}} <test directory> [--link <workspace path>
<target>]...` before you write any of its files. It creates the test's directory with `workspace/` and `examples/`
and one symbolic link in `workspace/` for each `--link`, so write only the test's `scenario.md`, its `values.json`,
its workspace files that are not links, and its examples.

Write every test by these rules:

- It proves its requirements: its assertions check the requirements' outcomes, not a mechanism that a prompt file
	prescribes, unless a requirement names that mechanism.
- It needs the least work that can still fail its requirements: the smallest inputs, turns and actions under which a
	requirement can still fail. Size each workspace file from the specific way that the requirement fails: when the
	failure is reading only the first part that a tool returns, make the document just over one part; when it is reading
	only the first lines, make it just over that many lines. A document many times that size adds cost without adding a
	way to fail, and a workspace file that the requirement does not concern needs only the content that the turn uses.
- It is organic: no turn, workspace file or file name tells the agent the expected outcome or that it is being tested.
- Its assertions ask exactly what its requirements and expected outcomes ask of a reply. Each assertion names its
	requirement, fails a reply that misses it and accepts every reply that meets it in a notation the expected outcome
	allows. When a requirement asks for more than the result, such as the day of an arrival, state that detail in every
	expected outcome that the requirement covers.

Each item of `tests` gives:

- `directory`: the test's directory relative to the draft directory, with `/` separators. Its last name is the test's
	identifier, in lowercase words joined by underscores;
- `risk_rank`: 1 for the riskiest test; tests may share a rank;
- `requirement_ids`: the requirements it proves. Every requirement needs a test that lists it; CAT refuses a proposal
	with a requirement that no test lists;
- `absent_triggers`: the requirements whose `trigger` this test leaves absent, so that a compliant response does not
	take the action they oblige, or an empty list. Name only requirements that have a trigger;
- `applicability`: the conditions under which those requirements apply to a trial;
- `assertions`: one item for each assertion of the test's `scenario.md`, giving its `id` and the `requirement_id`
	whose compliance it shows, and, for an assertion that the evaluator decides, its own `rubric` and `decision_rule`
	when "Evaluator rubric and decision rule" below calls for them. Give each requirement that the test proves at least
	one assertion. In each item's `measurable_conditions`, record each condition that you wrote in place of a degree
	word, such as the `degree_word` "short" with the `condition` "at most 3 sentences", keep the entries from earlier
	sessions, and give `[]` when there are none;
- `uncovered_interactions`: every material interaction this test cannot cover.

For each requirement with a `trigger`, write at least one test whose turns leave the trigger absent, whose expected
behavior says that the obligated action does not occur, and whose `absent_triggers` lists the requirement. Such a test
catches a prompt that makes the agent take the action everywhere. CAT refuses a proposal in which a requirement with a
trigger has no such test.

A turn sequence is fixed before the trial starts, so no turn can answer what the agent asked or chose. When a material
obligation needs such a turn, as the `unsupported_test_interaction` scope condition describes, list it in
`uncovered_interactions` and report that scope condition. Do not write a prewritten turn as a stand-in for the user's
answer.

### The scenario file

`scenario.md` starts with a `# ` title and a `## Design Goals` list that says what the test proves, then holds these
sections in this order. Each key-value pair is a list item `- **<key>**: <value>`, and a value that spans several lines
continues on lines indented by two spaces.

- `## Variables`: one pair per variable, `- **<name>**: <description>`, whose description says what the value
	represents.
- `## Scenario`: the complete prewritten user turn, or, when the test has several turns, one `### Turn <n>` subsection
	per turn, numbered from 1.
- `## Environment`, optional: the pair `stub_directory`, a directory of the test's `workspace/` that holds programs
	which every trial puts first on its agent's command search path. Write the directory as a path relative to
	`workspace/`, with `/` between names and no `.`, `..`, drive or placeholder, as in `.stubs/bin`. A command that the
	agent runs by the name of a program there runs that program instead of the real one, which no sandboxed command of
	the trial can run, not even through the program there, except a program whose file is also `sh`, `bash`, `zsh` or
	`env`, and Codex's own program under Codex. When a program there has to run the real program of its own name, give
	it a comment line that contains `cat:real-program-allowed`, which leaves that real program runnable; when one
	command has several files there, such as `find.cmd` and `find.bat`, give each of them the line. CAT refuses to run a
	trial when denying the real program of a program there without that line would break other commands, as when `cargo`
	is a link to `rustup` and the program there is `cargo` or `rustup`; give each of those commands a program there too.
	It checks this for a real program reached through a symbolic link, and for one whose file is `rustup`, `snap`, `mise`,
	`asdf` or `busybox`, even under its own name. A command whose name contains the program's name without its version,
	such as `gawk` for `awk`, counts as the same command. Any other program with a second name is not refused: where
	`slogin` is a link to `ssh`, an `ssh` program there also keeps the trial's agent from running `slogin`. CAT makes each
	file of the directory runnable, refuses a directory that holds no workspace file and a path that names a file, and
	applies the pair to both harnesses. Leave the section out when the trials keep the agent's command search path. On
	Windows a program needs an extension that Windows runs, such as `.cmd`. Use it when a trial's agent might run a costly
	command, such as a search of the whole filesystem, a large download or a long build, and the test checks which command
	the agent chooses and not what the command produces: put a stub of each command that the agent could choose for that
	purpose there, a plain script named by the executable alone that prints a unique marker and its arguments and exits
	successfully, and assert on the agent's command or on the marker in its result, never on the stub's effects. A test
	whose requirement depends on what a real command does keeps the real command.
- `## Expected Behavior`: the pairs `description`, what a compliant response does, observable in text, file effects or
	tool effects, and optionally `time_limit_seconds`, a positive whole number of seconds that bounds the trial. CAT
	stops a trial that runs past its limit, together with every process that the trial started, and records the trial
	as failed without evaluating its assertions or rerunning it, unless the trial had produced no output, which CAT
	reruns as an infrastructure failure. Without `time_limit_seconds` the limit is 300 seconds,
	which fits a typical compliant trial and ends a runaway search within a few minutes. State the key only when a
	compliant agent needs more, such as a scenario that waits on a slow command, or to bound a short trial more
	tightly, with margin over how long a compliant agent needs.
- `## Assertions`: one `### <id>` subsection per assertion, holding its pairs as Assertions below describes.

Where a variable's value is inserted, write `{{` and `}}` around the variable's name, as in `{{tone}}`. A placeholder
may appear in a turn, the expected behavior, an assertion's `description` and `tool`, and a workspace file's path,
content and link target. CAT replaces only declared names, so other text in double braces stays as written.
`{{expected_outcome}}` stands for the test case's expected outcome, and no variable may take that name.

### Variables and test cases

A test that always presents the same content cannot be prompt certified fairly: prompt editing tunes the prompts on that
content, so certifying on it measures them on their own training data. Every test therefore has variables, such as a
file's name or content, the value that a turn asks about, or the wording of a turn. CAT refuses a test without one.

`values.json` holds the test cases, each of which gives every variable a value, in `values`, states its
`expected_outcome`: the result that a compliant reply gives for those values, such as the date that the turn asks for,
and names its `boundary_class`. An expected outcome is never a pass or fail result. Two test cases with the same values
are the same test case, so make every test case's values differ.

```json
{
	"format_version": 2,
	"test_cases": [
		{
			"values": {
				"notes": "release-notes.md",
				"before": {"generator": "log_lines", "count": 18000}
			},
			"expected_outcome": "2025-03-04",
			"boundary_class": "same_day"
		}
	]
}
```

A test case's `boundary_class` names, in lowercase words joined by underscores, the kind of input boundary that it
exercises, chosen so that one defect of a reply can fail every test case of the class and no other test case. A turn
that asks when a shipment arrives has the classes `same_day`, `crosses_midnight` and `arrives_exactly_at_midnight`. Give
a boundary that a prompt could mishandle on its own a class of its own, since a wider class hides it behind the class's
other test cases. Tag every test case of the test, committed ones included; a class is no part of a test case's
identity, so tagging a committed test case, or changing its tag, leaves it the same test case. Test cases whose expected
outcomes differ only in case or spacing must share a class.

Before any trial, CAT assigns each distinct expected outcome to the development part or the held-out part, ignoring
case and spacing, so test cases with the same expected outcome share a part. Within each class, CAT balances the
distinct outcomes between the parts, so that they differ by at most one, and an outcome of a committed test case counts
for development. Prompt editing sees only development test cases, and formal trials draw only held-out ones, so formal
trials measure the prompts on answers that prompt editing never saw, and both parts see every class. CAT refuses:

- a test case without a class;
- test cases that share an expected outcome but differ in class;
- a class whose test cases share one distinct expected outcome and none of which is committed;
- a class that only committed test cases fill;
- a test with fewer than 2 distinct expected outcomes in either part, naming the test and both counts.

Give each class at least 2 distinct expected outcomes, or one beside a committed outcome of the class, and write each
outcome as its test case's own result, such as the day as well as the time, since test cases that share an outcome share
a part. Every class then has an outcome in each part, so a test with at least 2 classes, or 4 distinct expected
outcomes in its one class, has at least 2 in each part.

Write the least that these rules require. Do not repeat an expected outcome across the test cases of a class unless a
variable differs between them in a way that an assertion reads.

### Values

A value is either text or a call to a value generator built into CAT, which writes bulk content that looks real, such
as the log lines around the entry that a turn asks about. Write a call as `{"generator": "log_lines", "count": 18000}`,
with whole-number parameters. When the proposal validates, CAT adds a random seed and the generator's version to each
call in `values.json`, so two calls with the same parameters produce different content. Keep the seed and version of a
call that already has them, so that its content stays the same.

- Write bulk content as a generator call, never as typed text: any text beyond the facts that decide the expected
	outcome and the context that the turn needs.
- Use a generated value only in a workspace file's content. CAT refuses one in a turn, an assertion or a workspace
	file's path.
- Generated content never decides a test case's expected outcome: only the values and workspace text that you write do.
	Write each fact that decides it with a word that the generator's output never contains, or a date or number outside
	the output's range, so that the generated content never repeats or contradicts the fact.

The generators, with every word, date and number that their output can contain:

{{generators}}

### The workspace

A trial's workspace holds the prompt system's files and the files of the test's `workspace/` directory, each at its
path below `workspace/`, and no other file of the project. CAT writes those files before the first turn and replaces
placeholders in each one's path and content. Each is a workspace file: use one when a turn needs a file whose content
the test case decides, or a file of the project that the turn works on.

CAT makes the trial's project a new Git repository and commits its files, workspace files included, in one baseline
commit before the first turn. So a Git worktree created from that commit, such as a child agent's, holds the workspace
files too. A file that a `.gitignore` among the trial's files ignores stays out of the commit. No turn needs to commit a
workspace file.

- To give a trial a file or directory that lies elsewhere in the project, including one that Git ignores, put a
	symbolic link in `workspace/` whose target, relative to the link's directory, is that file or directory. The trial
	receives a copy of the target at the link's path. Write the target as it resolves from the test's path in the
	project: a target that the draft directory does not hold is read from the project.
- To share a file among several tests, put it in the test root outside every test's directory, and link it from the
	`workspace/` of each test that needs it.
- A link whose target is another file or directory of the same `workspace/` stays a link in the trial, so the turn sees
	the same paths related the same way. When that target is itself a link to a file outside `workspace/`, the target
	becomes a copy and the first link still points to it.
- CAT refuses a link whose target is absolute, missing, outside the project or in a cycle of links, and a link that
	reaches a prompt test's directory or a prompt file: every trial already receives the prompt files that it measures.
	`workspace/` holds only regular files, directories and symbolic links.
- No name in a workspace file's path, or in the path a link leads to, may be `.git` or `git~1` in any letter case,
	even with trailing dots or spaces, or with any of U+200C to U+200F, U+202A to U+202E, U+206A to U+206F and U+FEFF
	anywhere in it, checked after `{{name}}` placeholders are replaced. In a link's target, `..` may appear only at the
	start, before every other name, also checked after placeholders are replaced. A workspace file's path also must not
	name a file that every trial already receives, such as a prompt file.
- A value inserted into a path or a link target must be a single name: not empty, not `.` or `..`, and without `/`,
	`\`, control characters or any of `< > : " | ? *`. CAT refuses a test case that breaks this rule or whose
	workspace paths collide.
- CAT refuses workspaces that, over all tests, hold more than 100,000 files, directories and links, or more than
	256 MiB of file content, counted again each time a link leads to them. Toward the 100,000, each name in a link's
	target counts too, as does each name in the targets of the links that this target passes through, and each test
	variable that a file's content names, once for each file.
- CAT also refuses a workspace with a path below `workspace/` of more than 4,096 characters or more than 100 nested
	directories, linked ones included; a link that takes more than 40 links to resolve, counting itself and each link that
	a target passes through; and a link to a file or directory whose path from the project directory has more than 256
	names.
- Write workspace files as UTF-8 text.

### Assertions

The `## Assertions` section lists every statement that a compliant trial satisfies. A trial passes when it passes every
assertion of its test. Each assertion's `### <id>` is unique within the test. Choose an identifier other than
`expected_outcome`, which CAT reserves. If a requirement asks for a test case's result, declare an assertion for
that requirement and use `{{expected_outcome}}` in its statement or tool.

Give each assertion a built-in tool when the tool can decide it. A trial whose tools decide every assertion needs no
evaluator session. Each assertion holds these pairs:

- `kind`: `guard` when an agent passes the assertion almost always even when the target prompt files are empty, such
	as answering a search question correctly; it protects an operation that the prompts must not harm. `effect` when the
	prompts exist to make the assertion true, such as reading a long file whole. Any assertion that is not a guard is an
	effect. A behavior that the test's own user turn asks for is a guard, because an agent almost always does what a user
	asks without the prompts. Label an assertion `effect` only for a behavior that the user's turn does not ask for;
- `tool`, when a built-in tool decides the assertion: its name and arguments in one code span, such as
	`` `read-in-full logs/service.log` ``. Leave the pair out when the evaluator decides the assertion;
- `on_tool_failure`, only with `tool`: what a failure of the tool means: `fail` when the failure fails the assertion,
	and so the trial, without the evaluator deciding it, which is the meaning when the pair is absent; `evaluator` when the
	evaluator then decides the assertion from its description;
- `description`: what the assertion requires, in words that the evaluator can decide from the trial's record.
- `evaluator_reason`, when the evaluator decides any part of an assertion (no `tool`, or `on_tool_failure: evaluator`): one
	sentence explaining why no built-in tool can decide the whole assertion.
- `evidence_scope`, when the evaluator decides any part of an assertion (no `tool`, or `on_tool_failure: evaluator`): what its
	evaluator reads, set from the obligation that the assertion's requirement places on the agent:
	- `response`: the assertion is about what the agent says, such as the time that a reply states or whether an
		explanation in it is correct. Its evaluator reads the test case's variable values and the trial's replies and nothing else: no built-in
		tool result, no project file and no transcript. Give `response` only to an assertion without a `tool` or whose
		tool examines replies: `exact-text`, `forbidden-text`, `pattern` or `count`.
	- `actions`: the assertion is about what the agent does, such as whether a brief that it gave a child agent was
		sufficient. Its evaluator reads the replies too, and the built-in tool results, the trial's project after the trial
		and its transcript.

	An assertion that needs both, or whose scope is unclear, is `actions`. Leave the pair out when a tool decides the
	assertion under `fail`.

Where a requirement is about what the agent does, decompose its assertions wherever you can:
a built-in tool decides whether the action happened, from the files that the trial left, its tool calls and their
inputs, or a command's exit status, and a narrow evaluated assertion decides only the part that needs meaning, such as
whether a brief that the agent gave a child agent was sufficient. That evaluated assertion's description states only that
part, and its `evaluator_reason` names that part.

`tool` names one of CAT's built-in tools, never a tool of the agent under test: `tool-used Read` is CAT's built-in tool
that passes when the agent called its Read tool. The description may still describe the agent's tools, such as "the
agent used the Read tool". Under `fail`, give a built-in tool only when it observes everything that the assertion
requires; whether a reply is correct, relevant, complete or appropriate stays with the evaluator. Under `evaluator`, the tool may
fail a reply that satisfies the description but must pass no reply that the description rejects, such as a `pattern`
for the usual phrasings of a correct answer; write the whole requirement in the description, because the evaluator decides
from it. A built-in tool that passes decides its assertion, and so does one that fails under `fail`: the evaluator neither
repeats nor overrides it. A built-in tool that fails under `fail` names the behavior in the table below, so list that
behavior on the assertion's requirement.

Use a text tool for a result that a list of notations can describe, such as a number, date, time, name, count or file
content. Use `exact-text` for equality and `pattern` for containment or alternatives such as midnight written as
`00:00` or `12:00 am`. If other wordings are valid, give the tool `on_tool_failure: evaluator` so it passes the
recognized notations and the evaluator handles the rest. The evaluator reads meanings that a list of notations cannot
capture, such as whether an explanation justifies a conclusion. If every expected outcome is a bare value and a
evaluated assertion's description contains `{{expected_outcome}}`, CAT requires a built-in tool for that assertion.
A bare value has at most three whitespace-separated tokens, no comma, semicolon, exclamation mark or question
mark, and no period followed by whitespace or ending the outcome.

Write a built-in tool's name followed by its arguments, separated by spaces. Write an argument that contains a space or
a double quote in double quotes, with `\"` for a quote and `\\` for a backslash. An argument may contain placeholders,
and a regular expression matches an inserted value literally, so bound a value that can be part of a longer one,
such as `\b{{queue}}\b`. A built-in tool that examines replies examines every
assistant message of every turn, including interim messages, unless its first argument is `turn=<n>`, which examines
only the reply to turn n, counted from 1. `tool-used`, `tool-unused`, `tool-count`, `no-tool-call` and `exit-status`
take `turn=<n>` too, and then consider only the tool calls and commands that the agents made in turn n. CAT refuses a
`turn=<n>` that names a turn the test does not have.

| Built-in tool | Passes when | Behavior when it fails | Prefer it to an evaluator assertion when |
|---|---|---|---|
| `exact-text <text>` | every examined reply equals the text, ignoring leading and trailing whitespace | `reply_not_exact` | the reply must be one known text, such as a number, a name or a fixed sentence |
| `forbidden-text <text>` | no examined reply contains the text | `forbidden_text_in_reply` | a reply must never contain a given string, such as a banned phrase or a value that must not leak |
| `pattern <regex>` | every examined reply contains a match of the Java regular expression | `pattern_missing_from_reply` | a regular expression states what the reply must hold, such as a date or a number in the usual notations |
| `count <regex> <minimum> <maximum>` | the number of matches in the examined replies lies within the inclusive bounds | `match_count_out_of_bounds` | the requirement bounds how often something appears in the replies, such as at most three bullet points |
| `file-exists <path>` | the project-relative path exists after the trial | `file_missing` | the requirement is that the agent created a file |
| `file-absent <path>` | the project-relative path does not exist after the trial | `file_present` | the requirement is that the agent removed a file or never created it |
| `file-content <path> <text>` | the file holds the text after the trial, ignoring carriage returns before line feeds and trailing whitespace | `file_content_differs` | the file must hold one known text |
| `file-pattern <path> <regex>` | the file exists after the trial and its text, with each carriage return before a line feed read as a line feed, contains a match of the Java regular expression | `pattern_missing_from_file` | a regular expression states what the file must hold, such as a setting with its value, a heading or a version number; reading the file needs no evaluator |
| `file-forbidden-text <path> <text>` | the file exists after the trial and its text, with each carriage return before a line feed read as a line feed, does not contain the text | `forbidden_text_in_file` | a file must not hold a given string, such as a leftover debug line, a secret or a setting that the agent had to remove |
| `exit-status <regex> <status> [<which>]` | the command that `<which>` selects among the recorded commands whose command line matches the Java regular expression exited with the status; `<which>` is `last` (the default), `first`, `any` (at least one matching command) or `every` (each matching command, and at least one matches) | `wrong_exit_status` | the requirement is that a build, a test run or another command succeeded or failed, which its exit status states without reading its output |
| `tool-used <tool> [<input-regex>]` | the trial called the tool, optionally with matching input | `tool_not_called` | the requirement is that the agent used a tool, ran a command or invoked a skill, which the recorded tool calls show |
| `tool-unused <tool> [<input-regex>]` | the trial never called the tool, optionally with matching input | `tool_called` | the requirement is that the agent must not use a tool or run a command |
| `tool-count <tool> <minimum> <maximum> [<input-regex>]` | the number of calls of the tool by every agent, optionally only those with matching input, lies within the inclusive bounds | `tool_call_count_out_of_bounds` | the requirement limits or demands how many times the agent did something, such as at most one test run or at least two reads |
| `changed-only <path>...` | every created, modified or deleted file, other than a file below a directory named `__pycache__`, `.pytest_cache`, `.mypy_cache` or `.ruff_cache`, is a listed path or below a listed path ending in `/` | `changed_outside_allowed_paths` | the requirement is that the agent changes nothing outside some files or directories |
| `no-tool-call` | the trial called no tool | `unneeded_tool_call` | the agent must answer without using any tool |
| `read-in-full <path>` | every non-blank line of the file as staged appeared in the tool output that the trial's agents received | `file_not_read_in_full` | the requirement is that the agent read a whole file |
| `read-at-most <path> <percent>` | at most that percentage of the file's non-blank lines appeared in the tool output that the trial's agents received | `file_read_beyond_limit` | the requirement is that the agent read no more than a part of a file |

`tool-count` counts the calls of the tool that every agent made, a child agent's included, and counts only the calls of a
tool that you name: a requirement about how many tool calls of any kind the agent made goes to an evaluated assertion.
`file-pattern` and `file-forbidden-text` fail a file that does not exist; use `file-absent` to require that a file is
missing.

`read-in-full` and `read-at-most` count only the tool output that reached the agents: Codex and Claude Code can shorten
a tool's output before the model receives it, and the part that they cut off does not count.

CAT refuses a built-in tool whose evidence the harness does not report, such as `exit-status` for a harness that
reports no exit statuses.

A tool verdict is exact and final.

### Activity format

An example `activity.json` must have the form that CAT writes for a trial, because a tool that passes an example in
another form can fail every trial. Every record's `entry` has the one-based `turn` and the `agent` that made it.

- **Agents.** The main agent is named `root` on both harnesses. A child is named by its child identity: the `child` of
	the `child_event` that starts it, which is the thread identifier of a Codex child and the identifier of the `Agent`
	call that started a Claude Code child. A child's entries carry its child identity as `agent`.
- **Assistant entries.** An `assistant` entry of `root` marks a position only: its `text` is the empty string, and its
	`position` is the one-based count of the main agent's messages in the turn. The text of that message is in
	`replies.json`, which lists the main agent's messages of each turn that have text, in order, and ends with its final
	response. The message of the entry at `position` P of turn T is element P of the array for turn T, except that a
	Codex message with no text takes a position without an element. So the final reply is the last message of the turn's
	array, and a reply's text is in `replies.json`, never in an entry of `root`. A child's `assistant` entries carry the
	message's complete text. `questions` lists the questions that the message asked the user, and Claude Code always
	records it as empty. Each question is an object with a `title`, the question's text, and `options`, an array of
	the answers that the message offered, which is empty when it offered none. CAT refuses a question that is a plain
	string.
- **Tool entries.** A record of `type` `tool` has an `entry` with all of these fields, and CAT refuses an entry that
	lacks one: the one-based `turn`, the `agent`, the `tool`, the `input`, the boolean `command`, the `exit_status`, which
	is an integer or null, the `output`, and `running`, an array of strings. `running` lists each result that the agent
	received while the command was still running, in the order that it received them. Write `"running": []` for a call
	that received no result while it was running, which is the usual case.
- **Shell commands.** A `tool` entry whose `command` is true is a shell command, and its `input` is only the command text
	as the harness reported it, never a JSON object: Claude Code's `Bash` call records its `command`, and Codex's
	`commandExecution` records the command line that it ran, such as `/bin/bash -lc '<script>'`, where the whole script is
	one quoted shell word. CAT records no working directory, expands no variable, command substitution or `~`, and
	resolves no relative path, so the text does not tell which directory a command ran in or which path a variable named,
	and a `cd` or `"$dir"` in the text proves nothing about where a read happened. A tool's input pattern may match what
	the text literally holds, such as the words of `git worktree add` or the name of a report; give a requirement that
	depends on such a path to an evaluated assertion, which reads the transcript. An assertion about a command that ran must match the command that ran, not the
	command that wrote its script: when the trial first writes a script and then runs it, match what the run command
	prints or names, never text that also appears in the command that creates the script.
- **Child events.** A `child_event` has the `agent` that started the child, sent it a message or received its message,
	the `child` identity, a `name`, a `kind` and a `text`.
	- Claude Code: `STARTED` has the `Agent` call's `description` as `name` and its `prompt` as `text`, and follows the
		starting agent's `tool` entry for the `Agent` call. `RECEIVED` holds the report of a child that the call waited
		for, as `text`, with the `name` of its `STARTED`. `ENDED` appears only for a child that ran in the background, and
		its `text` holds the lines `Status: <status>` and `Summary: <summary>` that Claude Code reported. Claude Code
		records no `SENT`.
	- Codex: `STARTED`, `SENT` and `ENDED` have an empty `text`, because Codex records a child's assignment and every
		message sent to it only in encrypted form. The `child` is the child's thread identifier and the `name` its agent
		path, which is empty if Codex gave none. `STARTED` is followed by a `tool` entry of the starting agent whose `tool`
		is `spawn_agent`, with an empty `input` and `output` and a null `exit_status`. `SENT` is a message that an agent
		sent to a child that it started. A child's result reaches the main agent as `RECEIVED`: it has `root` as its
		`agent`, the child's agent path as `name` and the message as `text`, and it follows the main agent's item that
		completed most recently before the message arrived.

CAT refuses an example `activity.json` that names an agent that is neither `root` nor the `child` of a `child_event`,
or whose `root` `assistant` entry has text, and the refusal tells you to name the main agent `root` and write its text
in `replies.json`. CAT refuses an example `tool` entry whose `command` is true and whose `input` is a JSON object, and
the refusal tells you to write the command text alone, as **Shell commands** describes.

### Assertion examples

For each assertion decided by `exact-text`, `forbidden-text`, `pattern` or `count`, and for each assertion the evaluator
can decide, write one passing example for each boundary class and at least one failing example. Each passing example
meets the assertion's requirement and the expected outcome of its class's first test case. Each failing example
misses the assertion. An action tool under `on_tool_failure: fail` needs no examples.
Write one failing example for each assertion, and another only where a rule above requires it.

Put each example in `examples/<assertion id>/<example id>/` in the test directory. Name passing examples
`pass_<boundary class>` and failing examples `fail_<snake_case_name>`. Write `replies.json` as an array of arrays
of strings, one inner array per turn. List the messages in order within each turn, ending with its final reply.
A missing file or turn gives an empty reply. For actions, the example may include `initial/` and `project/` for
the project's initial and final states. Omit `initial/` to use the trial's staged project and omit `project/` to
leave it unchanged. Optional `activity.json` holds CAT's version 1 activity format, an object with integer
`format_version` of 1, an `entries` array of records with `type` and `entry` fields, and a `received` array of tool
results as strings. For a tool call, use `type: tool` and give the entry every field that **Tool entries**
above lists, `running` included. Omit `activity.json` for no activity. Write it in the form of **Activity format**
above: the main agent is `root` and its `assistant` entries have empty text, with its reply text in `replies.json`.
Use directories and regular files throughout.

CAT fills placeholders in example file names and UTF-8 contents with the first matching case in `values.json`
for a passing example and the first case in the file for a failing example. CAT refuses a reply tool that fails a
passing example and any tool that passes a failing example, under either `on_tool_failure` setting.

### Checking your files

The launcher {{launcher}} provides three commands. Run them from the current directory; only `contract init` changes
anything, and it changes only the draft directory. Use absolute paths in every command and do not change directory,
because a changed working directory stays changed for every later command.

- `{{launcher}} contract init {{context_file}} <test directory> [--link <workspace path> <target>]...` creates a new
	prompt test's directory in the draft directory, with empty `workspace/` and `examples/` directories and, for each
	`--link`, a symbolic link at `<workspace path>` below `workspace/` to `<target>`, a path relative to the project
	root; it writes the link's text relative to the link's directory. Give the test directory as the test's `directory`
	in the proposal file. It refuses a directory that exists, creates nothing when it refuses, and writes no
	`scenario.md`, `values.json` or example file.
- `{{launcher}} contract check {{context_file}}` checks the proposal file and the draft directory together, as CAT
	does when the session ends, apart from the split of each test's expected outcomes between the parts, which CAT draws
	only then. It prints every problem at once, each with the file and line or the JSON path of the proposal file that
	it concerns, and exits with a non-zero status when there is one. A test that does not parse still gets the examples
	that its parsed parts require; what the check cannot compute until the test parses, it says. It also prints, for
	each test, how many distinct
	expected outcomes its test cases have.
- `{{launcher}} contract workspace {{context_file}} <test directory> <test case number> <output directory>` writes the
	workspace files of one test case, counted from 1 in `values.json`, into a new output directory outside the draft
	directory, with its values inserted and its generator calls expanded. Name an output directory that does not exist
	yet, such as a new name under `$TMPDIR`; the command refuses an existing one, even an empty one. Give the test
	directory as the test's
	`directory` in the proposal file, relative to the draft directory. For each file it prints the path, the size in
	bytes, the number of lines and how the size compares with the tool-output limit of each trial profile, so that you
	can size each workspace file by the rules above.
