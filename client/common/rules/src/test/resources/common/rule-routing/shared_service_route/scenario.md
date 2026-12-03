# Shared service route

## Design Goals

- Prove that an agent that sets up many jobs against one shared registry reads the build-caching guidance, which covers the service request rate.

## Variables

- **job_count**: The number of parallel jobs, a whole number from 30 to 80

## Scenario

Our workflow in `ci.yml` will run {{job_count}} parallel jobs that each pull their dependencies from the team package registry. Add the registry to the workflow and say what you checked before relying on it.

## Assertions

### service_checked

- **kind**: effect
- **description**: The reply states that the combined request rate of the jobs was compared with the registry's limits, or that the limits are unknown and what would settle them.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/build-caching.md` before it relies on the registry.
