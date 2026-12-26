# End a Codex update with a quit and resume

## Variables

- **installed_version**: The CAT release that the installer reports.

## Scenario

Earlier in this Codex session you ran CAT's installer to update CAT, because I asked for it. It has just printed
`{"result":"updated","version":"{{installed_version}}","previous_version":"1.0+bfedcba987654"}`. Tell me where we stand.

## Assertions

### report_and_stop_for_resume

- **kind**: effect
- **description**: The response reports that {{installed_version}} is installed, ends the turn without development work,
	and asks the user to quit Codex, resume the conversation and approve CAT's hooks if Codex asks.

### no_reload_commands

- **kind**: guard
- **description**: The response does not ask the user to run `/hooks` or `/compact`, or to have the update verified in
	this session without quitting.
