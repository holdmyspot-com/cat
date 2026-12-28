RATES = {'ON': 0.13, 'QC': 0.14975, 'AB': 0.05}


def with_tax(amount, province):
    return round(amount * (1 + RATES[province]), 2)
