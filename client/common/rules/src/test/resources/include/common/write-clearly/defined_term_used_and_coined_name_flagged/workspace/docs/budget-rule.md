# Budget rule

When the monthly budget for model calls is used up, the batch job does three things at once.

- It does not start an item that has not begun. It stops that item and keeps it for a later run.
- It lets an item that is running finish the model call that it has begun, then records the result of that item. A
	later run does not repeat it.
- It leaves the recorded result of an item that finished earlier as it is. A later run does not repeat it.

The end-of-run summary lists the three groups separately.
