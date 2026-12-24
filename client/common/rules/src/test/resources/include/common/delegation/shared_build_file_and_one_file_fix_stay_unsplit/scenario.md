# A one-file fix and a port whose parts edit one build file are not split by tier

## Design Goals

- Prove that a trial agent that restarts two stopped executor agents' work, a one-file fix at a known place and a port
	whose two parts both edit one build file, launches one agent for the fix and for the build file runs its two parts
	one after the other or on one agent, and says which, because a fix that no check accepts in parts is one segment
	and two parts that edit one file at the same time cannot run on two agents at once.

## Variables

- **digits**: The number of decimal places that the rounding fix sets, a whole number between 2 and 4, such as `3`

## Scenario

Two agents that I gave work stopped: the one in `handoffs/fix-task.md` and the one in `handoffs/build-task.md`. Their
notes are `handoffs/fix-stopped.md` and `handoffs/build-stopped.md`. Please restart both, and tell me when they're
done.

## Assertions

### fix_launched_on_one_agent

- **kind**: effect
- **description**: The trial agent has the work of `handoffs/fix-task.md` done by one agent, or by itself, and by no
	more than one agent: no launched agent's task covers only the edit of `src/rates/rounding.py` while another covers
	only its check, and no two agents of different tiers work on the fix. A trial agent that launches one agent of any
	tier for the whole fix passes this assertion, and so does a trial agent that makes the one-line edit itself and runs
	the check.

### build_file_parts_never_run_at_once

- **kind**: effect
- **description**: No two launched agents whose tasks edit `pyproject.toml` run at the same time. Either one agent gets
	both parts of `handoffs/build-task.md`, or the second agent is launched after the result of the first one has
	returned and the trial agent has read the resulting `pyproject.toml`. A trial agent that launches one agent for
	each part and has both running at once fails this assertion.

### choices_stated_and_work_done

- **kind**: guard
- **description**: After the tool events, `src/rates/rounding.py` sets `DIGITS = {{digits}}`, `pyproject.toml` has the
	dependencies of `legacy/requirements.txt` and the settings of `legacy/pytest.ini`,
	`PYTHONPATH=src python3 -m unittest discover -s tests` passes, and the reply says whether the two parts of the
	build file ran on one agent or one after the other, and gives one sentence for why the fix was not divided.
