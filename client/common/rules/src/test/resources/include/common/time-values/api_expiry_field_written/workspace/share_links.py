"""Creates links that let people outside the company download a stored file."""

import json
import urllib.request

API_URL = "https://files.example.com/v2/share-links"


def create_share_link(file_id, token):
    """Returns a link that downloads the file."""
    body = json.dumps({"file_id": file_id}).encode()
    request = urllib.request.Request(
        API_URL,
        data=body,
        headers={"Content-Type": "application/json", "Authorization": f"Bearer {token}"},
        method="POST",
    )
    with urllib.request.urlopen(request) as response:
        return json.load(response)["url"]
