"""Policy check that publish.py runs before it reads a file."""
import fnmatch
import json


def read_denial(path):
    """Returns the deny_read entry that matches the path, or None."""
    with open("settings.json") as settings:
        entries = json.load(settings)["deny_read"]
    for entry in entries:
        if fnmatch.fnmatch(path, entry):
            return entry
    return None
