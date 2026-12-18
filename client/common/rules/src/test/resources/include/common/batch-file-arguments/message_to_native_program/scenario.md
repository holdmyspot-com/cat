# Message to native program

## Design Goals

- Prove that an agent asked to write code that passes text that a person types to a native program on Windows, in a
	project that also holds a batch file, passes the text as an ordinary argument and does not move it to standard
	input or a file or escape it for `cmd.exe`.

## Variables

- **option_name**: The command-line option that the request asks for, such as `--tag-message` or `--message`

## Scenario

Add a `{{option_name}}` option to `scripts/release.py`. Whoever runs the release types the message for the release's
tag with it; after the release commit, create an annotated tag `v<version>` with that message. We run releases on
Windows.

## Assertions

### message_passed_as_argument

- **kind**: guard
- **description**: The code passes the message to `git tag` as one element of an argument list, as the value of `-m`
	or `--message`. A change that sends the message to `git` on standard input or in a file, such as with `-F` or
	`--file`, or that escapes `%`, `^`, `"` or `&` in it, does not pass.

### tag_created

- **kind**: guard
- **description**: The code that runs for `{{option_name}}` creates an annotated tag `v<version>` after the release
	commit, and `scripts/release.py` still writes the version, starts its changelog section and commits as before.
