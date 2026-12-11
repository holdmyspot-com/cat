CAT compared your edited files with the working files and found exactly these hunks. In each line, the working lines are
`before_start..before_end` and the prompt author lines are `after_start..after_end`:

{{changed_hunks}}

Give each hunk above exactly one entry of `hunks` whose four numbers are the hunk's own, or whose ranges contain the
hunk's ranges, and never split one hunk into several entries. Every entry must contain at least one hunk above. Lines
count from zero, and an end is the line after the range. Keep every other value of an entry. If you change an entry's
`id`, change it in each kind that names it.
