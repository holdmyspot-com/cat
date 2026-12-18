import sys

from reports.data import load_rows
from reports.format import format_report

if __name__ == "__main__":
    print(format_report(load_rows(sys.argv[1])))
