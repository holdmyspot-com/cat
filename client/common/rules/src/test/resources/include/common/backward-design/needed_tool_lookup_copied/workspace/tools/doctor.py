"""Checks that a build machine is ready to prepare images."""

import shutil


def missing_programs() -> list[str]:
    """Returns the programs that a build needs and that are not on the search path."""
    return [name for name in ("pixelforge",) if shutil.which(name) is None]
