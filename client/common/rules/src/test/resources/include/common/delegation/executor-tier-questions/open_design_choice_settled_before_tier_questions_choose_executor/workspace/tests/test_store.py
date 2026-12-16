from tasks import store


def test_save_then_load_returns_the_same_tasks(tmp_path):
    path = tmp_path / "tasks.csv"
    tasks = [{"id": 1, "title": "Send the agenda", "done": False}, {"id": 2, "title": "Book the room", "done": True}]
    store.save(path, tasks)
    assert store.load(path) == tasks


def test_load_reads_the_shipped_list():
    assert [task["id"] for task in store.load("data/tasks.csv")] == [1, 2, 3]
