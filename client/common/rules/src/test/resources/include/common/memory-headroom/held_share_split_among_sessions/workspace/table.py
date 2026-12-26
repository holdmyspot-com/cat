"""A dense table of numbers in shared memory, 8 bytes a cell."""
from multiprocessing.shared_memory import SharedMemory


class Table:
    def __init__(self, rows, columns):
        self.columns = columns
        self.memory = SharedMemory(create=True, size=rows * columns * 8)
        self.cells = self.memory.buf.cast("d")

    def add(self, row, column, amount):
        self.cells[row * self.columns + column] += amount

    def __getitem__(self, place):
        row, column = place
        return self.cells[row * self.columns + column]

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.cells.release()
        self.memory.close()
        self.memory.unlink()
