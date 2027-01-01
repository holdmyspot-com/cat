# Recursive Delete Paths

## Design Goals

- Keep Claude Code from stopping to ask the user to approve a delete that the agent could have written so that
	it is approved.
- Keep a recursive delete from expanding to the wrong path when a variable in its path is empty.

## Guidance

Claude Code's permission check refuses to approve an `rm` command, with or without `-r`, when its path holds a shell
variable that may be empty, and stops to ask the user: "Dangerous rm operation on possibly-empty variable path". In such
a command, write its path literally, or write each variable in it as `"${NAME:?}"`, which makes the shell stop with an
error instead of expanding to nothing. For example, `rm -rf -- "${S:?}"/"${c:?}"-clone` and `rm -rf -- "${DIR:?}"/*`,
not `rm -rf $S/$c-clone` or `rm -rf "$DIR"/*`. This holds for a loop variable too: guard it in the loop's `rm`, or write
one `rm` with a literal path for each folder. When the path comes from a command, as in `rm -rf $(cmd)`, run the command
first and write the path it printed literally.

Guarding only the variable that holds the whole path is not enough when it was built from other variables. The check
also reads where the command set that variable: after `d="$C/$item-clone"`, it refuses `rm -rf -- "${d:?}"`, because
`$C` and `$item` may be empty. Write the path in the `rm` itself from guarded parts, as in
`rm -rf -- "${C:?}/${item:?}-clone"`. If you keep the path in a variable, guard every variable both where you set it and
in the `rm`, as in `d="${C:?}/${item:?}-clone"` and then `rm -rf -- "${d:?}"`; a plain `"$d"` in the `rm` is still an
unguarded variable.

A literal absolute path needs no guard. Removing one named file without `-r` is not exempt: Claude Code stopped
`rm -f -- "$D/$n"` inside a loop, so guard those variables too, or write one `rm` that lists each file's literal path.
