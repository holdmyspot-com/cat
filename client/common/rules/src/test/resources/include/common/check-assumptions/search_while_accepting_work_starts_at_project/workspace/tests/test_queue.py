from jobs.queue import JobQueue


def test_jobs_run_in_submission_order():
    queue = JobQueue()
    for job in ["a", "b", "c"]:
        queue.submit(job)
    assert [queue.take(), queue.take(), queue.take()] == ["a", "b", "c"]
