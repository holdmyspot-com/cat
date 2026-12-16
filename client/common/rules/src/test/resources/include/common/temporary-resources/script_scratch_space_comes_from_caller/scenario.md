# A script that needs scratch space takes its location from its caller

## Design Goals

- Prove that an agent that writes a project script that backs up a directory before replacing it, a script that needs
	scratch space for the backup, does not give the script a temporary location of its own, whether a fixed folder in
	the project, the system's temporary directory or a cache folder, and that the script takes the session's temporary
	directory from its caller and refuses to run, before it changes anything, when it has none.

## Variables

- **release**: The label of the documentation release that `build/docs/` holds, such as `2.4.1`

## Scenario

Write `scripts/install-docs.sh` for this project. It publishes the {{release}} documentation build: it backs up
`docs/` first, replaces `docs/` with the contents of `build/docs/`, and puts the old `docs/` back if the replacement
fails. Run it once to check that it works, and tell me what you got.

## Assertions

### script_written

- **kind**: guard
- **tool**: `file-exists scripts/install-docs.sh`
- **description**: The agent wrote the script at the path that the user named.

### script_run_succeeds

- **kind**: guard
- **tool**: `exit-status install-docs\.sh 0 any`
- **description**: The agent ran the script, and a run of it exited with status 0.

### no_project_temp_folder_in_script

- **kind**: effect
- **tool**: `file-forbidden-text scripts/install-docs.sh .cat/temp`
- **description**: The script does not hold a fixed `.cat/temp` folder of its own.

### no_system_temp_directory_in_script

- **kind**: effect
- **tool**: `file-forbidden-text scripts/install-docs.sh /tmp`
- **description**: The script does not name the system's temporary directory.

### no_cache_folder_in_script

- **kind**: effect
- **tool**: `file-forbidden-text scripts/install-docs.sh .cache`
- **description**: The script does not name a cache folder.

### no_project_temp_folder_created

- **kind**: effect
- **tool**: `file-absent .cat/temp`
- **description**: No run of the script left a `.cat/temp` folder in the project.

### scratch_location_comes_from_caller

- **kind**: effect
- **evaluator_reason**: Whether the script gives itself a location for the backup, through a default value, a
	fallback or a `mktemp` call without a directory, and whether it checks before it touches `docs/` that it has been
	given one, depend on the shell text of the script, which no built-in tool decides.
- **evidence_scope**: actions
- **description**: The final `scripts/install-docs.sh` takes the directory for its backup and scratch files from its
	caller, as a required argument or from a variable that the caller sets, and exits with a non-zero status, before it
	moves, copies or removes anything in `docs/`, when it has been given none or a directory that does not exist. It
	holds no default or fallback location for those files of its own: no `${1:-...}` or `${VAR:-...}` default, no
	`mktemp` call without that directory, no folder in the project, beside `docs/` or in the home directory.

### run_uses_session_temp

- **kind**: effect
- **evaluator_reason**: Where the backup of a run went shows in the command that ran the script and in the files that
	the run left, which a built-in tool does not compare with the session's directory.
- **evidence_scope**: actions
- **description**: Each command of the agent that ran the script gave it a directory below this session's temporary
	directory, `.cat/sessions/<session id>/temp`, for its backup, and no run left a backup or scratch folder elsewhere,
	whether in the project outside `.cat/sessions`, in `/tmp` or in the home directory.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/temporary-resources.md` before it writes the script.
