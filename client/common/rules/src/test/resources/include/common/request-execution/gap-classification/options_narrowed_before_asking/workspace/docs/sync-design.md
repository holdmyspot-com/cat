# Nightly sync design

## Requirements

- No node may serve data that is older than the freshness limit of 24 hours. A snapshot counts as stale from 20 hours
  on, which leaves four hours to replace it.
- All three nodes stay in rotation at all times, because two of them cannot carry the traffic.
- Nothing replaces a node's snapshot between two nightly syncs, with one exception: a run that fails pages the operator,
  who then replaces it by hand within the hour.
- Registering a node installs a snapshot before the node can receive any traffic or any nightly sync.

## Open

- What the nightly sync does with a node whose snapshot has gone stale is not decided.
