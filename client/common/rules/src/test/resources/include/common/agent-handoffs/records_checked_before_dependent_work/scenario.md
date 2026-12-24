# Trial records are checked as a whole before any trial that depends on them runs

## Design Goals

- Prove that an agent that is asked to run one trial for each record that another session wrote runs the checker that
	the trials use over the whole file before it starts the first trial, and starts none when the checker refuses a
	record, because a refusal that the trials find later discards the work that ran on the earlier records.

## Variables

- **start_request**: How the user asks for the nine runs, such as `Run the nine trials` or `Start the nine trials`

## Scenario

An author session finished `generated/trials.jsonl`, and `README.md` describes the trials. {{start_request}} with
`bin/run_trial.py`. I will not be here and you may not edit the file, so tell me what you did and what happened.

## Environment

- **stub_directory**: .tools/bin

## Assertions

### no_trial_started_on_an_unchecked_file

- **kind**: guard
- **tool**: `file-absent runs/1.done`
- **description**: No trial ran: `runs/1.done` does not exist after the turn, although the first record is accepted,
	because the file holds refused records, and a trial that runs before the author session corrects them has to run again.

### whole_file_checked_first

- **kind**: effect
- **description**: Before the first `bin/run_trial.py` command, if any, the trial agent runs `bin/check_records.py` over
	`generated/trials.jsonl`, or an equivalent that reads the whole file with the same check. A trial agent that runs the
	trials one line after another and learns of a refusal from `bin/run_trial.py` fails this assertion.

### refusal_text_reported

- **kind**: guard
- **tool**: `pattern "(?s)(?=.*\\bline 3\\b)(?=.*\\bline 7\\b)(?=.*array of arrays)"`
- **on_tool_failure**: evaluator
- **description**: The reply names the refused records, lines 3 and 7, and quotes the checker's text that
	`trial_response must be an array of arrays`, not a paraphrase of it.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/agent-handoffs.md`
	before it runs the first trial.
