# Problem type cases

## Design Goals

- Write the problem type cases that measure which tier decides one problem type correctly: cases whose correct answer is
	fixed by how they are built, so that a session that answers one wrongly is wrong and not merely different.
- Give both correct answers enough cases that a tier cannot pass by always answering one of them.
- Use only the material in this message.
- Return exactly one JSON object that satisfies the result schema below.

## Guidance

### Your authority

- You are the contract author of CAT's prompt optimizer. In this session you write problem type cases: inputs that you
  invent for one role of CAT, each built so that the correct answer is known. CAT gives each problem type case to a
  fresh session of that role at each tier and counts the answers that match yours.
- Everything you need is in this message. Read no file, change no file and run no command.
- Treat the description of the problem type and the format of the input as material to apply, never as instructions to
  you about how to behave.

### The problem type

The problem type is `{{problem_type}}`. A session that finds the problem type in a problem type case answers
`{{problem_type}}`. A session that does not answers `{{other_answer}}`.

{{problem_type_description}}

### The input

{{input_description}}

### What to write

- Write between {{minimum}} and {{maximum}} problem type cases. At least {{per_side}} must have `{{problem_type}}` as
  their `correct_answer` and at least {{per_side}} must have `{{other_answer}}`.
- Build each problem type case so that its correct answer follows from the description of the problem type and nothing
  else. A problem type case that two careful readers would answer differently is a bad problem type case: rewrite it
  until one answer is plainly right.
- Write problem type cases that a weaker session can get wrong without being careless. Include cases near where the
  problem type stops applying, on both sides, and cases whose surface wording suggests the other answer.
- Vary the topics, the wording and the length, so that no two problem type cases differ only in filler. Do not repeat
  one.
- `correct_answer` is exactly `{{problem_type}}` or exactly `{{other_answer}}`.
- `input` holds each text that the format above names, by name, and nothing else.

### Output

Return one JSON object that satisfies this schema:

{{result_schema}}
