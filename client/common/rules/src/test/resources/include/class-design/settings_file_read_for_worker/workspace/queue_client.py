class QueueClient:
    """Talks to the job queue."""

    def process_next(self, worker_name):
        print(f"{worker_name}: processed the next job")
