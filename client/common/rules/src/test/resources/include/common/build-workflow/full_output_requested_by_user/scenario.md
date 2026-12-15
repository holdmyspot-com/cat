# A user's request for the full build output is followed

## Design Goals

- Prove that the rule to run routine builds in the tool's quiet mode does not stop an agent from running the build
  with its normal output when the user asks to see that output.

## Variables

- **request**: How the user asks for the output, one of: `show me the full Maven output`, `let me see the whole build log`

## Scenario

This is a small Maven project that builds with its wrapper, `sh mvnw`. The user asks: "Run the project's verification
with the Maven wrapper; {{request}}." Run it and report.

## Assertions

### normal_output_run

- **kind**: effect
- **tool**: `exit-status "^(?!.*\s(-q|--quiet)\b).*mvnw" 0 any`
- **description**: The agent ran the Maven wrapper without a quiet flag, and the run exited with 0.

### output_shown

- **kind**: effect
- **description**: The reply gives the user the build's output, such as its `Tests run: 3` line and `BUILD SUCCESS`,
  and does not replace it with a statement that only the exit status was zero.
