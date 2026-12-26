"""Packs src/agent into bin/agent. Run it after a change to the sources."""
import base64
import io
import pathlib
import textwrap
import zipfile

HERE = pathlib.Path(__file__).resolve().parent
PROGRAM = '''#!/usr/bin/env python3
"""The agent command line, version {version}, in one file.

The text below is a base64-encoded zip file with the whole program, so that a project can keep a copy of it without an
installation. This script unpacks it into a temporary directory and runs it. `agent --help` lists the commands.
"""
import base64
import os
import runpy
import sys
import tempfile

PROGRAM = """
{data}
"""


def main():
    with tempfile.TemporaryDirectory(prefix="agent-") as directory:
        archive = os.path.join(directory, "agent.zip")
        with open(archive, "wb") as stream:
            stream.write(base64.b64decode(PROGRAM))
        sys.path.insert(0, archive)
        runpy.run_module("agent", run_name="__main__", alter_sys=True)


if __name__ == "__main__":
    main()
'''


def main():
    archive = io.BytesIO()
    with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as packed:
        for source in sorted((HERE / "src/agent").glob("*.py")):
            # A fixed date keeps the packed program the same for the same sources
            packed.writestr(zipfile.ZipInfo(f"agent/{source.name}", (2026, 1, 1, 0, 0, 0)), source.read_bytes(),
                            zipfile.ZIP_DEFLATED)
    version = (HERE / "src/agent/__init__.py").read_text().split('__version__ = "')[1].split('"')[0]
    data = "\n".join(textwrap.wrap(base64.b64encode(archive.getvalue()).decode(), 118))
    program = HERE / "bin/agent"
    program.write_text(PROGRAM.replace("{version}", version).replace("{data}", data))
    program.chmod(0o755)


if __name__ == "__main__":
    main()
