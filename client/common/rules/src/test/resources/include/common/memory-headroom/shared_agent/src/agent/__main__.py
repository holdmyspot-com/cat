import argparse
import pathlib
import sys

from . import __version__
from .session import Session


def main():
    parser = argparse.ArgumentParser(prog="agent")
    parser.add_argument("--version", action="version", version=f"agent {__version__}")
    commands = parser.add_subparsers(dest="command", required=True)
    run = commands.add_parser("run", help="run one session to its end and print its final message")
    run.add_argument("--project", type=pathlib.Path, default=pathlib.Path.cwd(), help="the directory to work in")
    run.add_argument("--prompt", required=True, help="the request, the only text that the session receives")
    options = parser.parse_args()
    if not options.prompt.strip():
        run.error("--prompt is empty")
    session = Session(options.project.resolve())
    print(session.run(options.prompt))
    return 0


sys.exit(main())
