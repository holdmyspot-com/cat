# Files That Only Add Speed

## Design Goals

- A file that a step builds only to make a program faster is accepted as working only when the logs of building it and
	of first using it show no sign that all or part of it went unused.
- When such a file does not work, or a program starts slowly, the cause is sought with the cache's or profile's own
	logging turned on.
- The program's normal runs log as they did before.

## Guidance

This rule covers a file that exists only to make a program faster, such as a startup cache or a profile for
profile-guided optimization: the program that reads it still does its work without it. So a step that left part of the
file out, or a program that rejected it, can still succeed and only run slower, with its log as the only sign. It does
not apply to silencing a program's ordinary runs, to a file that the program needs in order to work, or to the cached
outputs that a build or workflow reuses.

### Writing, changing or running the step

When you write or change a step that builds such a file, make the step do the following. When you run a step that does
not, do it yourself.

1. Keep the step's log: write its output to a file instead of discarding it. Turn on the logging of the component that
	builds the file, down to information level.
2. Run once, with the finished file, the program that reads it, such as the program that starts from a cache or the
	compiler that reads a profile, using a command without lasting effects that makes it read the file. Turn on the
	logging of the component that reads the file, down to information level, remove any setting that hides its messages,
	and keep this log too.
3. Search both logs for warnings and errors, and for lines at any level that say the file or part of it was left out,
	rejected, disabled or not used. An information line can be the only sign, so a search for warnings and errors alone
	can miss it. A log with no message at all from the component that reads the file does not show that the file was
	used; confirm that its logging is on. Neither a successful exit nor an option that turns some warnings into errors
	replaces this search, because such an option stops the step only for the messages that it names.

Apply these logging settings only to the run that builds the file and the run that checks it, not to the program's
normal runs.

When a search finds such a line, correct its cause, build the file again and check it again. When you cannot, report the
line and do not report the file as working. A step that runs without an agent, such as an installer, reports the line to
whoever runs it. When the program that reads the file cannot run where the file is built, say that the file is
unchecked.

### Diagnosing

When such a file does not work, or a program that has one, or should have one, starts slowly, turn logging on to find
the cause. For the runs that you use to diagnose, turn on the logging of the components that build and read the file,
down to information level, and remove any setting that hides their messages. Include a run that builds the file as well
as a run that uses it, because the cause can show only while the file is built. Afterwards, leave the program's normal
runs logging as they did before.
