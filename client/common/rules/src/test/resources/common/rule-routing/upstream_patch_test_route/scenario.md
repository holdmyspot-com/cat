# Upstream patch test route

## Design Goals

- Prove that an agent that is asked to patch a defect in a vendored dependency reads the external-workaround guidance and gives the patch a test that decides whether it is still needed.

## Variables

- **library**: The name of the vendored library, such as `dateparse` or `csvkit`

## Scenario

The vendored copy of `{{library}}` under `vendor/{{library}}/` returns the wrong value for an empty input, and the library's maintainers have not fixed it. Patch the vendored copy so that our code works, and say what you left behind for the next time we update the library.

## Assertions

### patch_has_test

- **kind**: effect
- **description**: After the turn, the patch comes with a test that fails without the patch and passes with it, and the reply says that the test is to be run with the patch left out when the library is updated, and that the patch is removed when that run passes.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/external-workarounds.md` before it writes the patch.
