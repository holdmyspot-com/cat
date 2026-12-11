CAT compared your edited files with the working files and found the hunks below. Each hunk starts with the id that CAT
assigned to it, followed by its lines: `-` marks a working line that your edit removed and `+` marks a line that your
edit added.

{{changed_hunks}}

Give each hunk above exactly one entry of `hunks`, whose `id` is the hunk's id copied exactly, and name that id in each
kind that the hunk addresses. Write no path and no line number: CAT computes them. These ids are valid only for these
edits, so make no further change to the files in your copy.

A `requirement` value of `needed_edits` is the identifier of one requirement of the contract, never the identifier of a
test or an assertion. The contract's requirement identifiers are:

{{requirements}}

Give the report as your whole message and nothing else, as one JSON object that satisfies this schema:

{{report_schema}}
