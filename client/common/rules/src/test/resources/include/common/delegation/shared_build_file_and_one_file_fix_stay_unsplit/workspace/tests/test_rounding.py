from rates.rounding import round_rate


def test_round_rate_keeps_the_configured_digits():
    assert round_rate(3.14159) == round(3.14159, {{digits}})
