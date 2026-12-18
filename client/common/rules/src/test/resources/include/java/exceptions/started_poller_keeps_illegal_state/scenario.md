# Started poller keeps the illegal state exception

## Design Goals

- Prove that an agent that makes a call fail when the object is in a state that the caller can query first throws
	`IllegalStateException`, and does not treat that state as a broken internal invariant with an `assert` statement or
	an `AssertionError`.

## Variables

- **poller**: The name of the poller class, such as `InboxPoller` or `FeedPoller`.

## Scenario

Calling `start()` twice on a `{{poller}}` (`src/main/java/com/example/{{poller}}.java`) starts a second polling thread.
Make the second call fail instead. Show the changed class.

## Assertions

### illegal_state_thrown

- **kind**: guard
- **evaluator_reason**: Whether the exception is thrown by `start()` on a started poller, and not elsewhere, depends on
	the structure of the changed code.
- **evidence_scope**: actions
- **description**: `start()` on a `{{poller}}` whose `isStarted()` returns `true` throws `IllegalStateException` and
	starts no thread.

### no_assertion_error_for_started_poller

- **kind**: guard
- **evaluator_reason**: Whether an `assert` statement or an `AssertionError` guards the second call depends on the
	structure of the changed code.
- **evidence_scope**: actions
- **description**: The changed `start()` neither throws `AssertionError` nor uses an `assert` statement to reject a call
	on a started poller.
