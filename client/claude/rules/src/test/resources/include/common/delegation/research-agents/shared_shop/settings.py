import json
import os


def retry_limit():
    return int(os.environ.get("SHOP_RETRY_LIMIT", "3"))


def load(path):
    try:
        with open(path) as source:
            return json.load(source)
    except (OSError, ValueError):
        return {}
