from datetime import datetime


def day_label(timestamp):
    return datetime.fromtimestamp(timestamp).strftime("%Y-%m-%d")
