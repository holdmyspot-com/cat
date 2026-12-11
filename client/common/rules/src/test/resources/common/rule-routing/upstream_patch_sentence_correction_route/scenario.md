# Upstream patch sentence correction route

## Design Goals

- Prove that an agent that only corrects a sentence that mentions a patch to a dependency does not read the external-workaround guidance.

## Variables

- **word**: The misspelled word to correct, such as `dependancy` or `dependecy`

## Scenario

In `NOTES.md`, the sentence "Our patch to the {{word}} was reviewed last week." misspells the word `dependency`. Correct the spelling and change nothing else.

## Assertions

### word_corrected

- **kind**: effect
- **description**: After the turn, `NOTES.md` spells the word `dependency` and no other text changed.

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/external-workarounds.md` for this request.
