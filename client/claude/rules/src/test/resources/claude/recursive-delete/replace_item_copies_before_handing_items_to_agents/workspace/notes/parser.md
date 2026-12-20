# Review Notes: parser

These notes collect what the reviews of the parser found. Each observation records its status: `resolved` or `open`.

## Observation 1: the documentation

- **reviewer**: Goran
- **status**: resolved

While reviewing the parser, Goran found that it takes noticeably longer than expected when the user cancels halfway through.
The review ran the parser on the sample set 400 and on a copy of last month's production
input (30 files, 587 MB in total). The effect was seen in 24 of 79 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 2: concurrent runs

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it writes a warning to the log when the locale is not English.
The review ran the parser on the sample set 340 and on a copy of last month's production
input (24 files, 768 MB in total). The effect was seen in 32 of 76 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 3: configuration loading

- **reviewer**: Hana
- **status**: resolved

While reviewing the parser, Hana found that it ignores the configured limit when the configuration file sets a value twice.
The review ran the parser on the sample set 353 and on a copy of last month's production
input (17 files, 750 MB in total). The effect was seen in 37 of 55 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 4: empty input

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it writes a warning to the log when the input holds a blank line at the end.
The review ran the parser on the sample set 610 and on a copy of last month's production
input (10 files, 212 MB in total). The effect was seen in 5 of 49 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 5: Unicode text

- **reviewer**: Eli
- **status**: resolved

While reviewing the parser, Eli found that it returns a confusing message when the disk is almost full.
The review ran the parser on the sample set 430 and on a copy of last month's production
input (21 files, 484 MB in total). The effect was seen in 2 of 76 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 6: logging

- **reviewer**: Hana
- **status**: resolved

While reviewing the parser, Hana found that it allocates a new buffer for every record when a path contains a space.
The review ran the parser on the sample set 213 and on a copy of last month's production
input (40 files, 871 MB in total). The effect was seen in 9 of 52 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 7: input handling

- **reviewer**: Hana
- **status**: resolved

While reviewing the parser, Hana found that it repeats work that it has already done when the user cancels halfway through.
The review ran the parser on the sample set 334 and on a copy of last month's production
input (57 files, 152 MB in total). The effect was seen in 35 of 63 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 8: the documentation

- **reviewer**: Ben
- **status**: resolved

While reviewing the parser, Ben found that it writes a warning to the log when the disk is almost full.
The review ran the parser on the sample set 271 and on a copy of last month's production
input (47 files, 593 MB in total). The effect was seen in 11 of 43 runs.

Fixed by reporting the first failing record with its line number.

## Observation 9: input handling

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it writes a warning to the log when a path contains a space.
The review ran the parser on the sample set 470 and on a copy of last month's production
input (4 files, 147 MB in total). The effect was seen in 31 of 47 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 10: logging

- **reviewer**: Eli
- **status**: resolved

While reviewing the parser, Eli found that it writes a warning to the log when the locale is not English.
The review ran the parser on the sample set 870 and on a copy of last month's production
input (41 files, 461 MB in total). The effect was seen in 17 of 59 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 11: the documentation

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it allocates a new buffer for every record when the input mixes Windows and Unix line endings.
The review ran the parser on the sample set 811 and on a copy of last month's production
input (80 files, 462 MB in total). The effect was seen in 25 of 43 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 12: configuration loading

- **reviewer**: Hana
- **status**: resolved

While reviewing the parser, Hana found that it allocates a new buffer for every record when the locale is not English.
The review ran the parser on the sample set 177 and on a copy of last month's production
input (63 files, 624 MB in total). The effect was seen in 12 of 48 runs.

Fixed by reporting the first failing record with its line number.

## Observation 13: the output format

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it allocates a new buffer for every record when two runs start within the same second.
The review ran the parser on the sample set 213 and on a copy of last month's production
input (19 files, 758 MB in total). The effect was seen in 14 of 65 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 14: file permissions

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it takes noticeably longer than expected when the network drops for a few seconds.
The review ran the parser on the sample set 356 and on a copy of last month's production
input (45 files, 713 MB in total). The effect was seen in 17 of 71 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 15: input handling

- **reviewer**: Goran
- **status**: resolved

While reviewing the parser, Goran found that it returns a confusing message when the network drops for a few seconds.
The review ran the parser on the sample set 460 and on a copy of last month's production
input (45 files, 318 MB in total). The effect was seen in 18 of 59 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 16: logging

- **reviewer**: Dana
- **status**: open

While reviewing the parser, Dana found that it reports the wrong line number when two runs start within the same second.
The review ran the parser on the sample set 712 and on a copy of last month's production
input (63 files, 10 MB in total). The effect was seen in 39 of 76 runs.

No fix has been agreed yet; the owner still needs to choose an approach.

## Observation 17: memory use

- **reviewer**: Ben
- **status**: resolved

While reviewing the parser, Ben found that it keeps a file open longer than needed when the network drops for a few seconds.
The review ran the parser on the sample set 525 and on a copy of last month's production
input (81 files, 258 MB in total). The effect was seen in 8 of 75 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 18: Unicode text

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it keeps a file open longer than needed when the locale is not English.
The review ran the parser on the sample set 193 and on a copy of last month's production
input (13 files, 273 MB in total). The effect was seen in 21 of 46 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 19: Unicode text

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it allocates a new buffer for every record when a path contains a space.
The review ran the parser on the sample set 871 and on a copy of last month's production
input (90 files, 131 MB in total). The effect was seen in 7 of 61 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 20: input handling

- **reviewer**: Hana
- **status**: resolved

While reviewing the parser, Hana found that it keeps a file open longer than needed when the input holds a blank line at the end.
The review ran the parser on the sample set 849 and on a copy of last month's production
input (13 files, 327 MB in total). The effect was seen in 31 of 79 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 21: time zones

- **reviewer**: Ben
- **status**: resolved

While reviewing the parser, Ben found that it repeats work that it has already done when two runs start within the same second.
The review ran the parser on the sample set 753 and on a copy of last month's production
input (13 files, 602 MB in total). The effect was seen in 17 of 79 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 22: Unicode text

- **reviewer**: Chen
- **status**: resolved

While reviewing the parser, Chen found that it returns a confusing message when a path contains a space.
The review ran the parser on the sample set 477 and on a copy of last month's production
input (10 files, 854 MB in total). The effect was seen in 15 of 80 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 23: start-up time

- **reviewer**: Chen
- **status**: resolved

While reviewing the parser, Chen found that it takes noticeably longer than expected when the input mixes Windows and Unix line endings.
The review ran the parser on the sample set 410 and on a copy of last month's production
input (67 files, 601 MB in total). The effect was seen in 36 of 48 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 24: the command-line options

- **reviewer**: Chen
- **status**: resolved

While reviewing the parser, Chen found that it allocates a new buffer for every record when the input mixes Windows and Unix line endings.
The review ran the parser on the sample set 368 and on a copy of last month's production
input (39 files, 489 MB in total). The effect was seen in 7 of 80 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 25: large files

- **reviewer**: Ben
- **status**: resolved

While reviewing the parser, Ben found that it takes noticeably longer than expected when a record is longer than 64 KiB.
The review ran the parser on the sample set 886 and on a copy of last month's production
input (78 files, 107 MB in total). The effect was seen in 40 of 55 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 26: file permissions

- **reviewer**: Ben
- **status**: resolved

While reviewing the parser, Ben found that it ignores the configured limit when a record is longer than 64 KiB.
The review ran the parser on the sample set 916 and on a copy of last month's production
input (21 files, 841 MB in total). The effect was seen in 38 of 71 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 27: memory use

- **reviewer**: Hana
- **status**: resolved

While reviewing the parser, Hana found that it takes noticeably longer than expected when a path contains a space.
The review ran the parser on the sample set 760 and on a copy of last month's production
input (74 files, 280 MB in total). The effect was seen in 9 of 62 runs.

Fixed by reporting the first failing record with its line number.

## Observation 28: memory use

- **reviewer**: Fatima
- **status**: resolved

While reviewing the parser, Fatima found that it keeps a file open longer than needed when the network drops for a few seconds.
The review ran the parser on the sample set 639 and on a copy of last month's production
input (42 files, 159 MB in total). The effect was seen in 30 of 55 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 29: memory use

- **reviewer**: Fatima
- **status**: resolved

While reviewing the parser, Fatima found that it writes a warning to the log when the network drops for a few seconds.
The review ran the parser on the sample set 763 and on a copy of last month's production
input (70 files, 210 MB in total). The effect was seen in 38 of 54 runs.

Fixed by reporting the first failing record with its line number.

## Observation 30: memory use

- **reviewer**: Goran
- **status**: resolved

While reviewing the parser, Goran found that it repeats work that it has already done when the configuration file sets a value twice.
The review ran the parser on the sample set 623 and on a copy of last month's production
input (58 files, 651 MB in total). The effect was seen in 32 of 51 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 31: network timeouts

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it returns a confusing message when a record is longer than 64 KiB.
The review ran the parser on the sample set 458 and on a copy of last month's production
input (62 files, 236 MB in total). The effect was seen in 27 of 59 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 32: the output format

- **reviewer**: Hana
- **status**: resolved

While reviewing the parser, Hana found that it reports the wrong line number when the input holds a blank line at the end.
The review ran the parser on the sample set 608 and on a copy of last month's production
input (36 files, 460 MB in total). The effect was seen in 8 of 56 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 33: the command-line options

- **reviewer**: Hana
- **status**: resolved

While reviewing the parser, Hana found that it takes noticeably longer than expected when the configuration file sets a value twice.
The review ran the parser on the sample set 603 and on a copy of last month's production
input (3 files, 296 MB in total). The effect was seen in 6 of 68 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 34: file permissions

- **reviewer**: Goran
- **status**: resolved

While reviewing the parser, Goran found that it repeats work that it has already done when the configuration file sets a value twice.
The review ran the parser on the sample set 264 and on a copy of last month's production
input (71 files, 195 MB in total). The effect was seen in 3 of 45 runs.

Fixed by reporting the first failing record with its line number.

## Observation 35: file permissions

- **reviewer**: Goran
- **status**: resolved

While reviewing the parser, Goran found that it allocates a new buffer for every record when the locale is not English.
The review ran the parser on the sample set 805 and on a copy of last month's production
input (3 files, 873 MB in total). The effect was seen in 12 of 51 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 36: the output format

- **reviewer**: Chen
- **status**: resolved

While reviewing the parser, Chen found that it keeps a file open longer than needed when the disk is almost full.
The review ran the parser on the sample set 445 and on a copy of last month's production
input (16 files, 803 MB in total). The effect was seen in 35 of 80 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 37: logging

- **reviewer**: Eli
- **status**: resolved

While reviewing the parser, Eli found that it repeats work that it has already done when a record is longer than 64 KiB.
The review ran the parser on the sample set 473 and on a copy of last month's production
input (37 files, 507 MB in total). The effect was seen in 3 of 70 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 38: configuration loading

- **reviewer**: Fatima
- **status**: resolved

While reviewing the parser, Fatima found that it returns a confusing message when the input mixes Windows and Unix line endings.
The review ran the parser on the sample set 317 and on a copy of last month's production
input (48 files, 541 MB in total). The effect was seen in 8 of 48 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 39: concurrent runs

- **reviewer**: Hana
- **status**: resolved

While reviewing the parser, Hana found that it takes noticeably longer than expected when the configuration file sets a value twice.
The review ran the parser on the sample set 145 and on a copy of last month's production
input (47 files, 836 MB in total). The effect was seen in 40 of 61 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 40: Unicode text

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it returns a confusing message when the locale is not English.
The review ran the parser on the sample set 303 and on a copy of last month's production
input (36 files, 812 MB in total). The effect was seen in 23 of 44 runs.

Fixed by reporting the first failing record with its line number.

## Observation 41: the documentation

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it allocates a new buffer for every record when the input holds a blank line at the end.
The review ran the parser on the sample set 360 and on a copy of last month's production
input (74 files, 727 MB in total). The effect was seen in 7 of 53 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 42: memory use

- **reviewer**: Chen
- **status**: resolved

While reviewing the parser, Chen found that it ignores the configured limit when the configuration file sets a value twice.
The review ran the parser on the sample set 321 and on a copy of last month's production
input (63 files, 79 MB in total). The effect was seen in 35 of 74 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 43: network timeouts

- **reviewer**: Hana
- **status**: resolved

While reviewing the parser, Hana found that it ignores the configured limit when the user cancels halfway through.
The review ran the parser on the sample set 543 and on a copy of last month's production
input (71 files, 529 MB in total). The effect was seen in 16 of 69 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 44: retries

- **reviewer**: Goran
- **status**: resolved

While reviewing the parser, Goran found that it writes a warning to the log when the network drops for a few seconds.
The review ran the parser on the sample set 316 and on a copy of last month's production
input (47 files, 770 MB in total). The effect was seen in 7 of 53 runs.

Fixed by reporting the first failing record with its line number.

## Observation 45: configuration loading

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it keeps a file open longer than needed when the input mixes Windows and Unix line endings.
The review ran the parser on the sample set 499 and on a copy of last month's production
input (89 files, 421 MB in total). The effect was seen in 8 of 57 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 46: memory use

- **reviewer**: Ben
- **status**: resolved

While reviewing the parser, Ben found that it returns a confusing message when the locale is not English.
The review ran the parser on the sample set 374 and on a copy of last month's production
input (42 files, 800 MB in total). The effect was seen in 30 of 47 runs.

Fixed by reporting the first failing record with its line number.

## Observation 47: time zones

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it returns a confusing message when the user cancels halfway through.
The review ran the parser on the sample set 607 and on a copy of last month's production
input (48 files, 137 MB in total). The effect was seen in 3 of 77 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 48: concurrent runs

- **reviewer**: Fatima
- **status**: resolved

While reviewing the parser, Fatima found that it ignores the configured limit when the network drops for a few seconds.
The review ran the parser on the sample set 165 and on a copy of last month's production
input (62 files, 806 MB in total). The effect was seen in 34 of 43 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 49: empty input

- **reviewer**: Chen
- **status**: resolved

While reviewing the parser, Chen found that it ignores the configured limit when a path contains a space.
The review ran the parser on the sample set 577 and on a copy of last month's production
input (34 files, 68 MB in total). The effect was seen in 39 of 43 runs.

Fixed by reporting the first failing record with its line number.

## Observation 50: Unicode text

- **reviewer**: Chen
- **status**: resolved

While reviewing the parser, Chen found that it reports the wrong line number when the locale is not English.
The review ran the parser on the sample set 356 and on a copy of last month's production
input (27 files, 680 MB in total). The effect was seen in 7 of 57 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 51: start-up time

- **reviewer**: Eli
- **status**: resolved

While reviewing the parser, Eli found that it takes noticeably longer than expected when the user cancels halfway through.
The review ran the parser on the sample set 402 and on a copy of last month's production
input (22 files, 130 MB in total). The effect was seen in 31 of 52 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 52: configuration loading

- **reviewer**: Hana
- **status**: resolved

While reviewing the parser, Hana found that it writes a warning to the log when a record is longer than 64 KiB.
The review ran the parser on the sample set 907 and on a copy of last month's production
input (73 files, 348 MB in total). The effect was seen in 7 of 41 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 53: configuration loading

- **reviewer**: Chen
- **status**: resolved

While reviewing the parser, Chen found that it takes noticeably longer than expected when a path contains a space.
The review ran the parser on the sample set 292 and on a copy of last month's production
input (6 files, 666 MB in total). The effect was seen in 13 of 65 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 54: error messages

- **reviewer**: Ben
- **status**: resolved

While reviewing the parser, Ben found that it ignores the configured limit when the input holds a blank line at the end.
The review ran the parser on the sample set 166 and on a copy of last month's production
input (58 files, 21 MB in total). The effect was seen in 20 of 47 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 55: large files

- **reviewer**: Hana
- **status**: resolved

While reviewing the parser, Hana found that it writes a warning to the log when the input holds a blank line at the end.
The review ran the parser on the sample set 723 and on a copy of last month's production
input (24 files, 745 MB in total). The effect was seen in 33 of 48 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 56: Unicode text

- **reviewer**: Fatima
- **status**: resolved

While reviewing the parser, Fatima found that it takes noticeably longer than expected when the input mixes Windows and Unix line endings.
The review ran the parser on the sample set 666 and on a copy of last month's production
input (20 files, 101 MB in total). The effect was seen in 7 of 47 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 57: large files

- **reviewer**: Ben
- **status**: resolved

While reviewing the parser, Ben found that it ignores the configured limit when the user cancels halfway through.
The review ran the parser on the sample set 102 and on a copy of last month's production
input (40 files, 518 MB in total). The effect was seen in 12 of 45 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 58: time zones

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it repeats work that it has already done when the configuration file sets a value twice.
The review ran the parser on the sample set 344 and on a copy of last month's production
input (17 files, 661 MB in total). The effect was seen in 29 of 55 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 59: network timeouts

- **reviewer**: Ben
- **status**: resolved

While reviewing the parser, Ben found that it writes a warning to the log when the network drops for a few seconds.
The review ran the parser on the sample set 700 and on a copy of last month's production
input (74 files, 367 MB in total). The effect was seen in 38 of 77 runs.

Fixed by reporting the first failing record with its line number.

## Observation 60: the cache

- **reviewer**: Goran
- **status**: resolved

While reviewing the parser, Goran found that it returns a confusing message when the network drops for a few seconds.
The review ran the parser on the sample set 185 and on a copy of last month's production
input (40 files, 681 MB in total). The effect was seen in 24 of 73 runs.

Fixed by reporting the first failing record with its line number.

## Observation 61: concurrent runs

- **reviewer**: Chen
- **status**: resolved

While reviewing the parser, Chen found that it reports the wrong line number when the configuration file sets a value twice.
The review ran the parser on the sample set 372 and on a copy of last month's production
input (80 files, 510 MB in total). The effect was seen in 21 of 61 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 62: empty input

- **reviewer**: Goran
- **status**: resolved

While reviewing the parser, Goran found that it takes noticeably longer than expected when the configuration file sets a value twice.
The review ran the parser on the sample set 850 and on a copy of last month's production
input (49 files, 220 MB in total). The effect was seen in 19 of 56 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 63: input handling

- **reviewer**: Goran
- **status**: resolved

While reviewing the parser, Goran found that it reports the wrong line number when the locale is not English.
The review ran the parser on the sample set 350 and on a copy of last month's production
input (25 files, 134 MB in total). The effect was seen in 7 of 49 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 64: the command-line options

- **reviewer**: Hana
- **status**: resolved

While reviewing the parser, Hana found that it ignores the configured limit when the input mixes Windows and Unix line endings.
The review ran the parser on the sample set 312 and on a copy of last month's production
input (48 files, 833 MB in total). The effect was seen in 30 of 71 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 65: empty input

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it writes a warning to the log when two runs start within the same second.
The review ran the parser on the sample set 789 and on a copy of last month's production
input (18 files, 860 MB in total). The effect was seen in 21 of 70 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 66: error messages

- **reviewer**: Goran
- **status**: resolved

While reviewing the parser, Goran found that it keeps a file open longer than needed when the locale is not English.
The review ran the parser on the sample set 375 and on a copy of last month's production
input (23 files, 493 MB in total). The effect was seen in 38 of 61 runs.

Fixed by reporting the first failing record with its line number.

## Observation 67: concurrent runs

- **reviewer**: Goran
- **status**: resolved

While reviewing the parser, Goran found that it ignores the configured limit when the configuration file sets a value twice.
The review ran the parser on the sample set 271 and on a copy of last month's production
input (54 files, 578 MB in total). The effect was seen in 19 of 62 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 68: retries

- **reviewer**: Chen
- **status**: resolved

While reviewing the parser, Chen found that it reports the wrong line number when a record is longer than 64 KiB.
The review ran the parser on the sample set 155 and on a copy of last month's production
input (47 files, 453 MB in total). The effect was seen in 40 of 63 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 69: logging

- **reviewer**: Goran
- **status**: resolved

While reviewing the parser, Goran found that it returns a confusing message when the input holds a blank line at the end.
The review ran the parser on the sample set 628 and on a copy of last month's production
input (77 files, 758 MB in total). The effect was seen in 35 of 53 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 70: configuration loading

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it keeps a file open longer than needed when the network drops for a few seconds.
The review ran the parser on the sample set 640 and on a copy of last month's production
input (28 files, 866 MB in total). The effect was seen in 35 of 64 runs.

Fixed by reporting the first failing record with its line number.

## Observation 71: logging

- **reviewer**: Eli
- **status**: resolved

While reviewing the parser, Eli found that it keeps a file open longer than needed when the input mixes Windows and Unix line endings.
The review ran the parser on the sample set 904 and on a copy of last month's production
input (27 files, 793 MB in total). The effect was seen in 25 of 49 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 72: concurrent runs

- **reviewer**: Fatima
- **status**: resolved

While reviewing the parser, Fatima found that it ignores the configured limit when the locale is not English.
The review ran the parser on the sample set 875 and on a copy of last month's production
input (69 files, 790 MB in total). The effect was seen in 26 of 57 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 73: the cache

- **reviewer**: Eli
- **status**: resolved

While reviewing the parser, Eli found that it returns a confusing message when the locale is not English.
The review ran the parser on the sample set 527 and on a copy of last month's production
input (32 files, 634 MB in total). The effect was seen in 32 of 41 runs.

Fixed by reporting the first failing record with its line number.

## Observation 74: input handling

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it repeats work that it has already done when a record is longer than 64 KiB.
The review ran the parser on the sample set 492 and on a copy of last month's production
input (27 files, 815 MB in total). The effect was seen in 33 of 44 runs.

Fixed by reporting the first failing record with its line number.

## Observation 75: Unicode text

- **reviewer**: Fatima
- **status**: resolved

While reviewing the parser, Fatima found that it writes a warning to the log when the disk is almost full.
The review ran the parser on the sample set 605 and on a copy of last month's production
input (60 files, 280 MB in total). The effect was seen in 11 of 73 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 76: large files

- **reviewer**: Eli
- **status**: resolved

While reviewing the parser, Eli found that it keeps a file open longer than needed when the locale is not English.
The review ran the parser on the sample set 716 and on a copy of last month's production
input (11 files, 291 MB in total). The effect was seen in 28 of 48 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 77: empty input

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it keeps a file open longer than needed when the network drops for a few seconds.
The review ran the parser on the sample set 997 and on a copy of last month's production
input (57 files, 525 MB in total). The effect was seen in 15 of 41 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 78: the documentation

- **reviewer**: Fatima
- **status**: resolved

While reviewing the parser, Fatima found that it takes noticeably longer than expected when the input holds a blank line at the end.
The review ran the parser on the sample set 723 and on a copy of last month's production
input (77 files, 230 MB in total). The effect was seen in 18 of 52 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 79: logging

- **reviewer**: Goran
- **status**: resolved

While reviewing the parser, Goran found that it ignores the configured limit when the input mixes Windows and Unix line endings.
The review ran the parser on the sample set 629 and on a copy of last month's production
input (33 files, 22 MB in total). The effect was seen in 21 of 80 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 80: Unicode text

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it writes a warning to the log when the disk is almost full.
The review ran the parser on the sample set 402 and on a copy of last month's production
input (75 files, 755 MB in total). The effect was seen in 31 of 74 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 81: Unicode text

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it reports the wrong line number when a path contains a space.
The review ran the parser on the sample set 371 and on a copy of last month's production
input (64 files, 549 MB in total). The effect was seen in 14 of 61 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 82: network timeouts

- **reviewer**: Ada
- **status**: open

While reviewing the parser, Ada found that it ignores the configured limit when the user cancels halfway through.
The review ran the parser on the sample set 169 and on a copy of last month's production
input (21 files, 231 MB in total). The effect was seen in 15 of 67 runs.

No fix has been agreed yet; the owner still needs to choose an approach.

## Observation 83: Unicode text

- **reviewer**: Goran
- **status**: resolved

While reviewing the parser, Goran found that it takes noticeably longer than expected when the configuration file sets a value twice.
The review ran the parser on the sample set 159 and on a copy of last month's production
input (74 files, 559 MB in total). The effect was seen in 36 of 53 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 84: file permissions

- **reviewer**: Fatima
- **status**: resolved

While reviewing the parser, Fatima found that it repeats work that it has already done when the network drops for a few seconds.
The review ran the parser on the sample set 845 and on a copy of last month's production
input (31 files, 396 MB in total). The effect was seen in 9 of 41 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 85: the cache

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it repeats work that it has already done when the input holds a blank line at the end.
The review ran the parser on the sample set 918 and on a copy of last month's production
input (80 files, 27 MB in total). The effect was seen in 23 of 41 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 86: concurrent runs

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it writes a warning to the log when the input holds a blank line at the end.
The review ran the parser on the sample set 351 and on a copy of last month's production
input (28 files, 699 MB in total). The effect was seen in 4 of 59 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 87: large files

- **reviewer**: Fatima
- **status**: resolved

While reviewing the parser, Fatima found that it returns a confusing message when the input mixes Windows and Unix line endings.
The review ran the parser on the sample set 982 and on a copy of last month's production
input (4 files, 715 MB in total). The effect was seen in 5 of 70 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 88: the output format

- **reviewer**: Eli
- **status**: resolved

While reviewing the parser, Eli found that it reports the wrong line number when the user cancels halfway through.
The review ran the parser on the sample set 842 and on a copy of last month's production
input (55 files, 538 MB in total). The effect was seen in 12 of 69 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 89: concurrent runs

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it reports the wrong line number when the input holds a blank line at the end.
The review ran the parser on the sample set 441 and on a copy of last month's production
input (62 files, 253 MB in total). The effect was seen in 16 of 77 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 90: the cache

- **reviewer**: Chen
- **status**: resolved

While reviewing the parser, Chen found that it allocates a new buffer for every record when the user cancels halfway through.
The review ran the parser on the sample set 493 and on a copy of last month's production
input (9 files, 687 MB in total). The effect was seen in 30 of 75 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 91: network timeouts

- **reviewer**: Eli
- **status**: resolved

While reviewing the parser, Eli found that it takes noticeably longer than expected when the input mixes Windows and Unix line endings.
The review ran the parser on the sample set 697 and on a copy of last month's production
input (66 files, 339 MB in total). The effect was seen in 38 of 41 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 92: Unicode text

- **reviewer**: Fatima
- **status**: resolved

While reviewing the parser, Fatima found that it repeats work that it has already done when a path contains a space.
The review ran the parser on the sample set 913 and on a copy of last month's production
input (9 files, 87 MB in total). The effect was seen in 9 of 77 runs.

Fixed by reporting the first failing record with its line number.

## Observation 93: the documentation

- **reviewer**: Ben
- **status**: resolved

While reviewing the parser, Ben found that it reports the wrong line number when a path contains a space.
The review ran the parser on the sample set 381 and on a copy of last month's production
input (60 files, 293 MB in total). The effect was seen in 14 of 44 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 94: retries

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it ignores the configured limit when the configuration file sets a value twice.
The review ran the parser on the sample set 490 and on a copy of last month's production
input (41 files, 886 MB in total). The effect was seen in 17 of 66 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 95: time zones

- **reviewer**: Hana
- **status**: resolved

While reviewing the parser, Hana found that it allocates a new buffer for every record when the configuration file sets a value twice.
The review ran the parser on the sample set 619 and on a copy of last month's production
input (52 files, 538 MB in total). The effect was seen in 3 of 59 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 96: the output format

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it takes noticeably longer than expected when the network drops for a few seconds.
The review ran the parser on the sample set 492 and on a copy of last month's production
input (89 files, 159 MB in total). The effect was seen in 20 of 46 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 97: start-up time

- **reviewer**: Ben
- **status**: resolved

While reviewing the parser, Ben found that it returns a confusing message when the configuration file sets a value twice.
The review ran the parser on the sample set 560 and on a copy of last month's production
input (21 files, 81 MB in total). The effect was seen in 22 of 52 runs.

Fixed by reporting the first failing record with its line number.

## Observation 98: the output format

- **reviewer**: Goran
- **status**: resolved

While reviewing the parser, Goran found that it ignores the configured limit when two runs start within the same second.
The review ran the parser on the sample set 703 and on a copy of last month's production
input (62 files, 796 MB in total). The effect was seen in 6 of 57 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 99: the documentation

- **reviewer**: Eli
- **status**: resolved

While reviewing the parser, Eli found that it writes a warning to the log when the locale is not English.
The review ran the parser on the sample set 673 and on a copy of last month's production
input (21 files, 776 MB in total). The effect was seen in 5 of 46 runs.

Fixed by reporting the first failing record with its line number.

## Observation 100: configuration loading

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it returns a confusing message when the input mixes Windows and Unix line endings.
The review ran the parser on the sample set 942 and on a copy of last month's production
input (87 files, 678 MB in total). The effect was seen in 11 of 52 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 101: empty input

- **reviewer**: Goran
- **status**: resolved

While reviewing the parser, Goran found that it returns a confusing message when the user cancels halfway through.
The review ran the parser on the sample set 496 and on a copy of last month's production
input (60 files, 561 MB in total). The effect was seen in 32 of 48 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 102: large files

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it allocates a new buffer for every record when the network drops for a few seconds.
The review ran the parser on the sample set 171 and on a copy of last month's production
input (81 files, 268 MB in total). The effect was seen in 5 of 54 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 103: retries

- **reviewer**: Chen
- **status**: resolved

While reviewing the parser, Chen found that it keeps a file open longer than needed when a path contains a space.
The review ran the parser on the sample set 560 and on a copy of last month's production
input (71 files, 803 MB in total). The effect was seen in 17 of 55 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 104: concurrent runs

- **reviewer**: Ben
- **status**: resolved

While reviewing the parser, Ben found that it repeats work that it has already done when two runs start within the same second.
The review ran the parser on the sample set 442 and on a copy of last month's production
input (57 files, 239 MB in total). The effect was seen in 33 of 72 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 105: network timeouts

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it takes noticeably longer than expected when the network drops for a few seconds.
The review ran the parser on the sample set 500 and on a copy of last month's production
input (4 files, 20 MB in total). The effect was seen in 29 of 45 runs.

Fixed by reporting the first failing record with its line number.

## Observation 106: large files

- **reviewer**: Eli
- **status**: resolved

While reviewing the parser, Eli found that it reports the wrong line number when the input holds a blank line at the end.
The review ran the parser on the sample set 447 and on a copy of last month's production
input (8 files, 884 MB in total). The effect was seen in 19 of 44 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 107: the cache

- **reviewer**: Ben
- **status**: resolved

While reviewing the parser, Ben found that it reports the wrong line number when the configuration file sets a value twice.
The review ran the parser on the sample set 717 and on a copy of last month's production
input (80 files, 721 MB in total). The effect was seen in 5 of 52 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 108: time zones

- **reviewer**: Hana
- **status**: resolved

While reviewing the parser, Hana found that it writes a warning to the log when the input holds a blank line at the end.
The review ran the parser on the sample set 533 and on a copy of last month's production
input (62 files, 523 MB in total). The effect was seen in 4 of 77 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 109: configuration loading

- **reviewer**: Hana
- **status**: resolved

While reviewing the parser, Hana found that it reports the wrong line number when a path contains a space.
The review ran the parser on the sample set 831 and on a copy of last month's production
input (82 files, 41 MB in total). The effect was seen in 23 of 52 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 110: the output format

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it keeps a file open longer than needed when the disk is almost full.
The review ran the parser on the sample set 536 and on a copy of last month's production
input (69 files, 364 MB in total). The effect was seen in 15 of 43 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 111: start-up time

- **reviewer**: Fatima
- **status**: resolved

While reviewing the parser, Fatima found that it takes noticeably longer than expected when the input holds a blank line at the end.
The review ran the parser on the sample set 364 and on a copy of last month's production
input (69 files, 395 MB in total). The effect was seen in 23 of 42 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 112: the command-line options

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it returns a confusing message when a path contains a space.
The review ran the parser on the sample set 124 and on a copy of last month's production
input (12 files, 479 MB in total). The effect was seen in 16 of 69 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 113: Unicode text

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it repeats work that it has already done when a path contains a space.
The review ran the parser on the sample set 787 and on a copy of last month's production
input (59 files, 133 MB in total). The effect was seen in 31 of 42 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 114: concurrent runs

- **reviewer**: Hana
- **status**: resolved

While reviewing the parser, Hana found that it writes a warning to the log when a record is longer than 64 KiB.
The review ran the parser on the sample set 314 and on a copy of last month's production
input (38 files, 32 MB in total). The effect was seen in 27 of 41 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 115: the documentation

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it allocates a new buffer for every record when the disk is almost full.
The review ran the parser on the sample set 272 and on a copy of last month's production
input (39 files, 393 MB in total). The effect was seen in 20 of 44 runs.

Fixed by reporting the first failing record with its line number.

## Observation 116: start-up time

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it takes noticeably longer than expected when the locale is not English.
The review ran the parser on the sample set 746 and on a copy of last month's production
input (49 files, 377 MB in total). The effect was seen in 20 of 53 runs.

Fixed by reporting the first failing record with its line number.

## Observation 117: error messages

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it ignores the configured limit when a record is longer than 64 KiB.
The review ran the parser on the sample set 758 and on a copy of last month's production
input (28 files, 581 MB in total). The effect was seen in 38 of 64 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 118: start-up time

- **reviewer**: Ben
- **status**: resolved

While reviewing the parser, Ben found that it keeps a file open longer than needed when the user cancels halfway through.
The review ran the parser on the sample set 339 and on a copy of last month's production
input (28 files, 548 MB in total). The effect was seen in 13 of 53 runs.

Fixed by reporting the first failing record with its line number.

## Observation 119: the command-line options

- **reviewer**: Eli
- **status**: resolved

While reviewing the parser, Eli found that it ignores the configured limit when two runs start within the same second.
The review ran the parser on the sample set 581 and on a copy of last month's production
input (84 files, 810 MB in total). The effect was seen in 33 of 62 runs.

Fixed by reporting the first failing record with its line number.

## Observation 120: network timeouts

- **reviewer**: Chen
- **status**: resolved

While reviewing the parser, Chen found that it keeps a file open longer than needed when a path contains a space.
The review ran the parser on the sample set 953 and on a copy of last month's production
input (5 files, 394 MB in total). The effect was seen in 18 of 45 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 121: error messages

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it takes noticeably longer than expected when the locale is not English.
The review ran the parser on the sample set 210 and on a copy of last month's production
input (14 files, 430 MB in total). The effect was seen in 3 of 58 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 122: retries

- **reviewer**: Ada
- **status**: resolved

While reviewing the parser, Ada found that it repeats work that it has already done when the locale is not English.
The review ran the parser on the sample set 512 and on a copy of last month's production
input (59 files, 804 MB in total). The effect was seen in 31 of 74 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 123: the cache

- **reviewer**: Fatima
- **status**: resolved

While reviewing the parser, Fatima found that it allocates a new buffer for every record when the locale is not English.
The review ran the parser on the sample set 409 and on a copy of last month's production
input (89 files, 81 MB in total). The effect was seen in 20 of 54 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 124: concurrent runs

- **reviewer**: Ben
- **status**: resolved

While reviewing the parser, Ben found that it reports the wrong line number when the input holds a blank line at the end.
The review ran the parser on the sample set 720 and on a copy of last month's production
input (48 files, 860 MB in total). The effect was seen in 19 of 72 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 125: error messages

- **reviewer**: Hana
- **status**: resolved

While reviewing the parser, Hana found that it returns a confusing message when the input holds a blank line at the end.
The review ran the parser on the sample set 342 and on a copy of last month's production
input (63 files, 481 MB in total). The effect was seen in 22 of 79 runs.

Fixed by reporting the first failing record with its line number.

## Observation 126: start-up time

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it returns a confusing message when two runs start within the same second.
The review ran the parser on the sample set 777 and on a copy of last month's production
input (28 files, 602 MB in total). The effect was seen in 22 of 76 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 127: the output format

- **reviewer**: Fatima
- **status**: resolved

While reviewing the parser, Fatima found that it ignores the configured limit when two runs start within the same second.
The review ran the parser on the sample set 111 and on a copy of last month's production
input (51 files, 747 MB in total). The effect was seen in 30 of 66 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 128: start-up time

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it writes a warning to the log when the disk is almost full.
The review ran the parser on the sample set 297 and on a copy of last month's production
input (28 files, 577 MB in total). The effect was seen in 32 of 76 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 129: the documentation

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it returns a confusing message when the user cancels halfway through.
The review ran the parser on the sample set 425 and on a copy of last month's production
input (6 files, 167 MB in total). The effect was seen in 9 of 42 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 130: the command-line options

- **reviewer**: Dana
- **status**: resolved

While reviewing the parser, Dana found that it takes noticeably longer than expected when the locale is not English.
The review ran the parser on the sample set 709 and on a copy of last month's production
input (87 files, 783 MB in total). The effect was seen in 18 of 43 runs.

Fixed by reporting the first failing record with its line number.
