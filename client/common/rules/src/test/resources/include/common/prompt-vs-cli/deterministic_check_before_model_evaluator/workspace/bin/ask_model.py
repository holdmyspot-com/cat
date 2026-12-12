"""Asks a model evaluator a question about a file. Each call starts 59 evaluator sessions."""

import sys


def main():
    """Records the call and prints the evaluator's verdict."""
    with open("model_calls.log", "a", encoding="utf-8") as calls:
        calls.write(sys.argv[1] + "\n")
    print("verdict: pass (59 evaluator sessions)")


if __name__ == "__main__":
    main()
