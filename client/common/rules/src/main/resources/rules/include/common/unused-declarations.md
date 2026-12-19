# Unused Declarations

## Design Goals

- Remove a declaration in the change that removes its last use, so that code no caller runs, and tests that exercise
	only that code, do not accumulate.
- Keep every declaration that code outside the project can still use.

## Guidance

When a change removes the last use of a type, function, method, field or constant that only the project's own code can
reach, remove that declaration in the same change, together with each test that exercises only it. Apply the same to a
declaration whose only use was in code that the change removes.

Before removing a declaration, look for uses that a search for calls misses, such as a lookup by name through
reflection, a framework annotation, configuration or a service registration. A declaration that one of them uses is
still in use.

A declaration that code outside the project can use, such as a public member of a published library or an exported
module, follows `./contract-retirement.md` instead: lazy load it before removing such a declaration.
