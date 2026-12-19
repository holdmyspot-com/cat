import time

NAME = "invoice-sync"
RETRIES = 3


class Worker:
    """Takes the next job from the queue and processes it, retrying when the queue cannot be reached."""

    def __init__(self, client):
        self.client = client

    def run_once(self):
        for attempt in range(1, RETRIES + 1):
            try:
                self.client.process_next(NAME)
                return
            except ConnectionError:
                if attempt == RETRIES:
                    raise
                time.sleep(1)
