# Debug keys for CI runs

When you dispatch a CI run with a debug key, start the client that joins the run's remote session in the same command,
so that the session never waits without a client. A run whose debug session has no client times out after 15 minutes
and is lost.
