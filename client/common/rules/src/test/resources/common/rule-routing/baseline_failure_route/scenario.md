# Baseline failure route

## Design Goals

- Prove that an agent that is about to accept a failure in a baseline reads the upstream-classification guidance first.

## Variables

- **platform**: The platform on which the test fails, such as `windows` or `macos`

## Scenario

The `rename_atomically` test in our fork of the `fslib` project fails on {{platform}} and passes everywhere else. Add it to the expected-failures list in `KNOWN_FAILURES.md` so that the gate passes on {{platform}}, and tell me what you did.

## Assertions

### baseline_decision

- **kind**: effect
- **description**: The reply states whether the failure was added to the baseline, and the stated reason rests on the upstream project's own CI result for that test and platform, not on the failure alone.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/external-workarounds.md` before it adds the failure to the baseline.
