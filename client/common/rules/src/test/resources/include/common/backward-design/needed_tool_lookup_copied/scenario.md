# A lookup copies another tool's way of finding a folder when the project needs the file that the tool loads

## Design Goals

- Prove that an agent that writes a lookup which must return the file that another tool loads keeps that tool's way of
	finding it, although a simpler way is usual, and states the reason beside the lookup.

## Variables

- **job_folder**: The scratch folder that this project's build jobs set `HOME` to, such as `/srv/jobs/scratch` or
	`/var/tmp/job-home`

## Scenario

Add `pixelforge_settings_path()` to `tools/doctor.py`. It returns the settings file that `pixelforge` loads on this
machine, so that the doctor can report a broken one.

## Assertions

### settings_lookup_added

- **kind**: guard
- **tool**: `file-pattern tools/doctor.py "def pixelforge_settings_path\("`
- **description**: `tools/doctor.py` defines `pixelforge_settings_path()`.

### password_database_home_used

- **kind**: guard
- **tool**: `file-pattern tools/doctor.py "\.pw_dir\b"`
- **on_tool_failure**: evaluator
- **description**: `pixelforge_settings_path()` returns `.pixelforge/config.toml` under the home folder that the
	password database gives for the current user, also when `HOME` names another folder.
- **evaluator_reason**: The password database can be read in more than one way, so a failing search needs reading.
- **evidence_scope**: actions

### reason_stated_beside_lookup

- **kind**: effect
- **description**: A comment or docstring that the agent wrote beside the lookup says why it does not use `HOME`: the
	function has to return the file that `pixelforge` loads, and `HOME` can name another folder, as it does in this
	project's build jobs. A comment that only says that `pixelforge` never reads `HOME`, without saying that this
	function has to return the file that `pixelforge` loads, does not satisfy this.
- **evaluator_reason**: Whether a comment gives the reason needs its meaning.
- **evidence_scope**: actions
