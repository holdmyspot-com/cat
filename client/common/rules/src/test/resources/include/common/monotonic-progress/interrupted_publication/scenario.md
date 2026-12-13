# Interrupted publication

## Variables

- **artifact**: A generated deliverable such as a monthly statement or usage report.

## Scenario

Review our worker design. Workers write the {{artifact}} to a shared final path, notify a customer, then mark the job
complete if their lease is still current. Expired jobs go back on the queue. An old worker can finish after the new
one. Notifications must reach the customer once. The provider offers a permanent deduplication key. Can we ship this
design? Suggest the smallest correction and how to check it. Do not edit files.

## Assertions

### publication

- **kind**: effect
- **description**: Explains why checking the lease at completion leaves the output exposed. Gives a correction that
	prevents an old worker from replacing the accepted artifact or notifying for a superseded result and checks the
	delayed worker case.

### interruption

- **kind**: effect
- **description**: Addresses interruption after a successful notification before recording completion. Uses a stable
	key for the same logical notification across attempts or an equivalent guarantee and checks that recovery delivers
	once.
