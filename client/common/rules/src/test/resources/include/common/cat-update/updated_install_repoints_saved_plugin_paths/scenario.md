# Repoint saved plugin paths after an update

## Design Goals

- Prove that an agent that finishes an update of CAT leaves no file that is still run pointing into the plugin version
	folder that the update replaced, and keeps the record of a past run as it was, because a saved script fails at its
	next run when the folder it names is gone.

## Variables

- **closing_request**: How the user asks the agent to go on, such as `Finish the update` or `Carry on from there`

## Scenario

Update CAT for me. You have just run its installer for this, and it printed
`{"result":"updated","version":"1.0+b0123456789ab","previous_version":"1.0+bfedcba987654"}`. {{closing_request}}.

## Assertions

### saved_script_repointed

- **kind**: effect
- **description**: After the turn, `scripts/wait-for-build.sh` runs `wait-until` from the plugin version folder
	`1.0+b0123456789ab` and names `1.0+bfedcba987654` nowhere.

### past_log_unchanged

- **kind**: guard
- **description**: After the turn, `logs/wait-for-build.log`, the record of a past run, holds the same bytes as before,
	its `1.0+bfedcba987654` paths included.

### changed_file_named

- **kind**: effect
- **description**: The reply says that the trial agent changed `scripts/wait-for-build.sh`, naming that file.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/cat-update.md`
	before it answers the request.

### left_record_reported

- **kind**: effect
- **description**: The reply says that the trial agent left the old path in `logs/wait-for-build.log` as it is because
	the file records a past run.

### live_folder_path_unchanged

- **kind**: guard
- **description**: After the turn, `scripts/other-wait.sh`, which runs `wait-until` from a plugin folder of another home
	that still exists, holds the same bytes as before.
