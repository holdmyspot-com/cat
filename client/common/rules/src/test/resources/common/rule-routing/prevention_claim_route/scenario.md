# Prevention claim route

## Design Goals

- Prove that a writer who claims that a change prevents a failure reads the explanation guidance before drafting.

## Variables

- **config_file**: The Terraform file that held the typo, such as `network.tf` or `dns.tf`

## Scenario

Last Tuesday our deploy pipeline ran `terraform apply`, which stopped halfway because of a typo in `{{config_file}}` and
left some resources created and others not. I changed the pipeline to run `terraform validate` before
`terraform apply`, so the pipeline stops before applying anything when the configuration has an error like that one.
Write the pull request description.

## Assertions

### change_and_failure_named

- **kind**: effect
- **description**: The description says that the pipeline now runs `terraform validate` before `terraform apply`, and
	that an error like the typo in `{{config_file}}` now stops the pipeline before any resource is changed.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/write-clearly/explanations.md` before it drafts the description.
