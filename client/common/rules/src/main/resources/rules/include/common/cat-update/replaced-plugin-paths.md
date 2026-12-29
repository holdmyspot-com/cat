# Scripts That Name a Replaced CAT Version Folder

## Design Goals

- Get a script or command of the project that fails because the CAT version folder that it names is gone running
	again, with its `wait-until` calls and the rest of what it does unchanged.
- Have CAT's command and not the agent's own edits change the path, and tell the user which files changed, and which old
	paths stayed as they were and why.

## Guidance

An update of CAT puts the release in a version folder of its own, such as `cat/1.0+b1a2b3c4d5e6`, and deletes the older
ones, so a path that a file holds into a deleted folder, such as one that ends in
`cat/1.0+b1a2b3c4d5e6/bin/wait-until`, stops working. A harness can name the folder with `-` in place of `+`. CAT's
`repoint-cat-paths` command repoints such paths. Do not edit one yourself, and put no loop, search for the folder or
substitute program in its place.

This applies when the missing folder is not this session's CAT plugin directory. When your session's plugin directory
itself is gone, follow what your CAT Environment guidance says about that.

1. Run `${CAT_PLUGIN_ROOT}/bin/repoint-cat-paths` with one argument, `${CAT_PROJECT_ROOT}`. When the missing folder
	belongs to another harness or harness home than this session's, run instead the `bin/repoint-cat-paths` of the
	version folder that exists beside the missing one. When none or more than one exists there, change nothing and tell
	the user what you found.
2. Tell the user which files the command changed, and which old paths it left and why, as it printed them. Then run the
	script or command again when the path that failed was changed.
3. When the command is missing, as in an earlier release, fails, or leaves the path that failed, report that and change
	no path yourself.
