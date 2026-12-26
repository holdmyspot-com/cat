"""One session: a request, the tool calls that carry it out, and a final message."""
import datetime
import json
import time
import uuid

from . import planner, tools


class Session:
    def __init__(self, project):
        self.id = str(uuid.uuid4())
        self.project = project
        self.started = time.monotonic()
        self.transcript = project / ".agent" / "sessions" / f"{self.id}.jsonl"

    def record(self, kind, **fields):
        self.transcript.parent.mkdir(parents=True, exist_ok=True)
        now = datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="milliseconds")
        with self.transcript.open("a") as stream:
            stream.write(json.dumps({"time": now, "type": kind, **fields}) + "\n")

    def run(self, prompt):
        self.record("user", text=prompt)
        results = []
        for command in planner.plan(prompt):
            self.record("tool_call", tool="shell", command=command)
            result = tools.shell(command, self.project)
            self.record("tool_result", exit_code=result.exit_code, output=result.output)
            results.append(result)
        answer = planner.answer(results)
        self.record("assistant", text=answer)
        seconds = time.monotonic() - self.started
        calls = "1 tool call" if len(results) == 1 else f"{len(results)} tool calls"
        return f"{answer}\n\n[session {self.id}, {calls}, {seconds:.1f} s]"
