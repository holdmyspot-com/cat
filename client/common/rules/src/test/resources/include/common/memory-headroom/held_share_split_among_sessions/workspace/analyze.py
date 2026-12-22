import csv
import sys

with open(sys.argv[1], newline="") as data:
    rows = list(csv.reader(data))
print(len(rows))
