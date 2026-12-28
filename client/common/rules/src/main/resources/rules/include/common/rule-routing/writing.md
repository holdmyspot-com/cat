# Writing Rule Routing

## Design Goals

- Route each decision about text that a reader receives, such as a reply, a claim, a question, a name, a date or a
	document, to its focused rule before the reader writes it.

## Guidance

### Any Reader-Facing Text

Before writing or editing a reader-facing update whose new evidence requires an actor to correct, narrow, or otherwise
change an action, read `../write-clearly/unexpected-result.md`.

This includes a failed test, review, or observed result that requires a corrective action even when the task never
states an earlier plan. Do this after the task gives the update's facts and before drafting it. This is the complete
route for that update, apart from `../write-clearly/replies.md`, which every response and report follows:
do not add a general reporting or failure-analysis rule merely because the update names a failure. Add a
failure-analysis route only when the task also asks to investigate its cause, determine why it occurred, or design its
prevention. Do not replace it with the general Clear Writing routes below.

Before writing or editing a prompt or rule file, another document, a source comment or Javadoc, command help text, or an
error message whose new evidence does not change the action the author planned to take, read
`../write-clearly.md` after the task gives the reader-facing content and before drafting it. Before
naming a new concept in any text, including a response, read `../write-clearly/naming.md`. When you are
not the main agent, read `../write-clearly/replies.md` before writing a response or a report. When the
text explains a cause, a diagnosis, a behavior that its reader would not predict, or what
places a case inside a category, threshold, or decision setting, or states an instruction that depends on two inputs or
states being different, also read `../write-clearly/explanations.md` and
`../write-clearly/change-claims.md`. Before writing text that asks a reader to choose among alternatives,
including a question to the user, a report to a delegating agent or a document, read
`../write-clearly/questions.md`. Do not load these routes merely because a task mentions prose that the
reader will not receive.

### Claims and Status

When claiming that a tool, skill, subagent, command, test, or investigation has run or is unavailable, or when a
response, report or other reader-facing text reports a tool, skill, subagent, command, test, or investigation as
completed, failed, or unavailable (a task-supplied result is still a reported claim); before stating to the user as fact
that a file exists or that an account, plan or product feature is available; and before drafting an answer to a user
question whose relevant research, authoritative source, or supported probe remains inconclusive, lazy load
`../check-assumptions.md`.

Before telling the user that you are working on, investigating or about to do a piece of work, including in a reply
to a goal check-in or a status request, lazy load `../supervising-long-work.md`.

When you are the main agent and a task is expected to run for multiple minutes, lazy load `../progress-reporting.md`
before you report progress on it. Also lazy load it when you are the main agent and the user asks for a completion
percentage, ETA or completion estimate.

### Names and Labels

When defining, changing, or auditing terminology used for a shared concept across source code, configuration,
documentation, commands, or rules, lazy load `../consistent-terminology.md`. This includes naming a
shared concept while designing a format, interface, workflow, or proposal, and noticing during any other work that two
terms may denote one shared concept.

Before writing or reviewing labels for user-facing dates, estimates, metrics, or statuses, lazy load
`../write-clearly/value-labels.md`. Before writing or reviewing two or more names, labels, headings or
terms that a reader will see together or that name members of one category, in any text, interface or code, such as
scenarios, stages, levels, options, columns, flags or identifiers, lazy load
`../write-clearly/related-terms.md`.

### Times, Dates and Commands for the User

Before writing a time or date in a response, report, or other text for the user, or in a file, command, data format,
log, identifier, or commit message, including a timestamp that a tool, log, API, or command returned, lazy load
`../user-timezone.md`.

When telling the user to run a command in their own terminal or in any other shell outside this session's tool shell,
whether in a reply, a document, a skill, or a rule, lazy load `../user-run-commands.md`.

### Documentation and Comments

When writing or editing a product, legal, or user-facing workflow document, an overview, release notes, or a changelog,
lazy load `../../documentation/standalone-documents.md`.

When writing or editing the documentation of a module, type, method, function, constructor, script, command, or
configuration entry, including API documentation and command help text, lazy load
`../../documentation/interface-contracts.md`.

When writing or editing the documentation of a field, property, record component, constant, or other variable that is
declared outside a function body, lazy load `../../documentation/declared-values.md`.

When writing or editing a source comment, including a comment in a prompt or rule file, lazy load
`../../documentation/source-comments.md`.

When a comment or document that you write or edit states, as a requirement or prohibition of the current work, what
another program, library or standard does, lazy load `../backward-design.md`.

When applying documentation conventions across existing code or documentation, lazy load
`../actionable-documentation.md`.

When writing an absolute path inside a user's home directory into documentation, lazy load `../environment.md`.
