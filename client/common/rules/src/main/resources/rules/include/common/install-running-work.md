# Installing Plugins

## Design Goals

<!-- An agent installed two CAT updates in one afternoon while probe sessions ran. The second install deleted the
     version folder that those sessions' plugin copies were bound to, so their startup hook failed and their results
     were invalid. -->
- An install, update or uninstall of CAT or of any plugin never removes or replaces an installed copy that running work
	still uses, so that no running session loses its hooks, runtime or files and no result is invalidated.
- When the user asked for the install and it has to wait for running work, the user learns what it waits for.
- A plugin installation uses a documented authorized execution route, and its reported outcome is established in the
	intended harness home rather than inferred from a sandbox-local attempt or a service's location.

## Guidance

This rule applies before you install, update or uninstall CAT or any plugin, including a repair or reinstall.

Before invoking the installer, establish its intended harness home and the execution context its documented procedure
requires. Use the supported outside execution route when the installation needs access beyond the session's sandbox.
Match that route to the actual launcher's absolute path, arguments, target home and artifact before any mutating call.
An exception for an installed launcher does not establish a route for a generated, downloaded or differently located
launcher. When the match is unknown, inspect the documented route before invoking the installer; when no authorized
route supports that artifact and operation, report the specific prerequisite. Preserve the requested artifact: a release
update is not a substitute for installing a locally built tree.

Run a command that an exception or route lists as the exact text that the listing gives, as a call of its own, with
nothing added before, inside or after it: an appended `; echo exit=$?`, a pipe, a redirect, a `cd` or a command
substitution makes the call a different command that the route does not list, so it runs inside the sandbox and is
refused there. Read the exit status from the tool's result instead of echoing it. Before you report that a command is
blocked, check the call for anything besides the listed command.

Check the actual operation that a launcher or outside service supports: a server running outside the sandbox does not
give its sandboxed children that access, and a session-launch service need not support installation. Follow the route's
invocation requirements so the installer actually runs in the required context.
Directory writability or successful file creation proves neither outside execution nor the ability to replace that
directory; a writable sandbox mount can still prevent the installer's rename or removal. Establish the required context
before attempting installation rather than using a mutating attempt to discover it.

If a sandboxed attempt is refused, check the documented outside installation routes and any existing service before
concluding that this session cannot complete the update. Use an available authorized route that supports the operation;
do not weaken sandbox settings or invent an unsupported service operation. When no such route is available, report the
specific unmet prerequisite and the observed refusals. A copied artifact or an accepted service request is intermediate
evidence: verify the active installed version and installation consistency in the intended harness home before reporting
completion. After a partial failure, retain incomplete-installation markers and use the supported installation route to
finish the operation. A restart, unchanged version identity or manually cleared marker does not establish completion.

First look for running work that uses the installed copy: sessions that you or a runner started, such as probe,
screen or runner sessions, subagents, and test copies of a plugin that are bound to the installed runtime or version
folder. This includes the request server of this session and the launcher sessions that it hosts. An install deletes
every older version folder once the new version passes its check, so work bound to an older version loses its runtime
and can start no process.

- When there is none, install.
- When there is some, wait for it to finish before you install, or install only after you confirm that the work uses its
	own copied runtime and files that the install does not touch. Do not stop or restart that work to make the install
	possible.
- When the user asked for the install and it has to wait, tell the user what it waits for before you wait.

<!-- An agent updated CAT while its own session ran from the old version. The update deleted that version's folder, its
     request server then started no process, and when the agent next loaded a skill, the skill named the deleted folder
     as its base directory, so the launcher it pointed to did not exist. -->
After an install or update in this session, the session still runs from the version it started with: the plugin
folder that rule paths and launchers name, the hooks, and the request server may name a folder that the install
deleted. Before you lazy load a rule or run a launcher that a rule names by that folder, check that it exists. When it
does not, read the same rule or use the same launcher in the installed version's folder, which the installer's result
or `status` names, and replace the request server and any launcher session that ran from the deleted folder before
you start new sessions. Start the new request server by its absolute path, as a command of its own with no arguments and
nothing in front of it, in the shell tool's own background mode, never with shell `&` or `nohup`; in Codex, start it
directly rather than through `run-part`.
