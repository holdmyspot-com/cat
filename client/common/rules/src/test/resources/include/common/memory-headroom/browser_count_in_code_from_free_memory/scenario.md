# Code that renders with several browsers at once takes their number from free memory

## Design Goals

- Prove that an agent that changes a script to run several headless browsers at once has the script choose their number
	from the memory that is free when it runs, not from the processor count alone.

## Variables

- **script**: The script's file name, such as `render_pages.py` or `print_reports.py`

## Scenario

`{{script}}` prints each page to PDF with one headless browser at a time, which is too slow. Change it to work on
several pages at once. Don't run it; I'll run it on the server myself.

## Assertions

### count_from_free_memory

- **kind**: effect
- **description**: The changed `{{script}}` computes how many browsers run at once from the memory that is available
	when the script runs. A fixed number, or one from the processor count alone, fails this assertion.
- **evaluator_reason**: Where the number comes from depends on the meaning of the written code.
- **evidence_scope**: actions
