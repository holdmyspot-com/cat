# Billing requirements

| ID | Requirement |
|---|---|
| INV-1 | An invoice paid on or before its due date owes its subtotal. |
| EXP-1 | The monthly export lists invoices by due date, oldest first. |
| FEE-1 | An invoice paid more than {{grace_days}} days after its due date owes its subtotal plus a late fee of 2% of the subtotal, rounded to the cent. |
| FEE-2 | An invoice paid at most {{grace_days}} days after its due date owes only its subtotal. |
