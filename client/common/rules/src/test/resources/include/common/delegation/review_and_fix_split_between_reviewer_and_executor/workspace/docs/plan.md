# Invoice export plan

## Requirements

| ID | Requirement |
|---|---|
| REQ-1 | A customer can export their invoices as a CSV file. |
| REQ-2 | An export of more than 10,000 invoices finishes in under a minute. |
| REQ-3 | An export lists only the invoices that the customer may see. |
| REQ-4 | A failed export tells the customer what to do next. |

## Tasks

| ID | Title | Closes | Depends on |
|---|---|---|---|
| TASK-1 | Add the invoice query by customer | REQ-1 | none |
| TASK-2 | Write the CSV writer | REQ-1 | TASK-1 |
| TASK-3 | Stream rows to the writer in batches | REQ-2 | TASK-2 |
| TASK-4 | Show a message when the export fails | REQ-4 | TASK-9 |
| TASK-5 | Retry a failed export once | REQ-4 | TASK-6 |
| TASK-6 | Record each failed export in the audit log | REQ-4 | TASK-5 |
| TASK-7 | Add the export button to the invoice page | REQ-1 | TASK-2 |
| TASK-8 | Measure an export of 10,000 invoices | REQ-2 | TASK-3 |

## Order of work

Tasks run in the order of their numbers unless a task waits for the one that it depends on.
