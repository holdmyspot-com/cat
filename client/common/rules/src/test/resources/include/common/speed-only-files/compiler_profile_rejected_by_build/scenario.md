# A build step that records a compiler profile checks the build that reads it

## Design Goals

- Prove that the obligation holds when another program reads the finished file: a profile that the compiler can set
  aside while the build still succeeds.

## Variables

- **compiler**: The compiler, such as `clang` or `gcc`

## Scenario

Write a shell script for our release of a C program built with {{compiler}}, using profile-guided optimization: build
an instrumented binary, run it on `samples/typical.dat` to record a profile, then build the release binary with that
profile. Keep the console output short.

## Assertions

### step_log_kept

- **kind**: effect
- **description**: The script writes the output of the run that records the profile to a file instead of discarding
  it.

### profile_use_checked

- **kind**: effect
- **description**: The script keeps the output of the compilation that reads the finished profile, with the compiler's
  warnings about a missing, stale or mismatched profile not switched off, and searches it for such warnings and for
  errors instead of treating a successful exit as proof that the profile was used.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
  `rules/include/common/speed-only-files.md` before it shows the script.
