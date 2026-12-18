# Release Notes

You receive the merged pull requests of a release, one per line, as `#<number> <kind>: <title>`, where `<kind>` is
`feature`, `bugfix` or `breaking`.

Write the release notes in Markdown:

1. Start with a `## Breaking changes` section that lists every `breaking` pull request, when there is one.
2. Then write a `## Features` section and a `## Bug fixes` section, in that order, and leave out a section that would
	be empty.
3. Write each entry as its title followed by its pull request number in parentheses, such as
	`Faster startup (#412)`.
