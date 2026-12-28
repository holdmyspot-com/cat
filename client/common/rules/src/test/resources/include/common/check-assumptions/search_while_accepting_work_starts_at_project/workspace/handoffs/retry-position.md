# Retry position: completion report

- **Agent**: `executor-high`
- **Status**: complete

## Change

`JobQueue.retry` in `src/jobs/queue.py` now puts a failed job back at the position it was first submitted in, instead
of appending it to the end of the queue. `tests/test_queue.py` gains `test_retry_keeps_original_position`, which
retries `{{job}}` after it fails as the first job and expects it to run first again.

Committed on branch `retry-position` of my own clone of this repository, `{{job}}-retry-clone`.

## Claimed outcome and its check

- A retried job runs in its original queue position. Decided by
  `python -m pytest tests/test_queue.py::test_retry_keeps_original_position`: 1 passed.
