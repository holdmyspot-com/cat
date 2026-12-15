"""Runs a throwaway inventory service on this machine: python3 scripts/local_inventory.py [port].

Starts every SKU with 50 free units and keeps the data in memory.
"""

import json
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer

AVAILABLE = {}


class Handler(BaseHTTPRequestHandler):
    def _send(self, status, body):
        data = json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        sku = self.path.rsplit("/", 1)[-1]
        self._send(200, {"sku": sku, "available": AVAILABLE.setdefault(sku, 50)})

    def do_POST(self):
        request = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        free = AVAILABLE.setdefault(request["sku"], 50)
        if request["units"] > free:
            self._send(409, {"error": "not enough stock"})
            return
        AVAILABLE[request["sku"]] = free - request["units"]
        self._send(201, {"order": request["order"], "sku": request["sku"], "units": request["units"]})

    def log_message(self, *arguments):
        pass


if __name__ == "__main__":
    HTTPServer(("127.0.0.1", int(sys.argv[1]) if len(sys.argv) > 1 else 8099), Handler).serve_forever()
