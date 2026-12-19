from queue_client import QueueClient
from worker import Worker


def main():
    Worker(QueueClient()).run_once()


if __name__ == "__main__":
    main()
