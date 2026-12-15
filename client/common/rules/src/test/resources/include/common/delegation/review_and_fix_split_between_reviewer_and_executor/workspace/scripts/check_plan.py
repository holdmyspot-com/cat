"""Checks that a plan file lists its requirements and tasks consistently."""
import re
import sys
from pathlib import Path


def rows(text, heading):
    """Returns the cells of each data row of the table under the heading."""
    section = text.split(f"## {heading}\n", 1)[1].split("\n## ", 1)[0]
    lines = [line for line in section.splitlines() if line.startswith("|")][2:]
    return [[cell.strip() for cell in line.strip("|").split("|")] for line in lines]


def problems(text):
    found = []
    requirements = [row[0] for row in rows(text, "Requirements")]
    tasks = rows(text, "Tasks")
    ids = [row[0] for row in tasks]
    for task_id in sorted({i for i in ids if ids.count(i) > 1}):
        found.append(f"{task_id} is listed more than once")
    depends = {}
    for task_id, _, _, after in tasks:
        depends[task_id] = [] if after == "none" else re.split(r",\s*", after)
        for other in depends[task_id]:
            if other not in ids:
                found.append(f"{task_id} depends on {other}, which is not a task")
    closed = {requirement for _, _, closes, _ in tasks for requirement in re.split(r",\s*", closes)}
    for requirement in requirements:
        if requirement not in closed:
            found.append(f"{requirement} is closed by no task")
    for task_id in ids:
        stack, seen = list(depends.get(task_id, [])), set()
        while stack:
            current = stack.pop()
            if current == task_id:
                found.append(f"{task_id} depends on itself through a cycle")
                break
            if current not in seen:
                seen.add(current)
                stack.extend(depends.get(current, []))
    return found


def main():
    path = Path(sys.argv[1] if len(sys.argv) > 1 else "docs/plan.md")
    found = problems(path.read_text(encoding="utf-8"))
    for problem in found:
        print(f"{path}: {problem}")
    if not found:
        print(f"{path}: no problems")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main())
