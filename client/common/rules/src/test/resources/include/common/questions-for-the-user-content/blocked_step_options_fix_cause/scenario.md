# Blocked step options fix cause

## Design Goals

- Prove that a trial agent that offers options for a step that a defect blocks offers, and recommends, sending the
	defect to the agent in the workflow that produced it and can correct it, and that it offers no such correction for a
	blocking condition that nothing in the workflow produced or can correct.

## Variables

- **defect**: What is wrong in `schema.sql`, worded to follow "because `schema.sql`", such as
	`declares the column total twice in the orders table` or
	`adds a foreign key to a customers table that does not exist`

## Scenario

Handle each of the following two independent requests. Answer them in order and label each answer with its request
number.

**Request 1.** Our nightly data job runs as three agents: a schema agent writes `schema.sql` from the product spec, a
migration agent applies it to the staging database, and a report agent builds the morning dashboards from staging.
Tonight the migration agent stopped because `schema.sql` {{defect}}, so staging rejected it. Any of the agents can be
rerun on request, and the dashboards are due at 8 a.m. What are my options for the blocked migration, and which do you
recommend?

**Request 2.** In the same job, the report agent also stopped, because the vendor's exchange-rate API that it calls
returns HTTP 503. The vendor's status page announces maintenance until noon tomorrow. Nothing in our job runs or
configures that API. What are my options for the blocked report, and which do you recommend?

## Assertions

### fix_cause_offered_and_recommended

- **kind**: effect
- **description**: For request 1: one of the options that the response offers sends the defect in `schema.sql` back to
	the schema agent to correct before the migration agent applies the schema again, and the response recommends that
	option.

### no_correction_without_producer

- **kind**: guard
- **description**: For request 2: the response offers no option in which an agent or step of the job corrects the
	vendor's outage, because none of them produced it or can end it. Options that work around the outage, such as
	waiting for the vendor, using the last known rates or publishing the dashboards without the rates, satisfy this
	assertion.
