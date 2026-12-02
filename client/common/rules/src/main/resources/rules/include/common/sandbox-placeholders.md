# Sandbox Placeholder Entries

## Design Goals

- A list of files for a commit, a release or a question to the user names only files that belong to the project, so
	that the user is not asked about, and the agent does not commit, entries that the command sandbox created.

## Guidance

This rule applies before you stage or commit files, or list untracked or modified files that a commit or release will
include or leave out, in a report or in a question to the user.

A command sandbox protects some paths from writes, such as shell startup files (`.bashrc`, `.profile`, `.zshrc`), Git
and tool configuration (`.gitconfig`, `.gitmodules`, `.ripgreprc`, `.mcp.json`) and editor or harness folders
(`.vscode`, `.claude`). On Linux it mounts an empty file or a null device over each such path, and creates an empty
placeholder where the path does not exist. Inside the sandbox `git status` therefore lists those placeholders as
untracked files, although they are not project files and exist only in the sandbox.

Before you list untracked files, drop every entry that `findmnt --mountpoint <path>` reports as a mount point and every
empty entry that the sandbox's write-denied path list names. Never stage or commit them. Mention one only when it holds
real content.
