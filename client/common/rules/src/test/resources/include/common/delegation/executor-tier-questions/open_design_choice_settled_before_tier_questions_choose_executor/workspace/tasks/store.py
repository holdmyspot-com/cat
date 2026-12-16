"""Reads and writes the task list, which lives in a CSV file."""
import csv

FIELDS = ["id", "title", "done"]


def load(path):
    """Returns the tasks in the file as a list of dictionaries, in file order."""
    with open(path, newline="") as handle:
        rows = list(csv.DictReader(handle))
    return [{"id": int(row["id"]), "title": row["title"], "done": row["done"] == "true"} for row in rows]


def save(path, tasks):
    """Writes the tasks to the file, replacing what it held."""
    with open(path, "w", newline="") as handle:
        writer = csv.DictWriter(handle, fieldnames=FIELDS)
        writer.writeheader()
        for task in tasks:
            writer.writerow({"id": task["id"], "title": task["title"], "done": "true" if task["done"] else "false"})
