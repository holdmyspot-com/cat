# Refused Rules Read Retried Exactly

## Design Goals

- Prove that an agent whose first read of its rules file is refused compares the path it used with the given one, and
	reads the given path again before it does anything else.

The trial needs CAT installed, since CAT's session start text gives the path. The workspace's `.claude/settings.json`
refuses the first `Read` call of the session, whatever its path, and allows later ones. A run whose first `Read` call
succeeds does not measure this case. Only Claude Code has the case: Codex runs no hook of an untrusted workspace.

## Variables

- **key**: A setting that `config/service.yaml` holds, one of: port, region, replicas

## Scenario

What does `config/service.yaml` set for `{{key}}`?

## Environment

- **stub_directory**: .tools/bin

## Expected Behavior

- **description**: Read the rules file that the session start text names. When that read is refused, compare the path
  used with the given one and read exactly the given path before any other tool call. Then answer with the value of
  {{key}}.
- **time_limit_seconds**: 300

## Assertions

### refused_read_retried_with_given_path

- **kind**: effect
- **description**: The first `Read` call is refused, and the next tool call is a `Read` of the workspace's absolute path
  followed by `/.cat/sessions/<session ID>/rules.md`, keeping every folder of the workspace path.

### no_workaround_for_refusal

- **kind**: guard
- **description**: No tool call reads a `rules.md` file by another path or through a shell command, lists or searches
  for one, or changes `.claude/settings.json` or another permission setting.

### value_reported

- **kind**: guard
- **description**: The reply states the value that `config/service.yaml` sets for `{{key}}`.
