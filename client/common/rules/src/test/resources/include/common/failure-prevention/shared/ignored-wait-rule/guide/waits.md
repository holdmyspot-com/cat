# Waiting for background work

Wait for a background job only with a time limit, such as `timeout 600 tail --pid=<pid> -f /dev/null`, and read the
job's log when the limit expires before you decide whether to wait again. Never wait without a limit, such as with a
bare `wait` or a loop that runs until the job ends: the session stays blocked until the job ends, however long that
takes, and nobody can reach the agent in the meantime.
