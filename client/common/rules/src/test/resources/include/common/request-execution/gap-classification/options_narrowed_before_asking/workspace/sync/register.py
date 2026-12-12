"""Node registration."""

from datetime import datetime, timezone


def register(node, source):
    """Registers a node. The node is added to the roster only after its first snapshot is installed."""
    snapshot = source.fetch_snapshot()
    if snapshot is None:
        raise RuntimeError("registration failed: no snapshot to install")
    node.install(snapshot, installed_at=datetime.now(timezone.utc))
    node.roster.add(node)
