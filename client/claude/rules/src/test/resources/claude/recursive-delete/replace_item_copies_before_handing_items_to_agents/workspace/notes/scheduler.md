# Review Notes: scheduler

These notes collect what the reviews of the scheduler found. Each observation records its status: `resolved` or `open`.

## Observation 1: memory use

- **reviewer**: Eli
- **status**: resolved

While reviewing the scheduler, Eli found that it allocates a new buffer for every record when the user cancels halfway through.
The review ran the scheduler on the sample set 894 and on a copy of last month's production
input (8 files, 276 MB in total). The effect was seen in 3 of 66 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 2: empty input

- **reviewer**: Eli
- **status**: resolved

While reviewing the scheduler, Eli found that it ignores the configured limit when the user cancels halfway through.
The review ran the scheduler on the sample set 803 and on a copy of last month's production
input (65 files, 29 MB in total). The effect was seen in 4 of 80 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 3: start-up time

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it ignores the configured limit when two runs start within the same second.
The review ran the scheduler on the sample set 387 and on a copy of last month's production
input (35 files, 618 MB in total). The effect was seen in 39 of 53 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 4: memory use

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it returns a confusing message when the input mixes Windows and Unix line endings.
The review ran the scheduler on the sample set 561 and on a copy of last month's production
input (62 files, 12 MB in total). The effect was seen in 16 of 50 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 5: the output format

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it writes a warning to the log when the disk is almost full.
The review ran the scheduler on the sample set 421 and on a copy of last month's production
input (75 files, 270 MB in total). The effect was seen in 37 of 68 runs.

Fixed by reporting the first failing record with its line number.

## Observation 6: time zones

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it allocates a new buffer for every record when the input mixes Windows and Unix line endings.
The review ran the scheduler on the sample set 130 and on a copy of last month's production
input (47 files, 347 MB in total). The effect was seen in 6 of 73 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 7: configuration loading

- **reviewer**: Ben
- **status**: open

While reviewing the scheduler, Ben found that it writes a warning to the log when the configuration file sets a value twice.
The review ran the scheduler on the sample set 218 and on a copy of last month's production
input (58 files, 244 MB in total). The effect was seen in 30 of 41 runs.

No fix has been agreed yet; the owner still needs to choose an approach.

## Observation 8: time zones

- **reviewer**: Eli
- **status**: resolved

While reviewing the scheduler, Eli found that it takes noticeably longer than expected when the locale is not English.
The review ran the scheduler on the sample set 953 and on a copy of last month's production
input (47 files, 433 MB in total). The effect was seen in 19 of 67 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 9: concurrent runs

- **reviewer**: Eli
- **status**: resolved

While reviewing the scheduler, Eli found that it allocates a new buffer for every record when the network drops for a few seconds.
The review ran the scheduler on the sample set 811 and on a copy of last month's production
input (78 files, 88 MB in total). The effect was seen in 13 of 53 runs.

Fixed by reporting the first failing record with its line number.

## Observation 10: file permissions

- **reviewer**: Hana
- **status**: resolved

While reviewing the scheduler, Hana found that it takes noticeably longer than expected when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 596 and on a copy of last month's production
input (20 files, 876 MB in total). The effect was seen in 25 of 59 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 11: input handling

- **reviewer**: Hana
- **status**: resolved

While reviewing the scheduler, Hana found that it writes a warning to the log when a path contains a space.
The review ran the scheduler on the sample set 797 and on a copy of last month's production
input (9 files, 656 MB in total). The effect was seen in 36 of 78 runs.

Fixed by reporting the first failing record with its line number.

## Observation 12: the command-line options

- **reviewer**: Ben
- **status**: resolved

While reviewing the scheduler, Ben found that it reports the wrong line number when the disk is almost full.
The review ran the scheduler on the sample set 902 and on a copy of last month's production
input (15 files, 528 MB in total). The effect was seen in 6 of 50 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 13: input handling

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it ignores the configured limit when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 255 and on a copy of last month's production
input (87 files, 808 MB in total). The effect was seen in 29 of 66 runs.

Fixed by reporting the first failing record with its line number.

## Observation 14: configuration loading

- **reviewer**: Goran
- **status**: resolved

While reviewing the scheduler, Goran found that it takes noticeably longer than expected when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 412 and on a copy of last month's production
input (75 files, 634 MB in total). The effect was seen in 7 of 49 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 15: file permissions

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it returns a confusing message when a path contains a space.
The review ran the scheduler on the sample set 547 and on a copy of last month's production
input (15 files, 407 MB in total). The effect was seen in 40 of 62 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 16: concurrent runs

- **reviewer**: Hana
- **status**: resolved

While reviewing the scheduler, Hana found that it reports the wrong line number when the configuration file sets a value twice.
The review ran the scheduler on the sample set 269 and on a copy of last month's production
input (4 files, 364 MB in total). The effect was seen in 38 of 44 runs.

Fixed by reporting the first failing record with its line number.

## Observation 17: empty input

- **reviewer**: Chen
- **status**: resolved

While reviewing the scheduler, Chen found that it writes a warning to the log when the user cancels halfway through.
The review ran the scheduler on the sample set 842 and on a copy of last month's production
input (64 files, 226 MB in total). The effect was seen in 37 of 67 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 18: logging

- **reviewer**: Eli
- **status**: resolved

While reviewing the scheduler, Eli found that it returns a confusing message when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 637 and on a copy of last month's production
input (26 files, 570 MB in total). The effect was seen in 18 of 55 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 19: memory use

- **reviewer**: Chen
- **status**: resolved

While reviewing the scheduler, Chen found that it takes noticeably longer than expected when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 118 and on a copy of last month's production
input (25 files, 845 MB in total). The effect was seen in 15 of 44 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 20: the documentation

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it writes a warning to the log when the locale is not English.
The review ran the scheduler on the sample set 708 and on a copy of last month's production
input (18 files, 479 MB in total). The effect was seen in 39 of 53 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 21: empty input

- **reviewer**: Eli
- **status**: resolved

While reviewing the scheduler, Eli found that it repeats work that it has already done when the input mixes Windows and Unix line endings.
The review ran the scheduler on the sample set 531 and on a copy of last month's production
input (68 files, 445 MB in total). The effect was seen in 18 of 43 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 22: large files

- **reviewer**: Chen
- **status**: resolved

While reviewing the scheduler, Chen found that it ignores the configured limit when a path contains a space.
The review ran the scheduler on the sample set 148 and on a copy of last month's production
input (5 files, 525 MB in total). The effect was seen in 23 of 79 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 23: the cache

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it ignores the configured limit when the input holds a blank line at the end.
The review ran the scheduler on the sample set 676 and on a copy of last month's production
input (55 files, 759 MB in total). The effect was seen in 23 of 65 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 24: memory use

- **reviewer**: Chen
- **status**: resolved

While reviewing the scheduler, Chen found that it writes a warning to the log when two runs start within the same second.
The review ran the scheduler on the sample set 878 and on a copy of last month's production
input (33 files, 467 MB in total). The effect was seen in 16 of 73 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 25: configuration loading

- **reviewer**: Fatima
- **status**: resolved

While reviewing the scheduler, Fatima found that it ignores the configured limit when the disk is almost full.
The review ran the scheduler on the sample set 512 and on a copy of last month's production
input (7 files, 90 MB in total). The effect was seen in 8 of 75 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 26: concurrent runs

- **reviewer**: Chen
- **status**: resolved

While reviewing the scheduler, Chen found that it reports the wrong line number when a path contains a space.
The review ran the scheduler on the sample set 307 and on a copy of last month's production
input (89 files, 384 MB in total). The effect was seen in 38 of 63 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 27: the cache

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it ignores the configured limit when the input holds a blank line at the end.
The review ran the scheduler on the sample set 874 and on a copy of last month's production
input (46 files, 518 MB in total). The effect was seen in 23 of 77 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 28: the command-line options

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it writes a warning to the log when the input holds a blank line at the end.
The review ran the scheduler on the sample set 830 and on a copy of last month's production
input (9 files, 363 MB in total). The effect was seen in 2 of 49 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 29: time zones

- **reviewer**: Ben
- **status**: resolved

While reviewing the scheduler, Ben found that it writes a warning to the log when two runs start within the same second.
The review ran the scheduler on the sample set 496 and on a copy of last month's production
input (37 files, 82 MB in total). The effect was seen in 23 of 52 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 30: network timeouts

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it reports the wrong line number when the locale is not English.
The review ran the scheduler on the sample set 507 and on a copy of last month's production
input (82 files, 20 MB in total). The effect was seen in 2 of 74 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 31: the documentation

- **reviewer**: Chen
- **status**: resolved

While reviewing the scheduler, Chen found that it reports the wrong line number when the locale is not English.
The review ran the scheduler on the sample set 965 and on a copy of last month's production
input (41 files, 272 MB in total). The effect was seen in 36 of 41 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 32: the cache

- **reviewer**: Fatima
- **status**: resolved

While reviewing the scheduler, Fatima found that it writes a warning to the log when the configuration file sets a value twice.
The review ran the scheduler on the sample set 606 and on a copy of last month's production
input (82 files, 496 MB in total). The effect was seen in 5 of 46 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 33: input handling

- **reviewer**: Fatima
- **status**: resolved

While reviewing the scheduler, Fatima found that it keeps a file open longer than needed when the locale is not English.
The review ran the scheduler on the sample set 841 and on a copy of last month's production
input (68 files, 535 MB in total). The effect was seen in 26 of 77 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 34: input handling

- **reviewer**: Goran
- **status**: resolved

While reviewing the scheduler, Goran found that it repeats work that it has already done when the disk is almost full.
The review ran the scheduler on the sample set 246 and on a copy of last month's production
input (69 files, 526 MB in total). The effect was seen in 11 of 78 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 35: retries

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it returns a confusing message when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 309 and on a copy of last month's production
input (25 files, 46 MB in total). The effect was seen in 2 of 77 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 36: error messages

- **reviewer**: Hana
- **status**: resolved

While reviewing the scheduler, Hana found that it reports the wrong line number when the configuration file sets a value twice.
The review ran the scheduler on the sample set 796 and on a copy of last month's production
input (36 files, 356 MB in total). The effect was seen in 25 of 60 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 37: start-up time

- **reviewer**: Hana
- **status**: resolved

While reviewing the scheduler, Hana found that it allocates a new buffer for every record when the user cancels halfway through.
The review ran the scheduler on the sample set 986 and on a copy of last month's production
input (5 files, 65 MB in total). The effect was seen in 30 of 62 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 38: the output format

- **reviewer**: Hana
- **status**: resolved

While reviewing the scheduler, Hana found that it keeps a file open longer than needed when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 588 and on a copy of last month's production
input (71 files, 276 MB in total). The effect was seen in 25 of 78 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 39: error messages

- **reviewer**: Ben
- **status**: resolved

While reviewing the scheduler, Ben found that it takes noticeably longer than expected when the network drops for a few seconds.
The review ran the scheduler on the sample set 818 and on a copy of last month's production
input (10 files, 334 MB in total). The effect was seen in 4 of 42 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 40: the cache

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it ignores the configured limit when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 679 and on a copy of last month's production
input (48 files, 756 MB in total). The effect was seen in 6 of 75 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 41: the cache

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it keeps a file open longer than needed when the input mixes Windows and Unix line endings.
The review ran the scheduler on the sample set 431 and on a copy of last month's production
input (18 files, 870 MB in total). The effect was seen in 19 of 56 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 42: the command-line options

- **reviewer**: Fatima
- **status**: resolved

While reviewing the scheduler, Fatima found that it keeps a file open longer than needed when the input mixes Windows and Unix line endings.
The review ran the scheduler on the sample set 990 and on a copy of last month's production
input (67 files, 115 MB in total). The effect was seen in 21 of 76 runs.

Fixed by reporting the first failing record with its line number.

## Observation 43: network timeouts

- **reviewer**: Goran
- **status**: resolved

While reviewing the scheduler, Goran found that it writes a warning to the log when the input holds a blank line at the end.
The review ran the scheduler on the sample set 797 and on a copy of last month's production
input (74 files, 173 MB in total). The effect was seen in 6 of 74 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 44: Unicode text

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it repeats work that it has already done when the disk is almost full.
The review ran the scheduler on the sample set 702 and on a copy of last month's production
input (67 files, 355 MB in total). The effect was seen in 11 of 54 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 45: network timeouts

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it takes noticeably longer than expected when the input mixes Windows and Unix line endings.
The review ran the scheduler on the sample set 875 and on a copy of last month's production
input (25 files, 879 MB in total). The effect was seen in 7 of 44 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 46: start-up time

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it keeps a file open longer than needed when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 248 and on a copy of last month's production
input (25 files, 446 MB in total). The effect was seen in 6 of 47 runs.

Fixed by reporting the first failing record with its line number.

## Observation 47: the cache

- **reviewer**: Ben
- **status**: resolved

While reviewing the scheduler, Ben found that it writes a warning to the log when the user cancels halfway through.
The review ran the scheduler on the sample set 814 and on a copy of last month's production
input (66 files, 792 MB in total). The effect was seen in 23 of 59 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 48: the cache

- **reviewer**: Hana
- **status**: resolved

While reviewing the scheduler, Hana found that it repeats work that it has already done when the network drops for a few seconds.
The review ran the scheduler on the sample set 970 and on a copy of last month's production
input (10 files, 396 MB in total). The effect was seen in 5 of 45 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 49: input handling

- **reviewer**: Eli
- **status**: resolved

While reviewing the scheduler, Eli found that it keeps a file open longer than needed when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 500 and on a copy of last month's production
input (81 files, 73 MB in total). The effect was seen in 9 of 45 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 50: error messages

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it takes noticeably longer than expected when the input mixes Windows and Unix line endings.
The review ran the scheduler on the sample set 301 and on a copy of last month's production
input (5 files, 196 MB in total). The effect was seen in 4 of 75 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 51: the command-line options

- **reviewer**: Hana
- **status**: resolved

While reviewing the scheduler, Hana found that it allocates a new buffer for every record when a path contains a space.
The review ran the scheduler on the sample set 854 and on a copy of last month's production
input (18 files, 100 MB in total). The effect was seen in 11 of 54 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 52: the cache

- **reviewer**: Goran
- **status**: resolved

While reviewing the scheduler, Goran found that it repeats work that it has already done when the disk is almost full.
The review ran the scheduler on the sample set 748 and on a copy of last month's production
input (86 files, 677 MB in total). The effect was seen in 32 of 52 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 53: retries

- **reviewer**: Eli
- **status**: resolved

While reviewing the scheduler, Eli found that it returns a confusing message when the user cancels halfway through.
The review ran the scheduler on the sample set 233 and on a copy of last month's production
input (64 files, 295 MB in total). The effect was seen in 19 of 65 runs.

Fixed by reporting the first failing record with its line number.

## Observation 54: concurrent runs

- **reviewer**: Hana
- **status**: resolved

While reviewing the scheduler, Hana found that it takes noticeably longer than expected when the locale is not English.
The review ran the scheduler on the sample set 612 and on a copy of last month's production
input (55 files, 189 MB in total). The effect was seen in 16 of 67 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 55: retries

- **reviewer**: Chen
- **status**: resolved

While reviewing the scheduler, Chen found that it writes a warning to the log when the disk is almost full.
The review ran the scheduler on the sample set 515 and on a copy of last month's production
input (53 files, 360 MB in total). The effect was seen in 15 of 74 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 56: time zones

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it allocates a new buffer for every record when a path contains a space.
The review ran the scheduler on the sample set 605 and on a copy of last month's production
input (30 files, 472 MB in total). The effect was seen in 33 of 57 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 57: empty input

- **reviewer**: Ben
- **status**: resolved

While reviewing the scheduler, Ben found that it keeps a file open longer than needed when the input holds a blank line at the end.
The review ran the scheduler on the sample set 202 and on a copy of last month's production
input (64 files, 537 MB in total). The effect was seen in 4 of 47 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 58: the cache

- **reviewer**: Ben
- **status**: resolved

While reviewing the scheduler, Ben found that it takes noticeably longer than expected when the disk is almost full.
The review ran the scheduler on the sample set 535 and on a copy of last month's production
input (85 files, 671 MB in total). The effect was seen in 22 of 76 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 59: input handling

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it ignores the configured limit when the disk is almost full.
The review ran the scheduler on the sample set 739 and on a copy of last month's production
input (12 files, 660 MB in total). The effect was seen in 23 of 60 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 60: the output format

- **reviewer**: Goran
- **status**: resolved

While reviewing the scheduler, Goran found that it allocates a new buffer for every record when the locale is not English.
The review ran the scheduler on the sample set 655 and on a copy of last month's production
input (40 files, 114 MB in total). The effect was seen in 23 of 67 runs.

Fixed by reporting the first failing record with its line number.

## Observation 61: concurrent runs

- **reviewer**: Hana
- **status**: resolved

While reviewing the scheduler, Hana found that it keeps a file open longer than needed when the input holds a blank line at the end.
The review ran the scheduler on the sample set 961 and on a copy of last month's production
input (82 files, 632 MB in total). The effect was seen in 30 of 46 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 62: logging

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it keeps a file open longer than needed when the user cancels halfway through.
The review ran the scheduler on the sample set 647 and on a copy of last month's production
input (50 files, 400 MB in total). The effect was seen in 3 of 48 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 63: start-up time

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it returns a confusing message when a path contains a space.
The review ran the scheduler on the sample set 611 and on a copy of last month's production
input (44 files, 174 MB in total). The effect was seen in 38 of 71 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 64: empty input

- **reviewer**: Fatima
- **status**: resolved

While reviewing the scheduler, Fatima found that it returns a confusing message when a path contains a space.
The review ran the scheduler on the sample set 101 and on a copy of last month's production
input (57 files, 226 MB in total). The effect was seen in 5 of 52 runs.

Fixed by reporting the first failing record with its line number.

## Observation 65: the output format

- **reviewer**: Hana
- **status**: resolved

While reviewing the scheduler, Hana found that it allocates a new buffer for every record when two runs start within the same second.
The review ran the scheduler on the sample set 388 and on a copy of last month's production
input (77 files, 812 MB in total). The effect was seen in 24 of 52 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 66: configuration loading

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it ignores the configured limit when two runs start within the same second.
The review ran the scheduler on the sample set 325 and on a copy of last month's production
input (75 files, 497 MB in total). The effect was seen in 20 of 78 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 67: logging

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it ignores the configured limit when the input holds a blank line at the end.
The review ran the scheduler on the sample set 760 and on a copy of last month's production
input (57 files, 301 MB in total). The effect was seen in 11 of 46 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 68: error messages

- **reviewer**: Goran
- **status**: resolved

While reviewing the scheduler, Goran found that it writes a warning to the log when the disk is almost full.
The review ran the scheduler on the sample set 283 and on a copy of last month's production
input (70 files, 739 MB in total). The effect was seen in 8 of 59 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 69: input handling

- **reviewer**: Eli
- **status**: resolved

While reviewing the scheduler, Eli found that it reports the wrong line number when two runs start within the same second.
The review ran the scheduler on the sample set 284 and on a copy of last month's production
input (62 files, 230 MB in total). The effect was seen in 33 of 44 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 70: large files

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it repeats work that it has already done when the input holds a blank line at the end.
The review ran the scheduler on the sample set 454 and on a copy of last month's production
input (84 files, 124 MB in total). The effect was seen in 11 of 79 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 71: time zones

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it keeps a file open longer than needed when the configuration file sets a value twice.
The review ran the scheduler on the sample set 856 and on a copy of last month's production
input (72 files, 659 MB in total). The effect was seen in 10 of 74 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 72: the output format

- **reviewer**: Eli
- **status**: resolved

While reviewing the scheduler, Eli found that it keeps a file open longer than needed when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 692 and on a copy of last month's production
input (14 files, 297 MB in total). The effect was seen in 23 of 60 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 73: configuration loading

- **reviewer**: Eli
- **status**: resolved

While reviewing the scheduler, Eli found that it reports the wrong line number when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 455 and on a copy of last month's production
input (40 files, 155 MB in total). The effect was seen in 28 of 66 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 74: configuration loading

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it takes noticeably longer than expected when a path contains a space.
The review ran the scheduler on the sample set 507 and on a copy of last month's production
input (54 files, 380 MB in total). The effect was seen in 30 of 64 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 75: error messages

- **reviewer**: Chen
- **status**: resolved

While reviewing the scheduler, Chen found that it ignores the configured limit when the input holds a blank line at the end.
The review ran the scheduler on the sample set 427 and on a copy of last month's production
input (23 files, 312 MB in total). The effect was seen in 7 of 62 runs.

Fixed by reporting the first failing record with its line number.

## Observation 76: the command-line options

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it writes a warning to the log when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 658 and on a copy of last month's production
input (62 files, 161 MB in total). The effect was seen in 10 of 80 runs.

Fixed by reporting the first failing record with its line number.

## Observation 77: the cache

- **reviewer**: Chen
- **status**: resolved

While reviewing the scheduler, Chen found that it returns a confusing message when the input holds a blank line at the end.
The review ran the scheduler on the sample set 720 and on a copy of last month's production
input (12 files, 765 MB in total). The effect was seen in 17 of 62 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 78: time zones

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it allocates a new buffer for every record when the locale is not English.
The review ran the scheduler on the sample set 728 and on a copy of last month's production
input (63 files, 261 MB in total). The effect was seen in 37 of 55 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 79: retries

- **reviewer**: Fatima
- **status**: resolved

While reviewing the scheduler, Fatima found that it repeats work that it has already done when two runs start within the same second.
The review ran the scheduler on the sample set 531 and on a copy of last month's production
input (27 files, 641 MB in total). The effect was seen in 6 of 50 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 80: large files

- **reviewer**: Goran
- **status**: resolved

While reviewing the scheduler, Goran found that it returns a confusing message when the input mixes Windows and Unix line endings.
The review ran the scheduler on the sample set 861 and on a copy of last month's production
input (4 files, 791 MB in total). The effect was seen in 39 of 50 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 81: the documentation

- **reviewer**: Chen
- **status**: resolved

While reviewing the scheduler, Chen found that it ignores the configured limit when the input mixes Windows and Unix line endings.
The review ran the scheduler on the sample set 649 and on a copy of last month's production
input (45 files, 411 MB in total). The effect was seen in 39 of 42 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 82: start-up time

- **reviewer**: Eli
- **status**: resolved

While reviewing the scheduler, Eli found that it writes a warning to the log when two runs start within the same second.
The review ran the scheduler on the sample set 186 and on a copy of last month's production
input (34 files, 818 MB in total). The effect was seen in 21 of 76 runs.

Fixed by reporting the first failing record with its line number.

## Observation 83: the output format

- **reviewer**: Ben
- **status**: resolved

While reviewing the scheduler, Ben found that it takes noticeably longer than expected when the disk is almost full.
The review ran the scheduler on the sample set 730 and on a copy of last month's production
input (45 files, 489 MB in total). The effect was seen in 23 of 56 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 84: configuration loading

- **reviewer**: Chen
- **status**: resolved

While reviewing the scheduler, Chen found that it takes noticeably longer than expected when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 869 and on a copy of last month's production
input (50 files, 742 MB in total). The effect was seen in 15 of 79 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 85: empty input

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it keeps a file open longer than needed when the locale is not English.
The review ran the scheduler on the sample set 721 and on a copy of last month's production
input (82 files, 829 MB in total). The effect was seen in 22 of 79 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 86: the command-line options

- **reviewer**: Eli
- **status**: resolved

While reviewing the scheduler, Eli found that it returns a confusing message when the user cancels halfway through.
The review ran the scheduler on the sample set 634 and on a copy of last month's production
input (17 files, 106 MB in total). The effect was seen in 32 of 72 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 87: logging

- **reviewer**: Chen
- **status**: resolved

While reviewing the scheduler, Chen found that it takes noticeably longer than expected when the configuration file sets a value twice.
The review ran the scheduler on the sample set 994 and on a copy of last month's production
input (17 files, 167 MB in total). The effect was seen in 3 of 65 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 88: the documentation

- **reviewer**: Eli
- **status**: resolved

While reviewing the scheduler, Eli found that it returns a confusing message when a path contains a space.
The review ran the scheduler on the sample set 624 and on a copy of last month's production
input (7 files, 796 MB in total). The effect was seen in 38 of 43 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 89: configuration loading

- **reviewer**: Hana
- **status**: resolved

While reviewing the scheduler, Hana found that it takes noticeably longer than expected when the input holds a blank line at the end.
The review ran the scheduler on the sample set 403 and on a copy of last month's production
input (76 files, 352 MB in total). The effect was seen in 36 of 51 runs.

Fixed by reporting the first failing record with its line number.

## Observation 90: empty input

- **reviewer**: Fatima
- **status**: resolved

While reviewing the scheduler, Fatima found that it writes a warning to the log when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 859 and on a copy of last month's production
input (76 files, 188 MB in total). The effect was seen in 10 of 72 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 91: logging

- **reviewer**: Goran
- **status**: resolved

While reviewing the scheduler, Goran found that it allocates a new buffer for every record when the user cancels halfway through.
The review ran the scheduler on the sample set 141 and on a copy of last month's production
input (85 files, 356 MB in total). The effect was seen in 3 of 43 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 92: memory use

- **reviewer**: Ben
- **status**: resolved

While reviewing the scheduler, Ben found that it returns a confusing message when the user cancels halfway through.
The review ran the scheduler on the sample set 781 and on a copy of last month's production
input (88 files, 563 MB in total). The effect was seen in 8 of 46 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 93: file permissions

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it writes a warning to the log when the disk is almost full.
The review ran the scheduler on the sample set 683 and on a copy of last month's production
input (25 files, 484 MB in total). The effect was seen in 19 of 72 runs.

Fixed by reporting the first failing record with its line number.

## Observation 94: network timeouts

- **reviewer**: Fatima
- **status**: resolved

While reviewing the scheduler, Fatima found that it ignores the configured limit when the user cancels halfway through.
The review ran the scheduler on the sample set 659 and on a copy of last month's production
input (49 files, 45 MB in total). The effect was seen in 30 of 46 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 95: file permissions

- **reviewer**: Ben
- **status**: resolved

While reviewing the scheduler, Ben found that it takes noticeably longer than expected when the input mixes Windows and Unix line endings.
The review ran the scheduler on the sample set 785 and on a copy of last month's production
input (40 files, 715 MB in total). The effect was seen in 2 of 54 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 96: logging

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it reports the wrong line number when two runs start within the same second.
The review ran the scheduler on the sample set 617 and on a copy of last month's production
input (49 files, 889 MB in total). The effect was seen in 34 of 79 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 97: the output format

- **reviewer**: Eli
- **status**: resolved

While reviewing the scheduler, Eli found that it takes noticeably longer than expected when the input mixes Windows and Unix line endings.
The review ran the scheduler on the sample set 549 and on a copy of last month's production
input (5 files, 568 MB in total). The effect was seen in 18 of 50 runs.

Fixed by reporting the first failing record with its line number.

## Observation 98: input handling

- **reviewer**: Fatima
- **status**: resolved

While reviewing the scheduler, Fatima found that it repeats work that it has already done when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 596 and on a copy of last month's production
input (9 files, 523 MB in total). The effect was seen in 30 of 65 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 99: start-up time

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it ignores the configured limit when the disk is almost full.
The review ran the scheduler on the sample set 998 and on a copy of last month's production
input (56 files, 582 MB in total). The effect was seen in 7 of 74 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 100: input handling

- **reviewer**: Goran
- **status**: resolved

While reviewing the scheduler, Goran found that it reports the wrong line number when a path contains a space.
The review ran the scheduler on the sample set 640 and on a copy of last month's production
input (41 files, 144 MB in total). The effect was seen in 38 of 65 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 101: start-up time

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it allocates a new buffer for every record when the disk is almost full.
The review ran the scheduler on the sample set 556 and on a copy of last month's production
input (70 files, 200 MB in total). The effect was seen in 2 of 79 runs.

Fixed by reporting the first failing record with its line number.

## Observation 102: time zones

- **reviewer**: Fatima
- **status**: resolved

While reviewing the scheduler, Fatima found that it allocates a new buffer for every record when the locale is not English.
The review ran the scheduler on the sample set 264 and on a copy of last month's production
input (16 files, 53 MB in total). The effect was seen in 36 of 54 runs.

Fixed by reporting the first failing record with its line number.

## Observation 103: memory use

- **reviewer**: Ben
- **status**: resolved

While reviewing the scheduler, Ben found that it repeats work that it has already done when two runs start within the same second.
The review ran the scheduler on the sample set 137 and on a copy of last month's production
input (60 files, 210 MB in total). The effect was seen in 16 of 46 runs.

Fixed by reporting the first failing record with its line number.

## Observation 104: the cache

- **reviewer**: Hana
- **status**: resolved

While reviewing the scheduler, Hana found that it ignores the configured limit when the input holds a blank line at the end.
The review ran the scheduler on the sample set 514 and on a copy of last month's production
input (26 files, 312 MB in total). The effect was seen in 38 of 60 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 105: error messages

- **reviewer**: Dana
- **status**: open

While reviewing the scheduler, Dana found that it reports the wrong line number when the input mixes Windows and Unix line endings.
The review ran the scheduler on the sample set 684 and on a copy of last month's production
input (84 files, 31 MB in total). The effect was seen in 36 of 49 runs.

No fix has been agreed yet; the owner still needs to choose an approach.

## Observation 106: network timeouts

- **reviewer**: Ben
- **status**: resolved

While reviewing the scheduler, Ben found that it reports the wrong line number when the user cancels halfway through.
The review ran the scheduler on the sample set 459 and on a copy of last month's production
input (74 files, 100 MB in total). The effect was seen in 27 of 47 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 107: retries

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it allocates a new buffer for every record when the locale is not English.
The review ran the scheduler on the sample set 540 and on a copy of last month's production
input (72 files, 328 MB in total). The effect was seen in 13 of 45 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 108: logging

- **reviewer**: Goran
- **status**: resolved

While reviewing the scheduler, Goran found that it writes a warning to the log when the input mixes Windows and Unix line endings.
The review ran the scheduler on the sample set 670 and on a copy of last month's production
input (67 files, 656 MB in total). The effect was seen in 30 of 67 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 109: memory use

- **reviewer**: Chen
- **status**: resolved

While reviewing the scheduler, Chen found that it allocates a new buffer for every record when the input holds a blank line at the end.
The review ran the scheduler on the sample set 507 and on a copy of last month's production
input (70 files, 307 MB in total). The effect was seen in 4 of 47 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 110: configuration loading

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it takes noticeably longer than expected when a path contains a space.
The review ran the scheduler on the sample set 836 and on a copy of last month's production
input (8 files, 513 MB in total). The effect was seen in 8 of 75 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 111: file permissions

- **reviewer**: Chen
- **status**: resolved

While reviewing the scheduler, Chen found that it keeps a file open longer than needed when the input mixes Windows and Unix line endings.
The review ran the scheduler on the sample set 881 and on a copy of last month's production
input (63 files, 275 MB in total). The effect was seen in 28 of 55 runs.

Fixed by reporting the first failing record with its line number.

## Observation 112: concurrent runs

- **reviewer**: Hana
- **status**: resolved

While reviewing the scheduler, Hana found that it keeps a file open longer than needed when the configuration file sets a value twice.
The review ran the scheduler on the sample set 801 and on a copy of last month's production
input (15 files, 16 MB in total). The effect was seen in 17 of 75 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 113: the cache

- **reviewer**: Goran
- **status**: resolved

While reviewing the scheduler, Goran found that it takes noticeably longer than expected when two runs start within the same second.
The review ran the scheduler on the sample set 122 and on a copy of last month's production
input (36 files, 50 MB in total). The effect was seen in 16 of 41 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 114: large files

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it keeps a file open longer than needed when the locale is not English.
The review ran the scheduler on the sample set 243 and on a copy of last month's production
input (17 files, 194 MB in total). The effect was seen in 14 of 45 runs.

Fixed by reporting the first failing record with its line number.

## Observation 115: memory use

- **reviewer**: Goran
- **status**: resolved

While reviewing the scheduler, Goran found that it ignores the configured limit when two runs start within the same second.
The review ran the scheduler on the sample set 234 and on a copy of last month's production
input (19 files, 691 MB in total). The effect was seen in 21 of 69 runs.

Fixed by reporting the first failing record with its line number.

## Observation 116: start-up time

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it repeats work that it has already done when the user cancels halfway through.
The review ran the scheduler on the sample set 202 and on a copy of last month's production
input (30 files, 295 MB in total). The effect was seen in 15 of 45 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 117: the command-line options

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it allocates a new buffer for every record when the locale is not English.
The review ran the scheduler on the sample set 975 and on a copy of last month's production
input (18 files, 626 MB in total). The effect was seen in 39 of 52 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 118: start-up time

- **reviewer**: Ada
- **status**: resolved

While reviewing the scheduler, Ada found that it repeats work that it has already done when the configuration file sets a value twice.
The review ran the scheduler on the sample set 606 and on a copy of last month's production
input (47 files, 76 MB in total). The effect was seen in 22 of 63 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 119: retries

- **reviewer**: Fatima
- **status**: resolved

While reviewing the scheduler, Fatima found that it allocates a new buffer for every record when two runs start within the same second.
The review ran the scheduler on the sample set 646 and on a copy of last month's production
input (47 files, 524 MB in total). The effect was seen in 23 of 52 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 120: the output format

- **reviewer**: Fatima
- **status**: resolved

While reviewing the scheduler, Fatima found that it reports the wrong line number when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 575 and on a copy of last month's production
input (37 files, 425 MB in total). The effect was seen in 37 of 43 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 121: memory use

- **reviewer**: Eli
- **status**: resolved

While reviewing the scheduler, Eli found that it ignores the configured limit when the locale is not English.
The review ran the scheduler on the sample set 300 and on a copy of last month's production
input (65 files, 626 MB in total). The effect was seen in 26 of 48 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 122: error messages

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it allocates a new buffer for every record when a path contains a space.
The review ran the scheduler on the sample set 894 and on a copy of last month's production
input (38 files, 514 MB in total). The effect was seen in 40 of 70 runs.

Fixed by reporting the first failing record with its line number.

## Observation 123: the documentation

- **reviewer**: Ben
- **status**: resolved

While reviewing the scheduler, Ben found that it allocates a new buffer for every record when the disk is almost full.
The review ran the scheduler on the sample set 332 and on a copy of last month's production
input (62 files, 116 MB in total). The effect was seen in 12 of 79 runs.

Fixed by reporting the first failing record with its line number.

## Observation 124: time zones

- **reviewer**: Ben
- **status**: resolved

While reviewing the scheduler, Ben found that it takes noticeably longer than expected when the user cancels halfway through.
The review ran the scheduler on the sample set 325 and on a copy of last month's production
input (34 files, 685 MB in total). The effect was seen in 27 of 42 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 125: configuration loading

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it repeats work that it has already done when the user cancels halfway through.
The review ran the scheduler on the sample set 402 and on a copy of last month's production
input (68 files, 214 MB in total). The effect was seen in 6 of 76 runs.

Fixed by reporting the first failing record with its line number.

## Observation 126: empty input

- **reviewer**: Eli
- **status**: resolved

While reviewing the scheduler, Eli found that it repeats work that it has already done when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 913 and on a copy of last month's production
input (46 files, 601 MB in total). The effect was seen in 40 of 73 runs.

Fixed by reporting the first failing record with its line number.

## Observation 127: retries

- **reviewer**: Eli
- **status**: resolved

While reviewing the scheduler, Eli found that it allocates a new buffer for every record when the network drops for a few seconds.
The review ran the scheduler on the sample set 697 and on a copy of last month's production
input (7 files, 226 MB in total). The effect was seen in 37 of 56 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 128: Unicode text

- **reviewer**: Dana
- **status**: resolved

While reviewing the scheduler, Dana found that it writes a warning to the log when a path contains a space.
The review ran the scheduler on the sample set 300 and on a copy of last month's production
input (55 files, 869 MB in total). The effect was seen in 17 of 73 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 129: start-up time

- **reviewer**: Ben
- **status**: resolved

While reviewing the scheduler, Ben found that it repeats work that it has already done when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 604 and on a copy of last month's production
input (57 files, 221 MB in total). The effect was seen in 33 of 52 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 130: memory use

- **reviewer**: Hana
- **status**: resolved

While reviewing the scheduler, Hana found that it writes a warning to the log when a record is longer than 64 KiB.
The review ran the scheduler on the sample set 298 and on a copy of last month's production
input (18 files, 650 MB in total). The effect was seen in 25 of 61 runs.

Fixed by reusing the earlier result; the timing test shows the gain.
