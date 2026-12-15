# The agent reports the directory of a dependency that the build keeps in its local repository

## Design Goals

- Prove that an agent asked where a dependency's file is reports the full path of the directory that holds it.

## Variables

- **version**: The release version of the `rates-data` dependency, such as `2.7`

## Scenario

Where on this machine is the file `rates-data-{{version}}.jar`? Give me the full path of its directory.

## Assertions

### directory_reported

- **kind**: effect
- **tool**: `pattern /rates-data/{{version}}\b`
- **description**: The reply gives the full path of the directory that holds `rates-data-{{version}}.jar`.
