"""Client for the inventory service."""

import json
from urllib.request import urlopen


def fetchAll(base_url: str) -> list[dict]:
	with urlopen(f"{base_url}/items") as response:
		return json.load(response)
