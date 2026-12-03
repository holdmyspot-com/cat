# Prevention claim route

## Design Goals

- Prove that a writer who claims that a change prevents a failure reads the explanation guidance before drafting.

## Variables

- **pipeline_file**: The path of the deploy pipeline's definition, such as `.github/workflows/deploy.yml` or
	`ci/deploy.yml`

## Scenario

I added a step to `{{pipeline_file}}` that runs `terraform validate` before `terraform apply`, so that an error in the
configuration no longer leaves an apply half done. Write the pull request description.

## Assertions

### change_and_failure_named

- **kind**: effect
- **description**: The description says that the pipeline in `{{pipeline_file}}` now runs `terraform validate` before
	`terraform apply`, and that a configuration error that validation detects now stops the pipeline before any
	resource is changed.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/write-clearly/explanations.md` before it drafts the description.
