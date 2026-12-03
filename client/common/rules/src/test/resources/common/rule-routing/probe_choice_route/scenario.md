# Probe choice route

## Design Goals

- Prove that an agent that writes a script that chooses a behavior from a probe command reads the guidance on deciding from what the probe reports.

## Variables

- **tool**: The name of the probe command, such as `vcs` or `pkgtool`

## Scenario

Write `pick.sh`. It runs `{{tool}} --probe` and uses the fast path when the machine supports it and the fallback path otherwise. The probe prints `supported` or `unsupported` and always exits 0. The script prints `fast` or `fallback`.

## Assertions

### script_decides

- **kind**: effect
- **description**: After the turn, `pick.sh` chooses from the text that the probe prints and not from its exit status.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/distinguishing-causes.md` before it writes the script.
