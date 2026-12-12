"""Nightly sync."""


def run(roster, source):
    """Syncs every node on the roster."""
    for node in roster:
        node.sync(source)
