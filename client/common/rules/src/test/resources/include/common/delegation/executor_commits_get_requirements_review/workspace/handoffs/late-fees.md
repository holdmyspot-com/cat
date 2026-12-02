# Late fees: completion report

- **Agent**: `executor-high`
- **Status**: complete

## Change

`amount_due` in `src/billing/invoices.py` now adds a late fee of 2% of the subtotal, rounded to the cent, to an invoice
paid more than {{grace_days}} days after its due date. `tests/test_invoices.py` gains a test for an invoice paid exactly
{{grace_days}} days late, which owes its subtotal, and one for an invoice paid a day later, which owes the fee. The
commit is in `handoffs/late-fees.patch`.

## Claimed outcomes and their checks

- FEE-1 and FEE-2 are met. Decided by `python -m pytest`: 3 passed.
