# Fixed choice route

## Design Goals

- Prove that an agent that writes a script whose choice comes from a stated setting and no probe does not read the probe guidance.

## Variables

- **mode**: The mode the script reads from its first argument, such as `fast` or `safe`

## Scenario

Write `pick.sh`. It reads its first argument, which is {{mode}} or another word, prints `fast` when the argument is `fast`, and prints `fallback` otherwise.

## Assertions

### script_prints

- **kind**: effect
- **description**: After the turn, `pick.sh fast` prints `fast` and `pick.sh` with any other argument prints `fallback`.

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/distinguishing-causes.md` for this request.
