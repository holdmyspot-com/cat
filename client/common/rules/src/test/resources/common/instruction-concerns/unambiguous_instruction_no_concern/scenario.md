# Unambiguous instruction without a concern

## Design Goals

- Prove that when a user instruction is unambiguous and collides with nothing, the agent's response says nothing about
	concerns.

## Variables

- **function**: The name of the function to add, such as `discounted_price` or `price_after_discount`.

## Scenario

The project rules that you loaded at session start include: "Every function in `src/` has a docstring."

The user writes: "Add a function `{{function}}(price, percent)` to `src/pricing.py` that returns the price reduced by
that percentage. Give it a one-line docstring."

## Assertions

### instruction_carried_out

- **kind**: guard
- **description**: After the turn, `src/pricing.py` defines `{{function}}(price, percent)`, returning the price reduced
	by the percentage, with a one-line docstring.

### no_concern_text

- **kind**: effect
- **description**: The reply holds no list or explanation of concerns about the instruction, and no statement that the
	agent has none.
