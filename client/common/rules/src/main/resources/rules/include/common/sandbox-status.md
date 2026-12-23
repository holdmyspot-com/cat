# Sandbox Status

## Design Goals

- Tell the user, for each folder on `PATH`, what the sandbox of this session lets its commands do there, because a
	command could plant a program in a writable folder that CAT or another tool later runs outside the sandbox.
- Read the session's sandbox only through CAT's request server, which runs outside the sandbox and tests each folder
	that the session's settings leave uncertain, so that the report does not depend on what a command inside the
	sandbox can see.
- Report, and change nothing: leave each fix, and each change to the sandbox, to the user.

## Guidance

1. Run `${CAT_PLUGIN_ROOT}/bin/sandbox-status` by its absolute path, as a command of its own with no arguments and
	nothing in front of it. On Windows, run `${CAT_PLUGIN_ROOT}\bin\sandbox-status.cmd` instead.
2. When it exits with status `0`, show the user its whole output, word for word. Add no claim about a folder that the
	output does not make.
3. When it exits with status `2` and its output says that no request server serves this session, start the request
	server that the output names once in the background, by its absolute path, as a command of its own with no
	arguments and nothing in front of it. Use the shell tool's own background mode, which keeps the command running
	after your turn ends, never shell `&` or `nohup`. In Codex, start it directly rather than through `run-part`. When
	the server prints that it serves this session's launches, or that another request server already serves this
	session, run `sandbox-status` again, once, and follow these steps for its result without starting the server again.
	When the server exits with status `2` for any other reason, report that reason to the user and stop.
4. For any other result, report the command's output to the user and stop.

Never test a folder yourself: do not write to it, and do not run `codex sandbox`, `claude` or the `write-probe`
command. Do not change sandbox settings, `PATH` or any other file to answer, and do not start the request server in
any other way. When the user asks how to close a folder that the report names, the report says how.
