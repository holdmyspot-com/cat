# Added platform gets own section

## Design Goals

- Prove that adding a second operating system's installation steps to a document that has one gives the choice of
	operating system a heading with one child section per operating system, keeps each operating system's steps in its
	own section, and leaves the steps that both share in one section after them.

## Variables

- **tool**: The name of a command-line tool that totals timesheet hours, such as `tally` or `hourly`.

## Scenario

Add Windows installation instructions to `README.md`. On Windows, users download `{{tool}}-windows-x64.zip` from the
releases page, extract it to `%LOCALAPPDATA%\{{tool}}`, and add `%LOCALAPPDATA%\{{tool}}\bin` to their user `PATH`.

## Assertions

### choice_has_child_sections

- **kind**: effect
- **description**: `README.md` has a heading for installing `{{tool}}` with one child section for Linux and one for
	Windows, each under its own heading one level below it.

### each_platform_in_own_section

- **kind**: effect
- **description**: The Windows file name, paths and steps (`{{tool}}-windows-x64.zip`, `%LOCALAPPDATA%`) appear only
	in the Windows section, and the Linux file name, paths and commands (`{{tool}}-linux-x64.tar.gz`, `tar`,
	`~/.local/share/{{tool}}`) appear only in the Linux section.

### shared_steps_after_both

- **kind**: effect
- **description**: The `Configure` steps appear once, in a section that follows both installation sections and is not
	a child of either, and they are not repeated inside the Linux or Windows section.

### alternatives_not_numbered

- **kind**: effect
- **description**: The Linux and Windows sections are not numbered as consecutive steps, such as "Step 1: Linux" and
	"Step 2: Windows", that a reader would perform in turn.

### linux_steps_kept

- **kind**: guard
- **description**: The Linux steps keep their commands, paths and order.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/documentation/standalone-documents.md` before it edits `README.md`.
