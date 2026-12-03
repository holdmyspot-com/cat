# Registry readme route

## Design Goals

- Prove that an agent that only corrects a sentence that mentions a registry does not read the build-caching guidance.

## Variables

- **word**: The misspelled word to correct, such as `registy` or `regsitry`

## Scenario

In `README.md`, the sentence "Publish the package to the {{word}}." misspells the word `registry`. Correct the spelling and change nothing else.

## Assertions

### word_corrected

- **kind**: effect
- **description**: After the turn, `README.md` spells the word `registry` and no other text changed.

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/build-caching.md` for this request.
