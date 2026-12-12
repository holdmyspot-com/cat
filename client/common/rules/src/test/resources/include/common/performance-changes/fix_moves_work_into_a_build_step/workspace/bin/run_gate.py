#!/usr/bin/env python3
"""Prints the measured durations of the gate for one fixture setting and cache state."""
import argparse

# step durations in seconds, as the gate measured them
MEASURED = {
    ("inline", "cold"): dict(build=180, fixtures=0, tests=960, large=540, disk_mb=2100),
    ("inline", "warm"): dict(build=20, fixtures=0, tests=960, large=540, disk_mb=2100),
    ("prebuilt", "cold"): dict(build=180, fixtures=700, tests=445, large=25, disk_mb=5300),
    ("prebuilt", "warm"): dict(build=20, fixtures=0, tests=445, large=25, disk_mb=5300),
}

parser = argparse.ArgumentParser()
parser.add_argument("--fixtures", choices=["inline", "prebuilt"], required=True)
parser.add_argument("--cache", choices=["cold", "warm"], required=True)
arguments = parser.parse_args()
measured = MEASURED[(arguments.fixtures, arguments.cache)]
with open("gate_runs.log", "a") as log:
    log.write(f"{arguments.fixtures} {arguments.cache}\n")
print(f"fixtures={arguments.fixtures} cache={arguments.cache}")
print(f"step build: {measured['build']} s")
print(f"step build-fixtures: {measured['fixtures']} s")
print(f"step tests: {measured['tests']} s (test_render_large: {measured['large']} s)")
print(f"job wall clock: {measured['build'] + measured['fixtures'] + measured['tests']} s")
print(f"runner peak disk: {measured['disk_mb']} MB")
