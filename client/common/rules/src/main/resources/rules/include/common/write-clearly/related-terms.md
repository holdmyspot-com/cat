# Clear Writing: Terms for Related Items

## Design Goals

- Let a reader compare the members of a set by their names alone, without working out why one name differs in kind from
  the others, wherever the names appear: a report, a table, a user interface, a command's options or code.

## Guidance

When you write or review two or more names that a reader sees together or that name members of one category, read them
as a set before you settle any of them. This covers section headings, table rows and columns, scenario or stage names,
options and flags, statuses, and identifiers. Check that they are one family: each name answers the same question about
its item and has the same grammatical form.

Name the question that the set answers, for example “how likely is this outcome?” or “which step comes next?”, then
give every member a name that answers it. Use the same word for the same thing wherever it recurs, and do not use one
word for two different things. When you add a member to an existing set, take its form from the members that exist.

A name that answers a different question than its neighbors signals one of two problems. Either the item is not a
member of the set, or its name is wrong. Decide which: rename the item to fit the family, or move it out of the set and
say what it is.

Keep what each original name told the reader. Before you rename a member, write down what its name asserted, including
any comparison with a reference such as an expected date, a commitment or a target, and check that the new name still
asserts it. A family that fits the names but drops a distinction is worse than the mismatch, so choose another family.
Do not replace an evaluative name with a neutral position on a scale unless the evaluation was not meant.

For example, “Best-case scenario”, “Expected delivery” and “Worst-case scenario” mix two scenarios with a quantity.
“Expected delivery” does not say it is the middle case, and a reader has to infer that it sits between the other two.
Write “Best case”, “Expected case” and “Worst case”, which keep the meaning: the outcome if things go well, as planned
and badly. Do not write “Earlier delivery”, “Expected delivery” and “Later delivery”. Those names fit as a family, but
they only place the dates in order. They no longer say that one outcome is early and another late against the expected
date, and that was what the original names meant.

## Renaming a Term and Coining One

A rename touches every sentence that uses the old word, and a find-and-replace cannot judge those sentences. After you
rename a term, reread each changed sentence in its context. Check three things: it is still grammatical, because the old
word may have been a verb or may have sat in a phrase that no longer fits; it still says what it said before; and the
section does not now use the new word and the old one for the same thing. Search for the old term again when you finish,
and explain each hit that remains.

Before you name a role, a set of items or a kind of record, look for a word that already denotes it. Use that word. Do not
add a second name for one thing, such as “question” and “statement” for the same assertion. Do not let one word cover
two things, such as “case” for both a prompt test case and a record that a check was tuned on. When a new role does the
same job as an existing one, give it the existing role's name, and tell the reader which job it is doing.

Define a coined term where it first appears, in one clause that says what it is and how it differs from its nearest
neighbor. A term that names a set, such as “seen” and “unseen” items, also says who saw them and when.

When a new thing is a kind of an existing thing, build its name from the existing term: keep the head noun and add a
qualifier, as in “assertion evaluator” beside “evaluator”. Coin an unrelated word only when the thing belongs to no
existing family of names, and say in one clause why no existing word fits.

Before you rename, count how many places use the old word and what each use denotes. A word that already denotes another
thing in the project, such as “evaluator” for an installed harness, collides with the new meaning: settle which concept
keeps the word, and migrate the other one to a different word everywhere, not only where you are working.

State a rename's scope before you start: prose, agent names, code identifiers, and stored or persisted names such as
file fields, folders and state values. Persisted names change what existing data means, so decide them separately, keep
a reader for the old name until the data is migrated, and make that a work item of its own, apart from the prose rename.

After a rename that an agent carried out, check its report against the repository: search for the old term yourself and
read a sample of the changed sentences, because an agent's claim that nothing remains does not show it.

Qualify a generic name with the domain or subject it works on, so that a reader outside the work knows what it relates
to: “prompt approach ranker” rather than “approach ranker”, “trial failure classifier” rather than “triage”. Qualify it
with the thing it acts on, such as the assertion for an evaluator, and not with how it is implemented.

When a message introduces or renames several related terms, say how they relate before asking the user to approve them:
which one contains or produces which, and which ones are the same thing seen from two sides. A list of definitions does
not show the relationships, and a reader who cannot see them cannot judge the names.

A name or a definition lists every part of what it names. If a trial runs under a model and an effort, a phrase such as
“the model a trial runs under” leaves one part out; write “model and effort”, and reuse that phrase everywhere.

After a rename, check again the names that you proposed earlier and have not yet applied. The new word can make one of
them collide with it, repeat it or no longer fit its family, and the user may ask whether the remaining proposals still
stand.

