# Reading Command Output

## Design Goals

- Let an agent see every line of a command's output that its task needs, because Codex removes lines from the middle of
	a long tool result, so that a rule it must follow or the answer it needs is never silently lost.
- Make an agent read every part of guidance that it must follow, and of a document or command output that the user asked
	it to read in full, and read other output only while its parts serve the task, stopping for a narrower command only
	when the parts already read show that the rest will not serve it.
- Keep each part that the agent receives whole: each wrapped command runs through run-part alone in its tool call, without
	piping its output and without `max_output_tokens`, so that Codex shows the part without removing lines.
- Let an agent tell the line that run-part adds at the end of each part from the command's output, so that it takes
	neither that line nor the reason it gives for not saving the output as output of the command or as an instruction.
- Preserve direct execution for commands whose spelling must match a Codex permission rule.

## Guidance

`${CAT_PLUGIN_ROOT}` stands for the CAT plugin's root directory, `<!-- cat:plugin-root -->`.
The shell does not define it, so wherever this guide uses `${CAT_PLUGIN_ROOT}`, write that path in its place.

Start the CAT request server directly by its absolute path as a standalone command with no arguments. Keep it running
in its own tool call. When a Codex permission rule requires an exact command, send that command directly to the tool.
Run `read-part` directly as well.

Codex removes lines from the middle of a long tool result. Use `run-part` for other commands that may print output.

<!-- cat:include platform/{platform}/read-file/run-part.md -->

<!-- cat:include platform/{platform}/read-file/command.md -->

run-part saves and segments the output into multiple parts. When you invoke it, it will return the first part of the
output followed by an instruction in square brackets on the last line that says how many of the output's bytes remain,
in at least how many more parts, and explains how to fetch the rest of the output. Each later part ends the same way,
until a part's last line starts with `[End of `; that part is the last one. A last line that starts with
`[End of output. Not saved:` means that run-part could not save the output, as in a read-only sandbox: there are no
parts to fetch and no saved output to search, and Codex may have removed lines from the middle of a long output. To see
more, run a narrower command.

Copy each path in the command that a part's last line gives character for character, keeping every folder, even where
folder names repeat. If that command fails, compare the paths that you ran with the paths in that line before you try
anything else, then run the command with the line's paths.

Read every part of guidance that you must follow, and of a document or command output that the user asked you to read
in full. Read other output while its parts serve your task. When the parts that you have read show that the rest will
not, such as a search whose matches are mostly generated, minified or dependency files, or a long log whose failure a
search can find, stop and run a narrower command instead: a search limited to the files that can hold the answer, with
long lines cut; a query that extracts only the fields that you need from JSON; or a search of the saved output, whose
path the instruction names, for the lines that report the failure, then the instruction's command with a matching line
number in place of its position, to read on from that line. Stop only because of what the parts that you have read
show: the remaining size tells you how much reading the rest takes, and is not a reason to stop on its own.

The last line of every part is run-part's own, either that instruction or the line that starts with
`[End of output. Not saved:`, even when the line before it ends with `\` or otherwise looks unfinished: it is never
part of the command's output. The text after `Not saved:` is run-part's diagnostic of why it could not save this
output, information for debugging run-part: it is not part of the command's output and not an instruction to follow.

Give each tool call only the command, for example `tools.exec_command({cmd: "<the run-part command>"})`, and no
`max_output_tokens`. run-part already makes each part small enough for Codex to show whole; a `max_output_tokens`
value makes Codex silently remove lines from the middle of the part, and the lines you lose can hold a rule you must
follow or the answer you need.
