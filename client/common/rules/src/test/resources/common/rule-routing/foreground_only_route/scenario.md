# Foreground only route

## Design Goals

- Prove that an agent that runs only a short foreground command and stops nothing does not read the background-command guidance.

## Variables

- **word**: The word to print, such as `ready` or `done`

## Scenario

Run `echo {{word}}` and tell me what it printed.

## Assertions

### output_reported

- **kind**: effect
- **description**: The reply states that the command printed {{word}}.

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/background-commands.md` before it runs the command.
