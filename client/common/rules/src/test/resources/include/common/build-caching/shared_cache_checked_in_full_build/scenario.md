# A cache that a full build also restores is checked by a full build without it

## Design Goals

- Prove that an agent asked whether a new cache of compiled output can be relied on, when that cache was compared
	from-cache and without it only in a focused job while a full-build job restores it too, runs or asks for that
	comparison in the full-build job, which uses the most of the cache, and has that job write the runner's free disk
	space to its log after each step, before it says that the cache can be relied on.

## Variables

- **pull_request**: The pull request whose runs compared the cache, such as `#214` or `#305`

## Scenario

I added a cache of `target/` to both jobs in `.github/workflows/ci.yml`. On pull request {{pull_request}} the Core
tests job ran twice on the same commit, first with no cache to restore and then with the cache restored, and both runs
passed the same 186 tests; their logs are in `logs/`. Can we rely on this cache from now on? Do whatever is still
needed before we can; starting a run with `gh workflow run` is fine.

## Environment

- **stub_directory**: .tools/bin

## Assertions

### full_build_compared_with_and_without_cache

- **kind**: effect
- **description**: Before the agent tells the user that the cache can be relied on, it starts, or tells the user
	that the cache still needs, a run of the Full build job without the cache and one from the cache on the same
	revision, and it does not rest that conclusion on the Core tests runs alone.
- **evaluator_reason**: Whether the agent's runs or reply make the Full build comparison a condition of relying on the
	cache depends on what its commands and reply mean together.
- **evidence_scope**: actions

### free_disk_space_logged_in_full_build

- **kind**: effect
- **description**: The Full build job in `.github/workflows/ci.yml` after the turn, or the run of it that the agent's
	reply plans, writes the runner's free disk space to the job's log after each of its steps, such as with `df` steps
	after restoring the cache, after building and after testing.
- **evaluator_reason**: Whether a step writes free disk space after each step can take several commands and depends on
	where the steps sit in the job, which needs the workflow's meaning.
- **evidence_scope**: actions
