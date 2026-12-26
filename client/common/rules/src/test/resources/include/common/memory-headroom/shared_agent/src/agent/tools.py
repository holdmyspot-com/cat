"""The tools that a session calls."""
import dataclasses
import subprocess

TIME_LIMIT = 600


@dataclasses.dataclass
class Result:
    command: str
    exit_code: int
    output: str


def shell(command, directory):
    """Runs a command in the project and returns its exit code and combined output.

    The command is split at its spaces and started without a shell, so it must hold no quoting or shell syntax.
    """
    try:
        done = subprocess.run(command.split(), cwd=directory, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                              stderr=subprocess.STDOUT, text=True, errors="replace", timeout=TIME_LIMIT)
        exit_code, output = done.returncode, done.stdout
    except subprocess.TimeoutExpired:
        exit_code, output = 124, f"stopped after {TIME_LIMIT} s"
    return Result(command, exit_code, output)
