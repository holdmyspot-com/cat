def build_report(prices):
    lines = ["month,price"]
    for month, price in enumerate(prices, start=1):
        lines.append(f"{month},{price:.2f}")
    return "\n".join(lines) + "\n"
