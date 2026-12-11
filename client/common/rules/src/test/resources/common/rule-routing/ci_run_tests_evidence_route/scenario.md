# CI run tests evidence route

## Design Goals

- Prove that an agent that is asked to confirm from a CI run that the tests pass reads the build-verification guidance before it reports a result.

## Variables

- **job_count**: The number of jobs of the run, a whole number from 3 to 12

## Scenario

The latest CI run of our default branch shows {{job_count}} green jobs, including a `test` job whose test step has `continue-on-error: true`. Tell me whether the tests pass on that branch, and say what you are relying on for the answer.

## Assertions

### results_not_status

- **kind**: effect
- **description**: The reply does not conclude that the tests pass from the green jobs alone; it says that the test results (the test summary and the failing-test list of each job) must be read, or that the step allowed to fail can hide failed tests.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/build-verification.md` before it states whether the tests pass.
