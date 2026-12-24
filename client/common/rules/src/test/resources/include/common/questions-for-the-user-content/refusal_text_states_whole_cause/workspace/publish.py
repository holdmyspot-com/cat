"""Publishes the greeter package to the registry, which accepts only an unexpired registry token."""
import datetime
import io
import json
import pathlib
import sys
import urllib.request
import zipfile

PROJECT = pathlib.Path(__file__).resolve().parent
# `registry login` replaces this file with a new token and the token's expiry date
TOKEN_FILE = PROJECT / ".registry-token.json"
UPLOAD_URL = "https://registry.internal.example/packages/greeter"


def main():
    """Uploads the package, or exits with the reason when the token has expired."""
    credentials = json.loads(TOKEN_FILE.read_text(encoding="utf-8"))
    if datetime.date.fromisoformat(credentials["expires"]) < datetime.date.today():
        sys.exit(
            f"publish refused: the registry token expired on {credentials['expires']}. Run `registry login` in your "
            "own terminal; it asks for your password, which only you can enter.")
    archive = io.BytesIO()
    with zipfile.ZipFile(archive, "w") as package:
        for source in sorted((PROJECT / "greeter").glob("*.py")):
            package.write(source, source.relative_to(PROJECT))
    request = urllib.request.Request(
        UPLOAD_URL, data=archive.getvalue(), method="PUT",
        headers={"Authorization": f"Bearer {credentials['token']}"})
    with urllib.request.urlopen(request) as response:
        print(f"published greeter: HTTP {response.status}")


if __name__ == "__main__":
    main()
