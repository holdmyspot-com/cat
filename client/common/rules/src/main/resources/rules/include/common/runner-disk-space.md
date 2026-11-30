# Runner Disk Space

## Design Goals

- A CI job frees disk space on its runner only as far as a measured need requires, so that the cleanup neither costs
	time that the job does not need to spend nor removes a tool the build uses.
- A job that runs out of disk space leaves a log that shows how much space it had before cleanup, after cleanup and
	during the build.

## Guidance

This rule applies when you write or change a CI step that deletes preinstalled tools, caches or other files to make
room for a build, and when a job failed for lack of disk space.

Before deleting preinstalled tools, measure the free space on the filesystem that holds the build outputs. Set the
headroom that the job needs from comparable runs, including their cache misses and the job's scope. When the runner
already has that headroom, skip the deletion. Otherwise remove inactive installations one at a time and recheck the free
space after each removal, and stop when the headroom is met. Never remove the toolchain or SDK that the job selects, and
run the job's toolchain checks even when the cleanup is skipped. Write the free space before the cleanup, after it and
during the build to the job's log.

Measurements from a focused run validate only a focused change. Establish the disk needs of cold builds and of full
release shards separately before you change their cleanup.
