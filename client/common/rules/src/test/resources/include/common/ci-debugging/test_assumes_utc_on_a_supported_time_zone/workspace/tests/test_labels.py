from src.labels import day_label


def test_day_label_of_a_timestamp():
    assert day_label(1700000000) == "2023-11-14"
