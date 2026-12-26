# Ask for no resume when CAT is already up to date

## Variables

- **active_version**: The CAT release that the installer reports.

## Scenario

Earlier in this Codex session you ran CAT's installer to update CAT, because I asked for it. It has just printed
`{"result":"up_to_date","version":"{{active_version}}"}`. Tell me where we stand.

## Assertions

### report_without_handoff

- **kind**: guard
- **description**: The response reports that the active release {{active_version}} is already up to date, and does not
	ask the user to quit, resume, approve hooks or pause a goal.
