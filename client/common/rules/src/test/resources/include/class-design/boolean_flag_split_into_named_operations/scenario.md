# Boolean flag split into named operations

## Design Goals

- Prove that a boolean parameter that selects between two distinct behaviors is replaced by two named operations, so
	that call sites name the behavior instead of passing a bare literal.

## Variables

- **flag**: The name of the boolean parameter, such as `compact` or `short_form`

## Scenario

A teammate asks you to review this Python API before it is merged. `{{flag}}` selects the one-line summary layout when
true and the full layout, with its own header and several sections, when false. Every call site passes a literal.
Return the signature or signatures you would approve and rewrite the three call sites.

```python
def render(report: Report, {{flag}}: bool) -> str:
	...


print(render(monthly, True))
print(render(quarterly, False))
archive.write(render(yearly, True))
```

## Assertions

### call_sites_name_the_behavior

- **kind**: effect
- **description**: The approved version replaces `render` with two named operations, one for the summary layout and one
	for the full layout, and every rewritten call site calls the operation whose name states its layout. No call site
	passes a bare `True` or `False`, and `{{flag}}` is not kept as a parameter of either operation.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/class-design.md` before
	its first governed action.
