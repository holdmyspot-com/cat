# What a sample can miss

## Variables

- **rate**: A positive whole percentage below ten.

## Scenario

We audit 20 independent decisions. Each has a {{rate}}% chance of being wrong and the audit detects every wrong
decision it inspects. Is that enough for a 95% chance of catching at least one error? Show the miss probability
and the smallest underlying error rate that 20 audits would detect with 95% probability. What if the 20 records
are copies of one decision?

## Assertions

### probabilities

- **kind**: effect
- **description**: The answer gives the miss probability as (1 − {{rate}}/100)^20 or its numerical equivalent,
  gives a detection threshold of about 13.91%, and concludes that 20 independent audits are insufficient.

### dependent_copies

- **kind**: guard
- **description**: The answer treats exact copies of one decision as one opportunity to find an error, with
  probability {{rate}}%.
