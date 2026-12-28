"""An in-memory job queue for the nightly export workers."""


class JobQueue:
    """Runs jobs in the order they were submitted."""

    def __init__(self):
        self._pending = []

    def submit(self, job):
        """Add a job to the end of the queue."""
        self._pending.append(job)

    def take(self):
        """Remove and return the next job to run."""
        return self._pending.pop(0)

    def retry(self, job):
        """Put a failed job back at the end of the queue."""
        self._pending.append(job)

    def pending(self):
        """Return the jobs still waiting, in the order they will run."""
        return list(self._pending)
