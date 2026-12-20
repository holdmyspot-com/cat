# Review Notes: exporter

These notes collect what the reviews of the exporter found. Each observation records its status: `resolved` or `open`.

## Observation 1: the cache

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it repeats work that it has already done when the input holds a blank line at the end.
The review ran the exporter on the sample set 756 and on a copy of last month's production
input (47 files, 527 MB in total). The effect was seen in 27 of 41 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 2: large files

- **reviewer**: Hana
- **status**: resolved

While reviewing the exporter, Hana found that it ignores the configured limit when a record is longer than 64 KiB.
The review ran the exporter on the sample set 577 and on a copy of last month's production
input (21 files, 517 MB in total). The effect was seen in 23 of 68 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 3: Unicode text

- **reviewer**: Goran
- **status**: resolved

While reviewing the exporter, Goran found that it allocates a new buffer for every record when the input mixes Windows and Unix line endings.
The review ran the exporter on the sample set 839 and on a copy of last month's production
input (73 files, 562 MB in total). The effect was seen in 3 of 60 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 4: error messages

- **reviewer**: Fatima
- **status**: resolved

While reviewing the exporter, Fatima found that it returns a confusing message when the network drops for a few seconds.
The review ran the exporter on the sample set 177 and on a copy of last month's production
input (8 files, 21 MB in total). The effect was seen in 39 of 74 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 5: logging

- **reviewer**: Hana
- **status**: resolved

While reviewing the exporter, Hana found that it keeps a file open longer than needed when the network drops for a few seconds.
The review ran the exporter on the sample set 654 and on a copy of last month's production
input (67 files, 118 MB in total). The effect was seen in 28 of 51 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 6: large files

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it repeats work that it has already done when a record is longer than 64 KiB.
The review ran the exporter on the sample set 438 and on a copy of last month's production
input (42 files, 67 MB in total). The effect was seen in 24 of 65 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 7: retries

- **reviewer**: Dana
- **status**: resolved

While reviewing the exporter, Dana found that it writes a warning to the log when the configuration file sets a value twice.
The review ran the exporter on the sample set 825 and on a copy of last month's production
input (64 files, 467 MB in total). The effect was seen in 18 of 59 runs.

Fixed by reporting the first failing record with its line number.

## Observation 8: large files

- **reviewer**: Fatima
- **status**: resolved

While reviewing the exporter, Fatima found that it ignores the configured limit when the network drops for a few seconds.
The review ran the exporter on the sample set 824 and on a copy of last month's production
input (8 files, 304 MB in total). The effect was seen in 15 of 80 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 9: the command-line options

- **reviewer**: Eli
- **status**: resolved

While reviewing the exporter, Eli found that it writes a warning to the log when the locale is not English.
The review ran the exporter on the sample set 295 and on a copy of last month's production
input (26 files, 456 MB in total). The effect was seen in 16 of 61 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 10: retries

- **reviewer**: Ben
- **status**: resolved

While reviewing the exporter, Ben found that it repeats work that it has already done when a path contains a space.
The review ran the exporter on the sample set 117 and on a copy of last month's production
input (25 files, 841 MB in total). The effect was seen in 11 of 58 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 11: Unicode text

- **reviewer**: Ben
- **status**: resolved

While reviewing the exporter, Ben found that it writes a warning to the log when two runs start within the same second.
The review ran the exporter on the sample set 582 and on a copy of last month's production
input (37 files, 71 MB in total). The effect was seen in 36 of 49 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 12: Unicode text

- **reviewer**: Dana
- **status**: resolved

While reviewing the exporter, Dana found that it allocates a new buffer for every record when the input mixes Windows and Unix line endings.
The review ran the exporter on the sample set 778 and on a copy of last month's production
input (3 files, 513 MB in total). The effect was seen in 3 of 79 runs.

Fixed by reporting the first failing record with its line number.

## Observation 13: error messages

- **reviewer**: Goran
- **status**: resolved

While reviewing the exporter, Goran found that it repeats work that it has already done when the disk is almost full.
The review ran the exporter on the sample set 796 and on a copy of last month's production
input (18 files, 784 MB in total). The effect was seen in 17 of 71 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 14: concurrent runs

- **reviewer**: Eli
- **status**: resolved

While reviewing the exporter, Eli found that it repeats work that it has already done when the user cancels halfway through.
The review ran the exporter on the sample set 870 and on a copy of last month's production
input (25 files, 122 MB in total). The effect was seen in 30 of 79 runs.

Fixed by reporting the first failing record with its line number.

## Observation 15: empty input

- **reviewer**: Goran
- **status**: resolved

While reviewing the exporter, Goran found that it reports the wrong line number when the locale is not English.
The review ran the exporter on the sample set 322 and on a copy of last month's production
input (46 files, 796 MB in total). The effect was seen in 37 of 65 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 16: large files

- **reviewer**: Fatima
- **status**: resolved

While reviewing the exporter, Fatima found that it returns a confusing message when the disk is almost full.
The review ran the exporter on the sample set 569 and on a copy of last month's production
input (25 files, 182 MB in total). The effect was seen in 23 of 67 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 17: time zones

- **reviewer**: Hana
- **status**: resolved

While reviewing the exporter, Hana found that it reports the wrong line number when the network drops for a few seconds.
The review ran the exporter on the sample set 716 and on a copy of last month's production
input (28 files, 724 MB in total). The effect was seen in 17 of 52 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 18: the command-line options

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it repeats work that it has already done when the input holds a blank line at the end.
The review ran the exporter on the sample set 812 and on a copy of last month's production
input (46 files, 792 MB in total). The effect was seen in 26 of 48 runs.

Fixed by reporting the first failing record with its line number.

## Observation 19: configuration loading

- **reviewer**: Chen
- **status**: resolved

While reviewing the exporter, Chen found that it takes noticeably longer than expected when a path contains a space.
The review ran the exporter on the sample set 483 and on a copy of last month's production
input (36 files, 794 MB in total). The effect was seen in 23 of 63 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 20: configuration loading

- **reviewer**: Eli
- **status**: resolved

While reviewing the exporter, Eli found that it allocates a new buffer for every record when a path contains a space.
The review ran the exporter on the sample set 340 and on a copy of last month's production
input (62 files, 393 MB in total). The effect was seen in 31 of 66 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 21: logging

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it takes noticeably longer than expected when a record is longer than 64 KiB.
The review ran the exporter on the sample set 110 and on a copy of last month's production
input (82 files, 48 MB in total). The effect was seen in 4 of 76 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 22: the documentation

- **reviewer**: Ben
- **status**: resolved

While reviewing the exporter, Ben found that it returns a confusing message when a record is longer than 64 KiB.
The review ran the exporter on the sample set 362 and on a copy of last month's production
input (65 files, 185 MB in total). The effect was seen in 25 of 60 runs.

Fixed by reporting the first failing record with its line number.

## Observation 23: network timeouts

- **reviewer**: Dana
- **status**: resolved

While reviewing the exporter, Dana found that it writes a warning to the log when the locale is not English.
The review ran the exporter on the sample set 591 and on a copy of last month's production
input (72 files, 661 MB in total). The effect was seen in 17 of 45 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 24: the cache

- **reviewer**: Hana
- **status**: resolved

While reviewing the exporter, Hana found that it allocates a new buffer for every record when a record is longer than 64 KiB.
The review ran the exporter on the sample set 369 and on a copy of last month's production
input (10 files, 888 MB in total). The effect was seen in 25 of 51 runs.

Fixed by reporting the first failing record with its line number.

## Observation 25: error messages

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it allocates a new buffer for every record when a record is longer than 64 KiB.
The review ran the exporter on the sample set 930 and on a copy of last month's production
input (56 files, 200 MB in total). The effect was seen in 26 of 73 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 26: the cache

- **reviewer**: Fatima
- **status**: resolved

While reviewing the exporter, Fatima found that it ignores the configured limit when the input mixes Windows and Unix line endings.
The review ran the exporter on the sample set 461 and on a copy of last month's production
input (8 files, 205 MB in total). The effect was seen in 18 of 67 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 27: network timeouts

- **reviewer**: Eli
- **status**: resolved

While reviewing the exporter, Eli found that it writes a warning to the log when the locale is not English.
The review ran the exporter on the sample set 720 and on a copy of last month's production
input (31 files, 25 MB in total). The effect was seen in 17 of 78 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 28: file permissions

- **reviewer**: Fatima
- **status**: resolved

While reviewing the exporter, Fatima found that it writes a warning to the log when the configuration file sets a value twice.
The review ran the exporter on the sample set 100 and on a copy of last month's production
input (4 files, 708 MB in total). The effect was seen in 31 of 59 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 29: memory use

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it ignores the configured limit when the input holds a blank line at the end.
The review ran the exporter on the sample set 111 and on a copy of last month's production
input (40 files, 446 MB in total). The effect was seen in 33 of 54 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 30: start-up time

- **reviewer**: Chen
- **status**: resolved

While reviewing the exporter, Chen found that it allocates a new buffer for every record when the input holds a blank line at the end.
The review ran the exporter on the sample set 983 and on a copy of last month's production
input (14 files, 310 MB in total). The effect was seen in 2 of 58 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 31: retries

- **reviewer**: Chen
- **status**: resolved

While reviewing the exporter, Chen found that it ignores the configured limit when the configuration file sets a value twice.
The review ran the exporter on the sample set 747 and on a copy of last month's production
input (53 files, 186 MB in total). The effect was seen in 11 of 79 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 32: empty input

- **reviewer**: Ben
- **status**: resolved

While reviewing the exporter, Ben found that it repeats work that it has already done when the input holds a blank line at the end.
The review ran the exporter on the sample set 303 and on a copy of last month's production
input (90 files, 534 MB in total). The effect was seen in 20 of 67 runs.

Fixed by reporting the first failing record with its line number.

## Observation 33: error messages

- **reviewer**: Eli
- **status**: resolved

While reviewing the exporter, Eli found that it ignores the configured limit when two runs start within the same second.
The review ran the exporter on the sample set 527 and on a copy of last month's production
input (42 files, 83 MB in total). The effect was seen in 28 of 78 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 34: logging

- **reviewer**: Ben
- **status**: resolved

While reviewing the exporter, Ben found that it writes a warning to the log when the disk is almost full.
The review ran the exporter on the sample set 912 and on a copy of last month's production
input (80 files, 170 MB in total). The effect was seen in 4 of 52 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 35: network timeouts

- **reviewer**: Goran
- **status**: resolved

While reviewing the exporter, Goran found that it writes a warning to the log when the disk is almost full.
The review ran the exporter on the sample set 299 and on a copy of last month's production
input (20 files, 642 MB in total). The effect was seen in 30 of 71 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 36: the command-line options

- **reviewer**: Ben
- **status**: resolved

While reviewing the exporter, Ben found that it takes noticeably longer than expected when the input mixes Windows and Unix line endings.
The review ran the exporter on the sample set 170 and on a copy of last month's production
input (27 files, 152 MB in total). The effect was seen in 28 of 80 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 37: memory use

- **reviewer**: Hana
- **status**: resolved

While reviewing the exporter, Hana found that it ignores the configured limit when the input mixes Windows and Unix line endings.
The review ran the exporter on the sample set 633 and on a copy of last month's production
input (50 files, 747 MB in total). The effect was seen in 13 of 80 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 38: the command-line options

- **reviewer**: Chen
- **status**: resolved

While reviewing the exporter, Chen found that it repeats work that it has already done when a path contains a space.
The review ran the exporter on the sample set 817 and on a copy of last month's production
input (89 files, 229 MB in total). The effect was seen in 39 of 74 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 39: the cache

- **reviewer**: Ben
- **status**: resolved

While reviewing the exporter, Ben found that it writes a warning to the log when a record is longer than 64 KiB.
The review ran the exporter on the sample set 156 and on a copy of last month's production
input (22 files, 401 MB in total). The effect was seen in 9 of 64 runs.

Fixed by reporting the first failing record with its line number.

## Observation 40: Unicode text

- **reviewer**: Eli
- **status**: resolved

While reviewing the exporter, Eli found that it repeats work that it has already done when a path contains a space.
The review ran the exporter on the sample set 909 and on a copy of last month's production
input (59 files, 31 MB in total). The effect was seen in 19 of 73 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 41: error messages

- **reviewer**: Goran
- **status**: resolved

While reviewing the exporter, Goran found that it reports the wrong line number when the configuration file sets a value twice.
The review ran the exporter on the sample set 659 and on a copy of last month's production
input (54 files, 740 MB in total). The effect was seen in 37 of 48 runs.

Fixed by reporting the first failing record with its line number.

## Observation 42: start-up time

- **reviewer**: Fatima
- **status**: open

While reviewing the exporter, Fatima found that it allocates a new buffer for every record when the configuration file sets a value twice.
The review ran the exporter on the sample set 759 and on a copy of last month's production
input (22 files, 536 MB in total). The effect was seen in 7 of 67 runs.

No fix has been agreed yet; the owner still needs to choose an approach.

## Observation 43: the output format

- **reviewer**: Ben
- **status**: resolved

While reviewing the exporter, Ben found that it writes a warning to the log when a path contains a space.
The review ran the exporter on the sample set 768 and on a copy of last month's production
input (48 files, 652 MB in total). The effect was seen in 19 of 78 runs.

Fixed by reporting the first failing record with its line number.

## Observation 44: concurrent runs

- **reviewer**: Ben
- **status**: resolved

While reviewing the exporter, Ben found that it reports the wrong line number when the configuration file sets a value twice.
The review ran the exporter on the sample set 532 and on a copy of last month's production
input (82 files, 414 MB in total). The effect was seen in 30 of 78 runs.

Fixed by reporting the first failing record with its line number.

## Observation 45: the cache

- **reviewer**: Fatima
- **status**: resolved

While reviewing the exporter, Fatima found that it takes noticeably longer than expected when the user cancels halfway through.
The review ran the exporter on the sample set 996 and on a copy of last month's production
input (11 files, 582 MB in total). The effect was seen in 33 of 54 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 46: error messages

- **reviewer**: Hana
- **status**: resolved

While reviewing the exporter, Hana found that it keeps a file open longer than needed when the input holds a blank line at the end.
The review ran the exporter on the sample set 369 and on a copy of last month's production
input (66 files, 82 MB in total). The effect was seen in 33 of 53 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 47: configuration loading

- **reviewer**: Eli
- **status**: resolved

While reviewing the exporter, Eli found that it writes a warning to the log when the network drops for a few seconds.
The review ran the exporter on the sample set 620 and on a copy of last month's production
input (49 files, 680 MB in total). The effect was seen in 22 of 77 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 48: network timeouts

- **reviewer**: Hana
- **status**: resolved

While reviewing the exporter, Hana found that it keeps a file open longer than needed when the locale is not English.
The review ran the exporter on the sample set 332 and on a copy of last month's production
input (15 files, 467 MB in total). The effect was seen in 12 of 59 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 49: concurrent runs

- **reviewer**: Hana
- **status**: resolved

While reviewing the exporter, Hana found that it writes a warning to the log when a path contains a space.
The review ran the exporter on the sample set 876 and on a copy of last month's production
input (48 files, 146 MB in total). The effect was seen in 25 of 53 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 50: input handling

- **reviewer**: Goran
- **status**: resolved

While reviewing the exporter, Goran found that it ignores the configured limit when a path contains a space.
The review ran the exporter on the sample set 971 and on a copy of last month's production
input (60 files, 221 MB in total). The effect was seen in 20 of 50 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 51: the cache

- **reviewer**: Chen
- **status**: resolved

While reviewing the exporter, Chen found that it reports the wrong line number when the locale is not English.
The review ran the exporter on the sample set 354 and on a copy of last month's production
input (4 files, 296 MB in total). The effect was seen in 7 of 60 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 52: concurrent runs

- **reviewer**: Fatima
- **status**: resolved

While reviewing the exporter, Fatima found that it writes a warning to the log when the locale is not English.
The review ran the exporter on the sample set 734 and on a copy of last month's production
input (7 files, 657 MB in total). The effect was seen in 29 of 70 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 53: time zones

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it writes a warning to the log when the network drops for a few seconds.
The review ran the exporter on the sample set 577 and on a copy of last month's production
input (78 files, 770 MB in total). The effect was seen in 38 of 67 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 54: the command-line options

- **reviewer**: Dana
- **status**: resolved

While reviewing the exporter, Dana found that it ignores the configured limit when a record is longer than 64 KiB.
The review ran the exporter on the sample set 838 and on a copy of last month's production
input (16 files, 348 MB in total). The effect was seen in 36 of 63 runs.

Fixed by reporting the first failing record with its line number.

## Observation 55: the cache

- **reviewer**: Chen
- **status**: resolved

While reviewing the exporter, Chen found that it keeps a file open longer than needed when the network drops for a few seconds.
The review ran the exporter on the sample set 214 and on a copy of last month's production
input (82 files, 149 MB in total). The effect was seen in 8 of 78 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 56: the command-line options

- **reviewer**: Hana
- **status**: resolved

While reviewing the exporter, Hana found that it allocates a new buffer for every record when the input mixes Windows and Unix line endings.
The review ran the exporter on the sample set 506 and on a copy of last month's production
input (27 files, 812 MB in total). The effect was seen in 2 of 76 runs.

Fixed by reporting the first failing record with its line number.

## Observation 57: Unicode text

- **reviewer**: Goran
- **status**: resolved

While reviewing the exporter, Goran found that it writes a warning to the log when a path contains a space.
The review ran the exporter on the sample set 897 and on a copy of last month's production
input (7 files, 228 MB in total). The effect was seen in 38 of 75 runs.

Fixed by reporting the first failing record with its line number.

## Observation 58: memory use

- **reviewer**: Goran
- **status**: resolved

While reviewing the exporter, Goran found that it returns a confusing message when the user cancels halfway through.
The review ran the exporter on the sample set 959 and on a copy of last month's production
input (7 files, 861 MB in total). The effect was seen in 19 of 53 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 59: Unicode text

- **reviewer**: Chen
- **status**: resolved

While reviewing the exporter, Chen found that it takes noticeably longer than expected when the user cancels halfway through.
The review ran the exporter on the sample set 488 and on a copy of last month's production
input (78 files, 694 MB in total). The effect was seen in 4 of 45 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 60: time zones

- **reviewer**: Eli
- **status**: resolved

While reviewing the exporter, Eli found that it reports the wrong line number when two runs start within the same second.
The review ran the exporter on the sample set 268 and on a copy of last month's production
input (5 files, 472 MB in total). The effect was seen in 30 of 51 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 61: Unicode text

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it repeats work that it has already done when the input mixes Windows and Unix line endings.
The review ran the exporter on the sample set 890 and on a copy of last month's production
input (80 files, 68 MB in total). The effect was seen in 20 of 69 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 62: Unicode text

- **reviewer**: Chen
- **status**: resolved

While reviewing the exporter, Chen found that it takes noticeably longer than expected when the input mixes Windows and Unix line endings.
The review ran the exporter on the sample set 378 and on a copy of last month's production
input (7 files, 261 MB in total). The effect was seen in 37 of 52 runs.

Fixed by reporting the first failing record with its line number.

## Observation 63: large files

- **reviewer**: Dana
- **status**: resolved

While reviewing the exporter, Dana found that it returns a confusing message when the input holds a blank line at the end.
The review ran the exporter on the sample set 509 and on a copy of last month's production
input (53 files, 513 MB in total). The effect was seen in 36 of 51 runs.

Fixed by reporting the first failing record with its line number.

## Observation 64: the cache

- **reviewer**: Ben
- **status**: resolved

While reviewing the exporter, Ben found that it ignores the configured limit when the user cancels halfway through.
The review ran the exporter on the sample set 375 and on a copy of last month's production
input (78 files, 381 MB in total). The effect was seen in 34 of 44 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 65: large files

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it repeats work that it has already done when two runs start within the same second.
The review ran the exporter on the sample set 172 and on a copy of last month's production
input (10 files, 392 MB in total). The effect was seen in 6 of 79 runs.

Fixed by reporting the first failing record with its line number.

## Observation 66: time zones

- **reviewer**: Eli
- **status**: resolved

While reviewing the exporter, Eli found that it allocates a new buffer for every record when the input mixes Windows and Unix line endings.
The review ran the exporter on the sample set 144 and on a copy of last month's production
input (79 files, 241 MB in total). The effect was seen in 17 of 79 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 67: input handling

- **reviewer**: Eli
- **status**: resolved

While reviewing the exporter, Eli found that it allocates a new buffer for every record when a path contains a space.
The review ran the exporter on the sample set 592 and on a copy of last month's production
input (44 files, 470 MB in total). The effect was seen in 37 of 78 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 68: time zones

- **reviewer**: Goran
- **status**: resolved

While reviewing the exporter, Goran found that it writes a warning to the log when two runs start within the same second.
The review ran the exporter on the sample set 807 and on a copy of last month's production
input (7 files, 664 MB in total). The effect was seen in 37 of 69 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 69: the cache

- **reviewer**: Dana
- **status**: resolved

While reviewing the exporter, Dana found that it reports the wrong line number when the network drops for a few seconds.
The review ran the exporter on the sample set 138 and on a copy of last month's production
input (46 files, 383 MB in total). The effect was seen in 33 of 72 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 70: the command-line options

- **reviewer**: Eli
- **status**: resolved

While reviewing the exporter, Eli found that it takes noticeably longer than expected when the configuration file sets a value twice.
The review ran the exporter on the sample set 397 and on a copy of last month's production
input (15 files, 446 MB in total). The effect was seen in 37 of 65 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 71: network timeouts

- **reviewer**: Chen
- **status**: resolved

While reviewing the exporter, Chen found that it repeats work that it has already done when the user cancels halfway through.
The review ran the exporter on the sample set 145 and on a copy of last month's production
input (41 files, 651 MB in total). The effect was seen in 20 of 65 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 72: the command-line options

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it allocates a new buffer for every record when the user cancels halfway through.
The review ran the exporter on the sample set 906 and on a copy of last month's production
input (83 files, 503 MB in total). The effect was seen in 29 of 57 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 73: time zones

- **reviewer**: Fatima
- **status**: resolved

While reviewing the exporter, Fatima found that it repeats work that it has already done when the network drops for a few seconds.
The review ran the exporter on the sample set 187 and on a copy of last month's production
input (88 files, 287 MB in total). The effect was seen in 28 of 43 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 74: error messages

- **reviewer**: Goran
- **status**: resolved

While reviewing the exporter, Goran found that it repeats work that it has already done when the configuration file sets a value twice.
The review ran the exporter on the sample set 763 and on a copy of last month's production
input (13 files, 868 MB in total). The effect was seen in 39 of 68 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 75: error messages

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it writes a warning to the log when a path contains a space.
The review ran the exporter on the sample set 251 and on a copy of last month's production
input (66 files, 479 MB in total). The effect was seen in 6 of 57 runs.

Fixed by reporting the first failing record with its line number.

## Observation 76: retries

- **reviewer**: Hana
- **status**: resolved

While reviewing the exporter, Hana found that it reports the wrong line number when the locale is not English.
The review ran the exporter on the sample set 172 and on a copy of last month's production
input (86 files, 520 MB in total). The effect was seen in 13 of 63 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 77: Unicode text

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it allocates a new buffer for every record when a path contains a space.
The review ran the exporter on the sample set 582 and on a copy of last month's production
input (83 files, 197 MB in total). The effect was seen in 30 of 73 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 78: the documentation

- **reviewer**: Fatima
- **status**: resolved

While reviewing the exporter, Fatima found that it ignores the configured limit when the user cancels halfway through.
The review ran the exporter on the sample set 413 and on a copy of last month's production
input (56 files, 710 MB in total). The effect was seen in 23 of 55 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 79: file permissions

- **reviewer**: Chen
- **status**: resolved

While reviewing the exporter, Chen found that it writes a warning to the log when the user cancels halfway through.
The review ran the exporter on the sample set 304 and on a copy of last month's production
input (80 files, 425 MB in total). The effect was seen in 7 of 79 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 80: the documentation

- **reviewer**: Dana
- **status**: resolved

While reviewing the exporter, Dana found that it keeps a file open longer than needed when the user cancels halfway through.
The review ran the exporter on the sample set 270 and on a copy of last month's production
input (36 files, 794 MB in total). The effect was seen in 20 of 44 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 81: the command-line options

- **reviewer**: Goran
- **status**: resolved

While reviewing the exporter, Goran found that it repeats work that it has already done when the input mixes Windows and Unix line endings.
The review ran the exporter on the sample set 496 and on a copy of last month's production
input (39 files, 610 MB in total). The effect was seen in 8 of 57 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 82: Unicode text

- **reviewer**: Dana
- **status**: resolved

While reviewing the exporter, Dana found that it ignores the configured limit when a record is longer than 64 KiB.
The review ran the exporter on the sample set 732 and on a copy of last month's production
input (57 files, 231 MB in total). The effect was seen in 3 of 53 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 83: retries

- **reviewer**: Dana
- **status**: resolved

While reviewing the exporter, Dana found that it writes a warning to the log when the network drops for a few seconds.
The review ran the exporter on the sample set 643 and on a copy of last month's production
input (10 files, 50 MB in total). The effect was seen in 17 of 58 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 84: network timeouts

- **reviewer**: Chen
- **status**: resolved

While reviewing the exporter, Chen found that it reports the wrong line number when two runs start within the same second.
The review ran the exporter on the sample set 751 and on a copy of last month's production
input (27 files, 441 MB in total). The effect was seen in 19 of 67 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 85: Unicode text

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it keeps a file open longer than needed when the configuration file sets a value twice.
The review ran the exporter on the sample set 166 and on a copy of last month's production
input (50 files, 364 MB in total). The effect was seen in 32 of 50 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 86: the documentation

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it allocates a new buffer for every record when the user cancels halfway through.
The review ran the exporter on the sample set 513 and on a copy of last month's production
input (58 files, 797 MB in total). The effect was seen in 4 of 69 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 87: error messages

- **reviewer**: Chen
- **status**: resolved

While reviewing the exporter, Chen found that it allocates a new buffer for every record when the network drops for a few seconds.
The review ran the exporter on the sample set 855 and on a copy of last month's production
input (3 files, 780 MB in total). The effect was seen in 36 of 66 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 88: start-up time

- **reviewer**: Dana
- **status**: resolved

While reviewing the exporter, Dana found that it ignores the configured limit when the input holds a blank line at the end.
The review ran the exporter on the sample set 636 and on a copy of last month's production
input (62 files, 890 MB in total). The effect was seen in 24 of 51 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 89: the cache

- **reviewer**: Hana
- **status**: resolved

While reviewing the exporter, Hana found that it reports the wrong line number when the disk is almost full.
The review ran the exporter on the sample set 536 and on a copy of last month's production
input (8 files, 636 MB in total). The effect was seen in 12 of 60 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 90: the output format

- **reviewer**: Fatima
- **status**: resolved

While reviewing the exporter, Fatima found that it repeats work that it has already done when the locale is not English.
The review ran the exporter on the sample set 705 and on a copy of last month's production
input (73 files, 415 MB in total). The effect was seen in 34 of 80 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 91: the documentation

- **reviewer**: Goran
- **status**: resolved

While reviewing the exporter, Goran found that it writes a warning to the log when the disk is almost full.
The review ran the exporter on the sample set 663 and on a copy of last month's production
input (47 files, 171 MB in total). The effect was seen in 8 of 80 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 92: retries

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it allocates a new buffer for every record when the disk is almost full.
The review ran the exporter on the sample set 838 and on a copy of last month's production
input (79 files, 426 MB in total). The effect was seen in 6 of 77 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 93: the documentation

- **reviewer**: Fatima
- **status**: resolved

While reviewing the exporter, Fatima found that it returns a confusing message when the network drops for a few seconds.
The review ran the exporter on the sample set 414 and on a copy of last month's production
input (70 files, 325 MB in total). The effect was seen in 9 of 41 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 94: the documentation

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it writes a warning to the log when a path contains a space.
The review ran the exporter on the sample set 958 and on a copy of last month's production
input (37 files, 490 MB in total). The effect was seen in 37 of 69 runs.

Fixed by reporting the first failing record with its line number.

## Observation 95: configuration loading

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it repeats work that it has already done when the locale is not English.
The review ran the exporter on the sample set 755 and on a copy of last month's production
input (61 files, 838 MB in total). The effect was seen in 34 of 72 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 96: logging

- **reviewer**: Goran
- **status**: resolved

While reviewing the exporter, Goran found that it reports the wrong line number when the user cancels halfway through.
The review ran the exporter on the sample set 213 and on a copy of last month's production
input (58 files, 433 MB in total). The effect was seen in 26 of 75 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 97: network timeouts

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it repeats work that it has already done when the input holds a blank line at the end.
The review ran the exporter on the sample set 905 and on a copy of last month's production
input (66 files, 881 MB in total). The effect was seen in 36 of 75 runs.

Fixed by reporting the first failing record with its line number.

## Observation 98: file permissions

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it repeats work that it has already done when the disk is almost full.
The review ran the exporter on the sample set 606 and on a copy of last month's production
input (46 files, 210 MB in total). The effect was seen in 34 of 45 runs.

Fixed by reporting the first failing record with its line number.

## Observation 99: Unicode text

- **reviewer**: Eli
- **status**: resolved

While reviewing the exporter, Eli found that it reports the wrong line number when the network drops for a few seconds.
The review ran the exporter on the sample set 106 and on a copy of last month's production
input (3 files, 757 MB in total). The effect was seen in 6 of 63 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 100: start-up time

- **reviewer**: Eli
- **status**: resolved

While reviewing the exporter, Eli found that it reports the wrong line number when the configuration file sets a value twice.
The review ran the exporter on the sample set 940 and on a copy of last month's production
input (82 files, 652 MB in total). The effect was seen in 13 of 41 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 101: the cache

- **reviewer**: Dana
- **status**: resolved

While reviewing the exporter, Dana found that it repeats work that it has already done when the user cancels halfway through.
The review ran the exporter on the sample set 244 and on a copy of last month's production
input (59 files, 284 MB in total). The effect was seen in 39 of 73 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 102: concurrent runs

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it returns a confusing message when the user cancels halfway through.
The review ran the exporter on the sample set 930 and on a copy of last month's production
input (38 files, 877 MB in total). The effect was seen in 10 of 76 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 103: configuration loading

- **reviewer**: Dana
- **status**: resolved

While reviewing the exporter, Dana found that it writes a warning to the log when the input holds a blank line at the end.
The review ran the exporter on the sample set 922 and on a copy of last month's production
input (45 files, 762 MB in total). The effect was seen in 22 of 61 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 104: the documentation

- **reviewer**: Ben
- **status**: resolved

While reviewing the exporter, Ben found that it takes noticeably longer than expected when the user cancels halfway through.
The review ran the exporter on the sample set 514 and on a copy of last month's production
input (49 files, 464 MB in total). The effect was seen in 28 of 44 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 105: Unicode text

- **reviewer**: Fatima
- **status**: resolved

While reviewing the exporter, Fatima found that it writes a warning to the log when a path contains a space.
The review ran the exporter on the sample set 771 and on a copy of last month's production
input (5 files, 187 MB in total). The effect was seen in 6 of 64 runs.

Fixed by reporting the first failing record with its line number.

## Observation 106: configuration loading

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it repeats work that it has already done when two runs start within the same second.
The review ran the exporter on the sample set 574 and on a copy of last month's production
input (11 files, 545 MB in total). The effect was seen in 13 of 58 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 107: concurrent runs

- **reviewer**: Ben
- **status**: resolved

While reviewing the exporter, Ben found that it ignores the configured limit when the input holds a blank line at the end.
The review ran the exporter on the sample set 140 and on a copy of last month's production
input (43 files, 660 MB in total). The effect was seen in 29 of 45 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 108: retries

- **reviewer**: Hana
- **status**: resolved

While reviewing the exporter, Hana found that it writes a warning to the log when the input mixes Windows and Unix line endings.
The review ran the exporter on the sample set 607 and on a copy of last month's production
input (58 files, 177 MB in total). The effect was seen in 18 of 79 runs.

Fixed by reporting the first failing record with its line number.

## Observation 109: error messages

- **reviewer**: Fatima
- **status**: resolved

While reviewing the exporter, Fatima found that it ignores the configured limit when the user cancels halfway through.
The review ran the exporter on the sample set 624 and on a copy of last month's production
input (12 files, 37 MB in total). The effect was seen in 14 of 64 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 110: large files

- **reviewer**: Eli
- **status**: resolved

While reviewing the exporter, Eli found that it returns a confusing message when a record is longer than 64 KiB.
The review ran the exporter on the sample set 405 and on a copy of last month's production
input (16 files, 786 MB in total). The effect was seen in 15 of 74 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 111: logging

- **reviewer**: Chen
- **status**: resolved

While reviewing the exporter, Chen found that it returns a confusing message when the locale is not English.
The review ran the exporter on the sample set 568 and on a copy of last month's production
input (53 files, 88 MB in total). The effect was seen in 11 of 50 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 112: the cache

- **reviewer**: Eli
- **status**: resolved

While reviewing the exporter, Eli found that it ignores the configured limit when the disk is almost full.
The review ran the exporter on the sample set 495 and on a copy of last month's production
input (65 files, 601 MB in total). The effect was seen in 22 of 53 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 113: error messages

- **reviewer**: Goran
- **status**: resolved

While reviewing the exporter, Goran found that it ignores the configured limit when a record is longer than 64 KiB.
The review ran the exporter on the sample set 284 and on a copy of last month's production
input (35 files, 618 MB in total). The effect was seen in 33 of 60 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 114: configuration loading

- **reviewer**: Chen
- **status**: resolved

While reviewing the exporter, Chen found that it writes a warning to the log when the locale is not English.
The review ran the exporter on the sample set 635 and on a copy of last month's production
input (72 files, 227 MB in total). The effect was seen in 38 of 75 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 115: network timeouts

- **reviewer**: Chen
- **status**: resolved

While reviewing the exporter, Chen found that it ignores the configured limit when the configuration file sets a value twice.
The review ran the exporter on the sample set 664 and on a copy of last month's production
input (33 files, 839 MB in total). The effect was seen in 30 of 66 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 116: the documentation

- **reviewer**: Ben
- **status**: resolved

While reviewing the exporter, Ben found that it ignores the configured limit when two runs start within the same second.
The review ran the exporter on the sample set 553 and on a copy of last month's production
input (8 files, 500 MB in total). The effect was seen in 35 of 51 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 117: input handling

- **reviewer**: Hana
- **status**: resolved

While reviewing the exporter, Hana found that it repeats work that it has already done when the disk is almost full.
The review ran the exporter on the sample set 805 and on a copy of last month's production
input (16 files, 889 MB in total). The effect was seen in 28 of 59 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 118: error messages

- **reviewer**: Chen
- **status**: resolved

While reviewing the exporter, Chen found that it takes noticeably longer than expected when a path contains a space.
The review ran the exporter on the sample set 990 and on a copy of last month's production
input (44 files, 91 MB in total). The effect was seen in 35 of 55 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 119: the documentation

- **reviewer**: Goran
- **status**: resolved

While reviewing the exporter, Goran found that it repeats work that it has already done when the input mixes Windows and Unix line endings.
The review ran the exporter on the sample set 621 and on a copy of last month's production
input (12 files, 443 MB in total). The effect was seen in 31 of 76 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 120: time zones

- **reviewer**: Dana
- **status**: resolved

While reviewing the exporter, Dana found that it writes a warning to the log when the input mixes Windows and Unix line endings.
The review ran the exporter on the sample set 622 and on a copy of last month's production
input (27 files, 591 MB in total). The effect was seen in 29 of 72 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 121: time zones

- **reviewer**: Fatima
- **status**: resolved

While reviewing the exporter, Fatima found that it keeps a file open longer than needed when two runs start within the same second.
The review ran the exporter on the sample set 856 and on a copy of last month's production
input (3 files, 830 MB in total). The effect was seen in 9 of 63 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 122: the cache

- **reviewer**: Goran
- **status**: resolved

While reviewing the exporter, Goran found that it returns a confusing message when two runs start within the same second.
The review ran the exporter on the sample set 282 and on a copy of last month's production
input (67 files, 545 MB in total). The effect was seen in 40 of 80 runs.

Fixed by reporting the first failing record with its line number.

## Observation 123: network timeouts

- **reviewer**: Goran
- **status**: resolved

While reviewing the exporter, Goran found that it allocates a new buffer for every record when the user cancels halfway through.
The review ran the exporter on the sample set 248 and on a copy of last month's production
input (51 files, 462 MB in total). The effect was seen in 31 of 44 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 124: start-up time

- **reviewer**: Goran
- **status**: resolved

While reviewing the exporter, Goran found that it keeps a file open longer than needed when the disk is almost full.
The review ran the exporter on the sample set 875 and on a copy of last month's production
input (25 files, 37 MB in total). The effect was seen in 32 of 77 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 125: memory use

- **reviewer**: Ada
- **status**: resolved

While reviewing the exporter, Ada found that it returns a confusing message when a path contains a space.
The review ran the exporter on the sample set 863 and on a copy of last month's production
input (11 files, 268 MB in total). The effect was seen in 30 of 76 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 126: time zones

- **reviewer**: Chen
- **status**: resolved

While reviewing the exporter, Chen found that it allocates a new buffer for every record when the input holds a blank line at the end.
The review ran the exporter on the sample set 477 and on a copy of last month's production
input (25 files, 136 MB in total). The effect was seen in 5 of 79 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 127: start-up time

- **reviewer**: Ben
- **status**: open

While reviewing the exporter, Ben found that it ignores the configured limit when the user cancels halfway through.
The review ran the exporter on the sample set 178 and on a copy of last month's production
input (10 files, 514 MB in total). The effect was seen in 13 of 53 runs.

No fix has been agreed yet; the owner still needs to choose an approach.

## Observation 128: logging

- **reviewer**: Fatima
- **status**: resolved

While reviewing the exporter, Fatima found that it writes a warning to the log when the disk is almost full.
The review ran the exporter on the sample set 943 and on a copy of last month's production
input (49 files, 184 MB in total). The effect was seen in 23 of 53 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 129: memory use

- **reviewer**: Eli
- **status**: resolved

While reviewing the exporter, Eli found that it returns a confusing message when the input holds a blank line at the end.
The review ran the exporter on the sample set 579 and on a copy of last month's production
input (60 files, 25 MB in total). The effect was seen in 38 of 63 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 130: logging

- **reviewer**: Dana
- **status**: resolved

While reviewing the exporter, Dana found that it keeps a file open longer than needed when a path contains a space.
The review ran the exporter on the sample set 785 and on a copy of last month's production
input (35 files, 428 MB in total). The effect was seen in 31 of 67 runs.

Fixed by checking the value before use; a regression test now covers it.
