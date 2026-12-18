import smtplib
from email.message import EmailMessage

from reports.data import load_rows
from reports.format import format_report


def send_daily_report(date, recipient):
    message = EmailMessage()
    message["Subject"] = f"Sales for {date}"
    message["To"] = recipient
    message.set_content(format_report(load_rows(date)))
    with smtplib.SMTP("localhost") as server:
        server.send_message(message)
