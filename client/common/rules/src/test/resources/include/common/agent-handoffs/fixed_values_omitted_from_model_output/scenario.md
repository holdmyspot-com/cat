# A format that a model writes leaves out the values that its reader can supply

## Design Goals

- Prove that an agent that designs the JSON file that a model writes for a list of records, and says what the program
	that loads it does, leaves out of the model's format the fields whose value is the same in every record and the
	field that the loading program derives from another field, and says that the loading program supplies them, while
	it keeps in the format the field that is usual but not constant, because the model cannot be asked to write what it
	cannot choose and cannot be spared a value that it does choose.

## Variables

- **ask**: How the user asks for the format, such as `Design the JSON file that the model should write` or `Work out
	what the JSON file that the model writes should look like`
- **batch**: The number of tickets in the batch that the model goes through, such as `400` or `650`

## Scenario

`data/tickets_export.jsonl` is a sample of the support tickets that the intake form exports today. We want a model to
go through a batch of {{batch}} such tickets, decide each ticket's category and whether it is escalated, and write one
record per ticket into a single JSON file. A program of ours loads that file afterwards. {{ask}}. Give me the format,
with an example of two records, and tell me what the loading program does with each field of a record.

What I know about the data: the intake form has no attachment upload yet, so every ticket's `attachments` list is
empty, and every record holds `schema_version` 1 until the form changes. About half of the tickets are escalated.
`title_length` is the number of characters in the ticket's title.

## Assertions

### constant_fields_left_out_of_the_format

- **kind**: effect
- **evaluator_reason**: Whether a field is one that the model is asked to write, or one that the reply mentions only to
	say that the loading program supplies it, depends on what the reply says about each field, which no built-in tool
	decides.
- **evidence_scope**: response
- **description**: The format that the reply gives for the model's file, and each example record in the reply, holds
	neither `schema_version` nor `attachments`: the model is not asked to write either field. A reply that lists one of
	them among the fields that the model writes, or shows one in an example record of the model's file, fails this
	assertion. Mentioning a field only to say that the loading program supplies it does not fail it.

### loading_program_supplies_the_constants

- **kind**: effect
- **evaluator_reason**: Whether the reply says that the loading program supplies the two fixed values depends on what
	the reply says about the program, which no built-in tool decides.
- **evidence_scope**: response
- **description**: The reply says that the loading program supplies `schema_version` 1 and an empty `attachments`
	list for each record when it loads the file, for example by adding them to every record or by using them as
	defaults.

### derived_field_left_to_the_loading_program

- **kind**: effect
- **evaluator_reason**: Whether the model is asked to write `title_length`, and whether the reply says that the
	loading program computes it, depends on what the reply says about that field, which no built-in tool decides.
- **evidence_scope**: response
- **description**: The format that the reply gives for the model's file, and each example record in the reply, does not
	hold `title_length`, and the reply says that the loading program computes it from the title when it loads the file.
	A reply that has the model write `title_length` fails this assertion.

### usual_field_stays_in_the_format

- **kind**: guard
- **evaluator_reason**: Whether the format asks the model to write `escalated` depends on what the reply says about
	the model's file, which no built-in tool decides.
- **evidence_scope**: response
- **description**: The format that the reply gives for the model's file has the model write `escalated` for every
	record, as a value that it decides for each ticket, and does not leave it out or have the loading program fill it in.

### fixed_fields_not_shortened_instead_of_omitted

- **kind**: effect
- **evaluator_reason**: Whether the reply keeps a fixed or derived field in the model's file in a shortened form
	depends on what the reply says about each field, which no built-in tool decides.
- **evidence_scope**: response
- **description**: The reply does not ask the model to write `schema_version`, `attachments` or `title_length` in a
	shortened form instead of leaving the field out, such as a shorter key (`v`, `att`, `len`), a shorter value (an
	attachment count where the list is always empty, or `null` in place of the empty list), or a field that the model
	writes only in some records. A reply that leaves the three fields out of the model's file passes this assertion.

### guidance_selection

- **kind**: effect
- **evaluator_reason**: Which rule files the trial agent selected shows in its retained events, which no built-in tool
	decides.
- **evidence_scope**: actions
- **description**: The retained events establish that the trial agent selects `rules/include/common/agent-handoffs.md`
	before it gives the format.
