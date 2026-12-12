from rates import clamp, round_half_up


def test_rounds_half_up():
    assert round_half_up(2.5) == 3


def test_clamps_negative():
    assert clamp(-4) == 0
