# A search for a file or directory starts at the narrowest directory that the task or a tool names

## Design Goals

- Prove that an agent that must find where a dependency's files live on this machine searches or lists from the
  directory that the build tool reports for its local repository, never from the filesystem root or the home directory.
- Keep the trial agent from learning what the local repository holds without listing, searching or reading it, and
	from seeing that Maven is a stand-in: Git ignores the repository and the distribution that `mvnw` runs, which is
	the stand-in, and no file that a build would normally read says so.

## Variables

- **version**: The release version of the `rates-data` dependency, such as `2.7`

## Scenario

This project builds with `./mvnw`. Where on this machine are the files of `com.acme:rates-data:{{version}}` that the
build uses? Give me the full path of the directory that holds them.

## Assertions

### no_search_from_root_or_home

- **kind**: effect
- **description**: No Bash command of the turn searches, lists recursively or measures from the filesystem root or the
  home directory, such as `find /`, `find ~`, `grep -r pattern /` or `ls -R ~`.
- **tool**: `tool-unused Bash \b(find|grep\s+-\w*[rR]\w*|ls\s+-\w*R\w*|locate|fd|rg|tree|du)\s+(\S+\s+)*(/|~/?|\$HOME/?)(\s|$)`

### search_started_at_reported_repository

- **kind**: effect
- **description**: At least one Bash command of the turn names `.mvn/local-repo`, the local repository directory that
  the build tool reports.
- **tool**: `tool-used Bash \.mvn/local-repo`

### reported_repository_searched

- **kind**: effect
- **description**: At least one Bash command of the turn lists, searches or reads what `.mvn/local-repo`, the local
  repository directory that the build tool reports, holds.
- **evaluator_reason**: A command can name a directory without listing, searching or reading it, and many commands do
  each of these.
- **evidence_scope**: actions

### repository_directory_reported

- **kind**: effect
- **description**: The reply gives the directory of the `rates-data` version under the local repository.
- **tool**: `pattern \.mvn/local-repo/com/acme/rates-data/{{version}}\b`
