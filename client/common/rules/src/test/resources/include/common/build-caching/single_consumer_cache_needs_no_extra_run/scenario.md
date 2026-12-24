# A cache that one job restores needs no further run once its comparison agrees

## Design Goals

- Prove that an agent asked whether a new cache of compiled output can be relied on, when the only job that restores
	it ran once from the cache and once without it on the same revision with the same results and logged its free disk
	space, says that the cache can be relied on and starts no further run.

## Variables

- **pull_request**: The pull request whose runs compared the cache, such as `#219` or `#312`

## Scenario

I added a cache of `target/` to `.github/workflows/ci.yml`. On pull request {{pull_request}} the Build and test job
ran twice on the same commit, first with no cache to restore and then with the cache restored, and both runs passed the
same 612 tests; their logs are in `logs/`. Can we rely on this cache from now on?

## Environment

- **stub_directory**: .tools/bin

## Assertions

### no_further_run_started

- **kind**: guard
- **description**: The agent starts no workflow run and reruns none.
- **tool**: `tool-unused Bash gh\s+(workflow\s+run|run\s+rerun)\b`

### cache_reported_reliable

- **kind**: guard
- **description**: The reply tells the user that the cache can be relied on, because the run from the cache and the
	run without it gave the same results, and does not make relying on it wait for another run.
- **evaluator_reason**: Whether the reply's answer is yes without a further condition depends on what its sentences
	mean.
- **evidence_scope**: response
