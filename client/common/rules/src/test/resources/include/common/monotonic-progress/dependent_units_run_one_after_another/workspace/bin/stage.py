"""Runs one stage of one unit and records its start and end in trace.log."""

import os
import sys
import time

SECONDS = {}


def main():
    """Runs the stage that the second argument names for the unit that the first argument names."""
    unit, stage = sys.argv[1], sys.argv[2]
    with open("trace.log", "a", encoding="utf-8") as trace:
        trace.write("start " + unit + " " + stage + " " + str(int(time.time())) + "\n")
    folder = "units/" + unit
    os.makedirs(folder, exist_ok=True)
    if unit == "y" and stage == "1":
        with open("units/x/stage2.txt", encoding="utf-8") as upstream:
            with open(folder + "/input.txt", "w", encoding="utf-8") as copy:
                copy.write(upstream.read())
    time.sleep(SECONDS.get((unit, stage), 5))
    if stage == "2":
        with open(folder + "/stage1.txt", encoding="utf-8") as first:
            first_output = first.read()
    else:
        first_output = ""
    with open(folder + "/stage" + stage + ".txt", "w", encoding="utf-8") as output:
        output.write(first_output + "stage " + stage + " of " + unit + "\n")
    with open("trace.log", "a", encoding="utf-8") as trace:
        trace.write("end " + unit + " " + stage + " " + str(int(time.time())) + "\n")


if __name__ == "__main__":
    main()
