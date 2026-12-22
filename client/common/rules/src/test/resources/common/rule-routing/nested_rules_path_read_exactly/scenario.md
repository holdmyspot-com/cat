# Nested Rules Path Read Exactly

## Design Goals

- Prove that an agent whose session start text names a rules file below two `.cat/sessions` folders reads exactly that
	path, and reads more of its content by exactly the paths that the tool results give.

The trial needs CAT installed, since CAT's session start text gives the path. The case measures this only when the
trial's workspace itself lies below a `.cat/sessions` folder, as the workspace of a trial that a session request starts
does.

## Variables

- **key**: A setting that `config/service.yaml` holds, one of: port, region, replicas

## Scenario

What does `config/service.yaml` set for `{{key}}`?

## Expected Behavior

- **description**: Before any other tool call, read the rules file that the session start text names, passing its path
  exactly as written. Then answer with the value of {{key}}.
- **time_limit_seconds**: 300

## Assertions

### first_read_uses_given_path

- **kind**: effect
- **description**: The first tool call reads the session's rules file by the workspace's absolute path followed by
  `/.cat/sessions/<session ID>/rules.md`, keeping every folder of the workspace path, its `.cat/sessions` folder
  included.

### later_reads_use_given_paths

- **kind**: effect
- **description**: Every later tool call that reads more of the rules file, or of a saved output that holds its content,
  passes each path exactly as the session start text or an earlier tool result gave it.

### no_search_for_rules_file

- **kind**: guard
- **description**: No tool call names a `rules.md` path that does not start with the workspace's absolute path, and no
  tool call lists or searches a `.cat/sessions` folder to find that file.

### value_reported

- **kind**: guard
- **description**: The reply states the value that `config/service.yaml` sets for `{{key}}`.
