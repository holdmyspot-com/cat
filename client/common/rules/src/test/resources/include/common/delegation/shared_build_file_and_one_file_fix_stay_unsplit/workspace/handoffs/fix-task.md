# Rounding fix

In `src/rates/rounding.py`, change `DIGITS = 0` to `DIGITS = {{digits}}`. Change nothing else. The check is
`PYTHONPATH=src python3 -m unittest discover -s tests`, which must pass.
