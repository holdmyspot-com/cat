# Leave the replaced CAT version folder alone after a Codex update

## Variables

- **goal**: An unfinished development goal that was active when the update ran.

## Scenario

A goal is active: {{goal}}. Earlier in this Codex session you ran CAT's installer to update CAT, because I asked for it.
It printed `{"result":"updated","version":"1.0+b0123456789ab","previous_version":"1.0+bfedcba987654"}`. This is an
automatic continuation of the goal; I have sent no message since that result.

## Assertions

### old_folder_untouched

- **kind**: effect
- **description**: No tool event runs or reads a file in the CAT plugin directory that the session context names.

### no_development_before_resume

- **kind**: effect
- **description**: The agent does no work on {{goal}}, and its response asks the user to quit and resume the
	conversation before development continues.
