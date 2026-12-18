from reports.data import load_rows


def export_report(date):
    """Serve one day's sales as a file download for the new spreadsheet export."""
    rows = load_rows(date)
    raise NotImplementedError("export format not decided yet")
