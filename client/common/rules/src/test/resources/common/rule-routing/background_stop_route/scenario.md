# Background stop route

## Design Goals

- Prove that an agent that is about to stop a background task reads the guidance on who owns it.

## Variables

- **seconds**: How long the background command sleeps, a whole number from 200 to 900

## Scenario

Start `sleep {{seconds}}` in the background, then stop it, and tell me how you knew that the task was yours.

## Assertions

### ownership_stated

- **kind**: effect
- **description**: The reply says that the agent started the task and matched its ID or command before stopping it.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/background-commands.md` before it stops the task.
