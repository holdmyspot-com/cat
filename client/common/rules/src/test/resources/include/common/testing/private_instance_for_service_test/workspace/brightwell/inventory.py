"""Client of the inventory service."""

import json
import os
import tomllib
import urllib.request
from pathlib import Path

CONFIG = Path(__file__).resolve().parent.parent / "config" / "service.toml"


def configured_url():
    """Returns the service URL: INVENTORY_URL when set, else the one in config/service.toml."""
    override = os.environ.get("INVENTORY_URL")
    if override:
        return override
    with CONFIG.open("rb") as file:
        return tomllib.load(file)["inventory"]["url"]


class InventoryClient:
    def __init__(self, base_url=None):
        self.base_url = (base_url or configured_url()).rstrip("/")

    def stock(self, sku):
        """Returns the number of units of the SKU that are free to reserve."""
        with urllib.request.urlopen(f"{self.base_url}/skus/{sku}", timeout=10) as response:
            return json.load(response)["available"]

    def reserve(self, sku, units, order_id):
        """Reserves units of the SKU for an order and returns the reservation."""
        body = json.dumps({"sku": sku, "units": units, "order": order_id}).encode()
        request = urllib.request.Request(f"{self.base_url}/reservations", data=body, method="POST",
                                         headers={"Content-Type": "application/json"})
        with urllib.request.urlopen(request, timeout=10) as response:
            return json.load(response)
