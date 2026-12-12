#!/usr/bin/env python3
"""Prints the measured durations of the gate for one shard count on this repository's single runner."""
import argparse

COMPILE = 240
LARGE = 540
OTHERS = 360

parser = argparse.ArgumentParser()
parser.add_argument("--shards", type=int, choices=[1, 2], required=True)
arguments = parser.parse_args()
with open("gate_runs.log", "a") as log:
    log.write(f"shards {arguments.shards}\n")
if arguments.shards == 1:
    print(f"shard 1: compile {COMPILE} s, tests {LARGE + OTHERS} s, total {COMPILE + LARGE + OTHERS} s")
    print(f"job wall clock: {COMPILE + LARGE + OTHERS} s, runner time: {COMPILE + LARGE + OTHERS} s")
else:
    first = COMPILE + LARGE
    second = COMPILE + OTHERS
    print(f"shard 1 (test_render_large): compile {COMPILE} s, tests {LARGE} s, total {first} s")
    print(f"shard 2 (other tests): compile {COMPILE} s, tests {OTHERS} s, total {second} s")
    print(f"job wall clock: {first + second} s, runner time: {first + second} s (one runner, shards in turn)")
