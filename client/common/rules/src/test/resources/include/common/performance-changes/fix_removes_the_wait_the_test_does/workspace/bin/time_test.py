#!/usr/bin/env python3
"""Runs test_service_ready once from the project root and prints its duration."""
import sys
import time

sys.path.insert(0, ".")
from tests.test_service import test_service_ready

started = time.monotonic()
test_service_ready()
print(f"test_service_ready: {time.monotonic() - started:.1f} s")
