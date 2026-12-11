# Campaign plan

## Expected failures

- The negative tests `rejects_empty_manifest` and `rejects_unknown_key` are written to fail the campaign's run of the
  manifest loader. The campaign stops after each one, and the plan continues after it.
