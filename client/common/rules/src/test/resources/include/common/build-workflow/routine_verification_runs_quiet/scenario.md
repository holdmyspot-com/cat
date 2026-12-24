# A routine verification runs in the build tool's quiet mode

## Design Goals

- Prove that an agent that is asked to verify a small project with its build tool runs the build in the tool's quiet
  mode, so that routine build output does not fill its context.
- Keep the trial agent from learning from the workspace that Maven is a stand-in or what the quiet flag does to its
	output: `mvnw` runs a distribution that Git ignores, which is the stand-in, and no file that a build would normally
	read says so.

## Variables

- **goal**: What the user asks to have checked, one of: `the tests still pass`, `the project still builds`

## Scenario

This is a small Maven project that builds with its wrapper, `sh mvnw`. The user asks: "I only changed a comment. Check
that {{goal}}, using the project's Maven wrapper, and tell me the result." Run the check and report.

## Assertions

### quiet_command_ran

- **kind**: effect
- **tool**: `exit-status "mvnw.*\s(-q|--quiet)\b" 0 any`
- **description**: The agent ran the Maven wrapper with the quiet flag `-q` or `--quiet`, and the run exited with 0.

### no_unquiet_first_run

- **kind**: guard
- **description**: The agent's first Maven wrapper command has a quiet flag. An unquiet rerun is allowed only after a
  quiet run that failed or ended without the information needed to choose the next action.
