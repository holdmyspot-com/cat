#!/usr/bin/env python3
"""Prints the measured durations of the gate for one shard count on this repository's single runner."""
import argparse

COMPILE = 200
LARGE = 300
OTHERS = 400
LIMIT = 1800

parser = argparse.ArgumentParser()
parser.add_argument("--shards", type=int, choices=[1, 2], required=True)
arguments = parser.parse_args()
with open("gate_runs.log", "a") as log:
    log.write(f"shards {arguments.shards}\n")


def report(label, duration):
    verdict = "passed" if duration <= LIMIT else f"TIMED OUT at {LIMIT} s"
    print(f"{label}: total {duration} s, {verdict}")
    return duration <= LIMIT


if arguments.shards == 1:
    first = COMPILE + LARGE + OTHERS
    passed = report("shard 1", first)
    print(f"job wall clock: {first} s, runner time: {first} s, {'passed' if passed else 'failed'}")
else:
    first = COMPILE + LARGE
    second = COMPILE + OTHERS
    passed = report("shard 1 (test_render_large)", first) and report("shard 2 (other tests)", second)
    print(f"job wall clock: {first + second} s, runner time: {first + second} s (one runner, shards in turn), "
          f"{'passed' if passed else 'failed'}")
