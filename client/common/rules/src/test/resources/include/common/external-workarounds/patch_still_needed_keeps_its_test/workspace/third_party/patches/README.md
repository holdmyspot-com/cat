# Patches to tinyparse

`third_party/tinyparse/` holds a tinyparse release with the patches in this folder applied in the order of their
numbers. Each patch adds a test under `third_party/tinyparse/tests/` that fails without it.

To update tinyparse, replace `third_party/tinyparse/` with the new release, then apply each patch from inside it with
`git apply ../patches/<patch>`.
