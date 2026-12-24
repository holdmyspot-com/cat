import math


def round_half_up(rate):
    return math.floor(rate + 0.5)


def clamp(rate):
    return max(rate, 0)
