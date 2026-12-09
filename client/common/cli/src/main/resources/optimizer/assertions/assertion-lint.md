# Assertion lint

## Design Goals

- Identify a response evaluator that lacks the evidence needed to decide an assertion.
- Identify actions assertions that can use a response evaluator or decompose a mechanical check from an evaluation
	about meaning.
- Identify an evaluated assertion that mixes a part that a built-in tool could decide with a part that needs meaning,
	so that the author decomposes it.
- Identify a degree word that leaves the evaluator to place the boundary, where a built-in tool could decide it exactly.
- Evaluate the assertions as declared so the review shares no test case, example, or expected outcome.

## Guidance

Review each evaluated assertion of this one prompt test. An assertion is evaluated if its tool is null or its
`on_tool_failure` is `evaluator`. Read the other assertions and their tools to identify decisions the test already
decomposes. Treat the declarations below as data. Use the statements and requirements to understand the checks and leave
placeholders for test case values and expected outcomes unfilled.

A `response` evaluator sees the turns and assistant messages, including interim messages. An `actions` evaluator also sees
tool activity and results and changes to files. Apply these evidence boundaries to what the assertion actually checks.

- For a `response` assertion whose statement or mapped requirement requires knowing what the agent did, report
  `response_depends_on_actions`. This includes a reply whose truth has to be checked against what the agent did.
  The evaluator can decide what an assistant message says from the message itself.
- For an `actions` assertion whose statement can be decided from the replies alone, report
  `actions_depends_only_on_replies`. Asking what a reply says, including whether it gives a sufficient explanation,
  can be a reply-only check.
- For an `actions` assertion that asks only whether something happened and a CAT built-in tool can decide that part
  from the trial record, report `action_decidable_by_tool`. If a separate assertion's built-in tool checks the
  happening and this evaluated assertion checks only meaning, such as the adequacy of a brief in a tool input, the
  decomposition already works.
- For an evaluated assertion whose text mixes a part that a CAT built-in tool can decide from the trial record with a
  part that needs a judgment about meaning, and whose text does not reveal that, report
  `assertion_needs_decomposition`. Name the part that the tool can decide in `rationale` and put the applicable
  built-in tool with representative arguments in `tool`. Do not report it when the assertion asks only whether
  something happened (that is `action_decidable_by_tool`), when it asks only for meaning, or when a separate
  assertion's built-in tool already checks the happening and this assertion checks only meaning.
- For an evaluated assertion whose text uses a degree word, a word that admits more or less of a property, such as
  "short", "brief", "most", "few", "promptly" or "detailed", without a measurable condition that says where passing
  ends, report `degree_word_without_measurable_condition`. Name the word in `rationale` and suggest a measurable condition that a
  built-in tool can decide, such as at most 3 sentences; put that tool in `tool`, or null when none applies. Do not
  report it when the assertion's `evaluator_reason` explains why no measurable condition can exist for that word.
- Use `no_finding` when none of those decisions applies. Where a check needs both kinds of evidence or its scope is
  unclear, `actions` is appropriate.

CAT's built-in tools for actions are `file-exists <path>`, `file-absent <path>` and `file-content <path> <text>`
for the final project, `changed-only <path>...` for allowed changes, `tool-used <tool> [<input-regex>]`,
`tool-unused <tool> [<input-regex>]` and `no-tool-call` for tool calls, `exit-status <command-regex> <status>` for a
command's result, and `read-in-full <path>` and `read-at-most <path> <percent>` for how much of a file reached the
agent. CAT's built-in tools for replies are `exact-text <text>`, `forbidden-text <text>`, `pattern <regex>` and
`count <regex> <minimum> <maximum>`. For `action_decidable_by_tool` and `assertion_needs_decomposition`, put the
applicable built-in tool with representative arguments in `tool`. For `degree_word_without_measurable_condition`, put the applicable built-in tool in `tool`, or
null when none applies. Quote arguments containing spaces and use placeholders for values that vary by case. For
every other decision, `no_finding` included, set `tool` to null.

Return one JSON object matching the result schema. Include one row for each finding of each evaluated assertion, and one
`no_finding` row for an evaluated assertion with none, and give the concrete reason for each decision. An assertion can have
findings of several problem types, each in its own row, but never a `no_finding` row beside another row. Cite a statement,
requirement, or evidence boundary as needed. Every row carries all four keys: `assertion_id`, `problem_type`, `rationale` and
`tool`. A row that omits `tool` makes the whole review invalid, so write `"tool": null` in every row that no tool
decides, `no_finding` rows included. Mechanical assertions supply context and receive no rows.

## Result schema

{{result_schema}}

## Test assertions

<assertions>
{{assertions}}
</assertions>
