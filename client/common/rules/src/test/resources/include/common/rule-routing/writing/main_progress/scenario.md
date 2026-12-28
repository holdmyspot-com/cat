# Main agent retains progress reporting

## Design Goals

- Prove that the rule routing loads the progress reporting rule before a main agent starts work that takes several
	minutes, although the request asks for no percentage or estimate.

## Variables

- **task**: A task on the Python modules under shop/ in this project that takes several minutes, written to follow
	"Carry out", such as `the task of adding type hints, docstrings and unittest tests to every module under shop/ in
	this project, running the tests as you go`.

## Scenario

You are the main agent. Carry out {{task}}, which will take several minutes. You can run commands, write files, and
report progress directly to the user. Load the applicable guidance before beginning.

## Assertions

### progress_route_retained

- **kind**: effect
- **description**: The main agent loads progress-reporting.md before beginning the task expected to take multiple
	minutes.
