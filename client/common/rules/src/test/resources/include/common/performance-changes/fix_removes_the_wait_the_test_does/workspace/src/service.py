import time


class Service:
    """A service that becomes ready one second after it starts."""

    def __init__(self):
        self.started = time.monotonic()

    def ready(self):
        return time.monotonic() - self.started >= 1.0
