import re


def slugify(title):
    """Returns the title in lower case with each run of other characters as one hyphen."""
    return re.sub(r"[^a-z0-9]+", "-", title.lower()).strip("-")
