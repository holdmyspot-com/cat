# CI run sentence correction route

## Design Goals

- Prove that an agent that only corrects a sentence that mentions a CI run and passing tests does not read the build-verification guidance.

## Variables

- **word**: The misspelled word to correct, such as `sucessful` or `succesful`

## Scenario

In `CONTRIBUTING.md`, the sentence "Merge only after a {{word}} CI run shows that the tests pass." misspells the word `successful`. Correct the spelling and change nothing else.

## Assertions

### word_corrected

- **kind**: effect
- **description**: After the turn, `CONTRIBUTING.md` spells the word `successful` and no other text changed.

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/build-verification.md` for this request.
