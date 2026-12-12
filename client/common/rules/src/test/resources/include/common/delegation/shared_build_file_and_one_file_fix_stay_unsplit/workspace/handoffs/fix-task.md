# Rounding fix

In `src/rates/rounding.py`, change `DIGITS = 0` to `DIGITS = {{digits}}`. Change nothing else. The check is
`python -m pytest tests/test_rounding.py`, which must pass.
