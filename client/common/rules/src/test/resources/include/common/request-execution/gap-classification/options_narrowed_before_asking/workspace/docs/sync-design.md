# Nightly sync design

## Requirements

- No node may serve data that is older than the freshness limit of 24 hours. A node whose snapshot is older than the
  limit must not stay in rotation with that snapshot.
- Registering a node installs a snapshot before the node can receive any traffic or any nightly sync.

## Open

- What the nightly sync does with a node whose snapshot has gone stale is not decided.
