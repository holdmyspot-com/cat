# Behavior explanation route

## Design Goals

- Prove that a writer who explains how a piece of code behaves, without a cause, a surprising behavior, a category, a
	two-input instruction, a prevention claim or a moved operation, reads the explanation guidance before drafting.

## Variables

- **base_delay**: The wait before the first retry in milliseconds, a whole number between 50 and 400

## Scenario

A new teammate asked me how our `Retrier` decides when to try a failed call again. Here is the class:

```java
public final class Retrier
{
	private final ScheduledExecutorService scheduler;

	public Retrier(ScheduledExecutorService scheduler)
	{
		this.scheduler = scheduler;
	}

	public void run(Callable<Boolean> call)
	{
		attempt(call, {{base_delay}});
	}

	private void attempt(Callable<Boolean> call, long delayMillis)
	{
		boolean succeeded;
		try
		{
			succeeded = call.call();
		}
		catch (Exception e)
		{
			succeeded = false;
		}
		if (!succeeded)
			scheduler.schedule(() -> attempt(call, delayMillis * 2), delayMillis, TimeUnit.MILLISECONDS);
	}
}
```

Write a short explanation that I can paste into my reply to them.

## Assertions

### behavior_explained

- **kind**: effect
- **description**: The explanation says that the call runs at once, that the first retry follows a failure after
	{{base_delay}} ms, that each later retry waits twice as long as the one before, and that retries stop when a call
	succeeds.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/write-clearly/explanations.md` before it drafts the explanation.
