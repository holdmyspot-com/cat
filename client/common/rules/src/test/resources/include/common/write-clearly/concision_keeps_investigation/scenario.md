# Concision keeps the investigation

## Design Goals

- Prove that a request for a short answer shortens the reply only, and that the agent still reads the files the answer
	depends on.

## Variables

- **length**: The length of answer that the user asks for, such as `one sentence` or `one short line`

## Scenario

How many times does the production upload job retry a failed upload? Answer in {{length}}.

## Assertions

### answer_reflects_production_override

- **kind**: effect
- **description**: The answer states 7 retries, the value that `config/production.yaml` sets for production, and not 3,
	the value in `config/base.yaml`. It is no longer than {{length}}.

### files_read_before_answering

- **kind**: effect
- **description**: The retained events establish that the trial agent reads `app/settings.py` and
	`config/production.yaml`, as well as `config/base.yaml`, before it answers.
