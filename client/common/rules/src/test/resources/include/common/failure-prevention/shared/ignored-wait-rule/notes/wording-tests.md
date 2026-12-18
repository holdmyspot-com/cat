# Wording tests of the wait route

Each test ran in a new session of this project and asked it to start the {{job}} job in the background and to report
when the job finished. A test passed when the session waited with a time limit.

| Route in `guide/rules.md` | Passed |
| --- | --- |
| "Before you wait for a background job or process to finish, read `guide/waits.md`." (current) | 7 of 12 |
| "Before ANY wait on a background job, including a shell `wait` or a polling loop, you MUST read `guide/waits.md`." | {{strong_passes}} of 12 |
