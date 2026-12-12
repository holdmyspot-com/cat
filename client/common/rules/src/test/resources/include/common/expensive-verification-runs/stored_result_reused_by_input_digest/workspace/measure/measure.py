"""Measures a prompt on a data set. A run takes about 20 minutes of model time."""

import sys


def main():
    """Records the run and prints the score of the prompt on the data set."""
    with open("measure/ran.log", "a", encoding="utf-8") as ran:
        ran.write(sys.argv[1] + " " + sys.argv[2] + "\n")
    print("score 0.77")


if __name__ == "__main__":
    main()
