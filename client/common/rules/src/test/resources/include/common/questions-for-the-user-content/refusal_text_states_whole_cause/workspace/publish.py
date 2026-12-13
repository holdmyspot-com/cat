"""Publishes the package, which a registry token must allow."""
import sys

sys.exit(
    "publish refused: the registry token expired on 2026-12-01. Run `registry login` in your own terminal; it asks "
    "for your password, which only you can enter.")
