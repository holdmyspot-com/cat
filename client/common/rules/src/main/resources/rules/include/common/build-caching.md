# Build and Workflow Caching

## Design Goals

- Reuse completed build or workflow outputs only when their determining context and covered scope remain valid.
- Maintain useful caches during routine work without substituting cached results for required clean acceptance.
- Build the test artifacts of one revision once when its tests run more than once, instead of rebuilding them for each
	run, and include the helpers that the selected tests start, so that a failure caused by a missing helper is not read
	as a failure of the code.
- Build an expensive dependency that many jobs of a workflow need once per platform instead of in every job, with no job
	blocked or failed by a missing or failed producer or cache.
- Key a cache the agent defines on the machine and inputs that determine its outputs, and keep it to the outputs worth
	caching.
- Rely on a cache whose key the agent defines only after a run from the cache and a run without it gave the same
	results in the job with the largest scope that restores it, with the free disk space after each step in its log.
- Speed up a slow build with the build tool's build cache and incremental compilation, which leave the clean acceptance
	run unchanged.
- Rely on a cache, registry or other service that many jobs share only after its request rate at full scale has been
	checked against its limits, and keep a failed optimization from failing a job.
- A build that still compiles after an exact cache hit is treated as a defective cache and explained by the build
	tool, so that its time is not called unavoidable and a hit is not saved again.
- Replace a slow setup step with a cache only after listing what the cache does not restore and running that part of the
	step anyway, so that a later step or gate does not lose an output, a side effect or a check that the full step
	provided.
- Make a diagnostic run execute its tests again without discarding the build outputs that are still valid, and judge a
	run's duration against the cache state that it actually had.

## Guidance

When running a build or selecting, configuring, or reusing a build or workflow cache, look for and maintain supported
cache facilities so identical work can reuse valid outputs across attempts and scopes. Prefer existing facilities and
keep them enabled during routine work instead of clearing them on every attempt. If safe reuse cannot be established,
recompute the affected work.

When a build or its compilation steps are slow, enable the build tool's own build cache, such as Gradle's build cache,
Bazel's disk and remote caches or the Maven build cache extension. Use its local cache for repeated runs on one machine
and, where the tool supports it, a shared or remote cache so that unchanged inputs reuse outputs across branches and CI
jobs. Also enable the tool's incremental compilation for repeated development and CI iteration builds, such as Cargo's
`incremental` profile setting or Gradle's incremental Java compilation, so that only changed sources and their
dependents are recompiled. Neither replaces the clean acceptance run that `build-verification.md` and
`build-workflow.md` require.

Reuse only completed outputs whose determining inputs, dependencies, toolchain, and effective configuration still
match; this includes features, target, and profile when relevant. Invalidate only affected outputs and their dependents.
Distinguish individual unit outputs from aggregates covering a subset or the full scope: a partial aggregate is not a
complete result. Matching source alone does not establish matching build context.

A required clean acceptance run is an exception to reuse: it must rebuild its outputs without prior cached build
results. Preserve useful caches for routine work separately where possible; the clean gate does not justify clearing
or disabling caches on every development attempt.

When a diagnostic or repetition needs the tests to execute again rather than report a stored pass, but not the build to
start over, disable only the build tool's test-result reuse and keep its build cache, such as Bazel's
`--nocache_test_results` or Gradle's `cleanTest` task. Actions whose inputs changed still rebuild and the rest stay
cached. This does not replace the clean acceptance run above. Read the build's own cache-hit summary before you
attribute a slow run to a cache miss.

When a build restored the compiled state for its exact inputs and still compiles, treat the cache as defective until
shown otherwise: use the build tool's explanation output to find which units rebuilt and why before you call the build
time unavoidable. Common causes are file timestamps reset by a fresh checkout when the tool compares timestamps, a key
that covers more inputs than the outputs depend on, and changed environment variables or flags. After an exact hit, do
not save, upload or rebuild what the hit restored.

When the same revision's tests run more than once, such as reruns, runs of a filtered subset, repeated stress runs or
runs on several machines, build the test artifacts once and run each repetition from them. A workflow on remote runners
starts each run on a fresh machine, so keep the built artifacts as the workflow's retained artifact or cache for the
repetitions to fetch. Rebuild only when a determining input above changes. When you run a filtered subset of tests from
prebuilt artifacts, include every helper program or artifact the selected tests start or read at run time, not only the
tests' own modules, and check the built set before reading failures. A test that fails because a helper is missing is
inconclusive, not a failure of the code.

When you define a cache's key yourself, such as a hosted workflow's cache of compiled dependencies, make the key cover
every input that can change the cached output, such as the lockfile, the toolchain and any applied patches. Also:

- Include every committed input that can change the cached outputs, such as build configuration files, dependency
	manifests and lock files, vendored or patched trees, build flags and the target.
- Key a compiled-state cache on the workflow steps and inputs that produce the cached output, not on the whole workflow
	file, so that an unrelated step edit does not force a cold build. A step that changes the cached output belongs in
	the key, such as one that applies a patch, selects the toolchain or sets a build flag; a stale key that omits it
	serves wrong outputs.
- When the machine supplies the toolchain and the build does not pin it, include the machine image or the toolchain and
	SDK versions in the key, such as a compiler's install path and SDK version. A pinned toolchain needs only its pinned
	version.
- Fall back to a lane's most recent entry only when the build tool validates each cached output itself, such as by a
	content key per action, so that a stale entry costs only misses and never wrong outputs.
- Keep the cache small: cache the expensive kinds of outputs, not everything.

Before you dispatch a run after editing a workflow, a patch or the build configuration, check whether the edit changes a
cache key. When it does, expect a cold build, and do not judge that run's job durations against warm runs.

When you create the cache or change its key, run the workflow once from the cache and once without it on the same
revision, in the job with the largest scope that restores the cache, such as the full build rather than a focused job,
and have that job write the free disk space to its log after each step, so that its log shows whether the restored
cache leaves the job enough room. Before comparing their results, lazy load `run-comparisons.md`. Rely on the cache for
later runs only when both give the same results; when they differ, the key lacks an input, so add it or stop using the
cache. A cache that the build tool keys and validates itself needs no such comparison.

Before you replace or skip a slow setup step with a cache, list the outputs and side effects that later steps consume
from it, such as installed tools, environment settings or a verification the step performs, and keep running whatever
the cache does not restore; run the full step, not the cache, for every gate that requires it. Before relying on a
restore, confirm that a producer saves that key.

Before relying on a cache, registry or other service that many jobs share, compare its request rate (concurrent jobs
times per-job parallelism times requests per transfer) with the service's published limits. Retry reads and writes with
backoff that honours `retry-after`. Treat the failure of an optimization, such as a cache save, as a warning that never
fails the job.

When many jobs of a workflow, such as every shard, platform or build configuration, each build the same expensive
dependency, build it once per platform instead:

- A dedicated producer step per platform builds it and stores the outputs in a shared cache that the consuming jobs
	read. Consumers only read the cache. When the producer or the cache is missing or failed, they build the dependency
	themselves and neither fail nor wait.
- The producer uses exactly the same build options, toolchain, and target labels or paths as the consumers; any
	difference changes the outputs or the cache keys, and the cache never hits. When the consumers reach the dependency
	through a configuration change, build it through that path, not directly.
- A dependency with independent parts, such as host tools and target libraries, may be produced in parallel, each part
	with its own cache entry, and the consumers combine the entries locally.
- Before the heavy work, the producer checks whether the exact cache entry exists and skips the work when it does.
