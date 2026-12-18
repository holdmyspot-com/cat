from html import escape

from reports.data import load_rows
from reports.format import format_report


def render_sales_page(date):
    return f"<h1>Sales for {escape(date)}</h1><pre>{escape(format_report(load_rows(date)))}</pre>"
