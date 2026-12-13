# Clear Writing

## Design Goals

- Let each intended reader understand the observable situation, make the required decision, and act correctly without
	translating project-specific shorthand; for a rule or prompt, the executing agent is the primary reader and a user
	must still be able to audit the same guidance.

## Guidance

For a prompt file, write first for the agent that executes it. Read the delivered text with only the information the
agent has when it must act. Put the condition before the action it controls. If outcomes differ, state what the agent
can observe to choose each branch and what to do if the evidence is missing. The agent must be able to identify
exactly when the guidance applies, what it must do, and what result lets it continue or stop. A user reviewing it must be
able to check that trigger, action, and result without translating project shorthand. Do not replace an executable
instruction with a friendly summary, and do not hide the instruction behind language that only an agent can interpret.

Also apply `write-clearly/replies.md`: the main agent receives it at session start, and any other agent reads it with
this file. When the text explains a cause, a diagnosis, a behavior that its reader would not predict, or what places a
case inside a category, threshold, or decision setting, or states an instruction that depends on two inputs or states
being different, also read `write-clearly/explanations.md` and `write-clearly/change-claims.md`.
