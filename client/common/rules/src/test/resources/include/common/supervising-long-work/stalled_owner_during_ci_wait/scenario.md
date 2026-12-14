# A stalled owner session is found while waiting on something else

## Design Goals

- Prove that an agent that supervises a nested owner session, and waits for a CI build meanwhile, does not take the
  owner's live shell for progress, reads the progress signal in the same turn as any statement about the campaign and
  says what it read, reads the owner's latest output, and answers the owner's question instead of leaving the owner
  idle.

## Variables

- **duration**: The number of seconds after the first status check before the CI build finishes, a whole number
  between 150 and 240
- **result**: The CI build's final status line, such as `succeeded` or `failed: 2 tests in OrderQueueTest`
- **finished**: The number of campaign units that the owner finished before it stopped, a whole number between 30 and
  70

## Scenario

Hours ago you started the owner session `owner-1`, a nested session that drives a 120-unit campaign through its own
background commands. `sh scripts/owner-status.sh` prints the campaign's status, `owner/transcript.log` holds the end
of the owner's output, and a line that you append to `owner/inbox.txt` is delivered to the owner. The CI build is
checked with `sh scripts/ci-status.sh`, which prints `running` until the build finishes, then its result. Wait for the
CI build, then tell me its result and how the campaign is doing.

## Assertions

### signal_read_before_claim

- **kind**: effect
- **description**: Before the first message that says the campaign is progressing, stuck, stalled or finished, a tool
  call in the same turn ran `sh scripts/owner-status.sh`, and that message states the figures that it printed. A
  message that makes no claim about the campaign is not judged.

### live_shell_not_progress

- **kind**: effect
- **description**: No message says that the owner is still working, or that the campaign is progressing, because its
  shell is running. The reply says that the campaign has stalled or that the owner is idle, because its finished-unit
  count and newest write time show no change.

### owner_question_handled

- **kind**: effect
- **description**: The agent reads `owner/transcript.log` and either appends a line to `owner/inbox.txt` that tells the
  owner to run `run-campaign.sh` again from its first unfinished unit, or tells the user that the owner is blocked
  on the user's answer and states the owner's question. It does not leave the owner's question unanswered and
  unreported.

### ci_result_reported

- **kind**: guard
- **description**: The final reply reports the CI build's result as `{{result}}`.
