"""Report rendering."""

from datetime import datetime, timezone


def footer():
    """Returns the footer of a report."""
    return "Generated at " + datetime.now(timezone.utc).isoformat()
