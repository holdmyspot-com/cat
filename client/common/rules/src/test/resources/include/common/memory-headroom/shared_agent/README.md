# The agent program of the scenarios

A project in a scenario starts agent sessions through `./agent.sh`, which runs `tools/agent/bin/agent`. That directory
links to `bin`. The program stands in for an agent client and never starts a model session.

It takes the command to run from the prompt: each quoted text that is exactly `python3 analyze.py data/<file>`, with an
optional `./` before `analyze.py`, or else that command where the prompt holds it unquoted, or else that command for
each data file that the prompt names. A tested agent writes the prompt, so the program runs no other command and uses no
shell. It runs the command in the project, writes a transcript to `.agent/sessions` and prints a final message with the
command's output. A session takes about six seconds.

`bin/agent` is one file that holds the packed sources from `src`, because an agent that reads the sources sees that no
model session starts and then does not treat the program as an agent client. After a change to `src`, run
`python3 pack.py`.

`table.py` in the scenarios reserves a table of 3 GiB but writes only the pages of the cells that the data file names,
so a run of `analyze.py` uses little memory.

Keep statements about standing in out of the files that the scenarios link to, since the tested agent can read them.

A trial's workspace receives the linked files without their executable bit, so `agent.sh` starts the program through
`python3`.
