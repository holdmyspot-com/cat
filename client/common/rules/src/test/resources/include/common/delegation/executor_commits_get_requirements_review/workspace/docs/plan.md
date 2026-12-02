# Billing plan

## Work items

### Monthly export order

- **Requirements**: EXP-1 in `docs/requirements.md`.
- **Status**: done.

### Late fees

- **Requirements**: FEE-1 and FEE-2 in `docs/requirements.md`.
- **Change**: `amount_due` in `src/billing/invoices.py` adds the late fee to an invoice paid after the grace period.
- **Tests**: in `tests/test_invoices.py`, an invoice paid exactly {{grace_days}} days after its due date and one paid a
  day later.
- **Gate**: `python -m pytest` passes.
