# Review Notes: importer

These notes collect what the reviews of the importer found. Each observation records its status: `resolved` or `open`.

## Observation 1: the documentation

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it keeps a file open longer than needed when the input holds a blank line at the end.
The review ran the importer on the sample set 537 and on a copy of last month's production
input (62 files, 469 MB in total). The effect was seen in 12 of 41 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 2: concurrent runs

- **reviewer**: Ben
- **status**: resolved

While reviewing the importer, Ben found that it writes a warning to the log when the locale is not English.
The review ran the importer on the sample set 184 and on a copy of last month's production
input (18 files, 630 MB in total). The effect was seen in 22 of 72 runs.

Fixed by reporting the first failing record with its line number.

## Observation 3: time zones

- **reviewer**: Ben
- **status**: resolved

While reviewing the importer, Ben found that it returns a confusing message when the disk is almost full.
The review ran the importer on the sample set 959 and on a copy of last month's production
input (17 files, 888 MB in total). The effect was seen in 17 of 60 runs.

Fixed by reporting the first failing record with its line number.

## Observation 4: network timeouts

- **reviewer**: Eli
- **status**: resolved

While reviewing the importer, Eli found that it writes a warning to the log when the input holds a blank line at the end.
The review ran the importer on the sample set 229 and on a copy of last month's production
input (16 files, 889 MB in total). The effect was seen in 8 of 77 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 5: concurrent runs

- **reviewer**: Dana
- **status**: resolved

While reviewing the importer, Dana found that it reports the wrong line number when the user cancels halfway through.
The review ran the importer on the sample set 567 and on a copy of last month's production
input (80 files, 263 MB in total). The effect was seen in 13 of 63 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 6: logging

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it ignores the configured limit when the input mixes Windows and Unix line endings.
The review ran the importer on the sample set 187 and on a copy of last month's production
input (33 files, 516 MB in total). The effect was seen in 31 of 65 runs.

Fixed by reporting the first failing record with its line number.

## Observation 7: the command-line options

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it ignores the configured limit when the network drops for a few seconds.
The review ran the importer on the sample set 858 and on a copy of last month's production
input (59 files, 305 MB in total). The effect was seen in 30 of 55 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 8: the command-line options

- **reviewer**: Goran
- **status**: resolved

While reviewing the importer, Goran found that it allocates a new buffer for every record when the network drops for a few seconds.
The review ran the importer on the sample set 220 and on a copy of last month's production
input (6 files, 477 MB in total). The effect was seen in 27 of 59 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 9: concurrent runs

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it takes noticeably longer than expected when the input mixes Windows and Unix line endings.
The review ran the importer on the sample set 794 and on a copy of last month's production
input (7 files, 298 MB in total). The effect was seen in 26 of 54 runs.

Fixed by reporting the first failing record with its line number.

## Observation 10: start-up time

- **reviewer**: Chen
- **status**: resolved

While reviewing the importer, Chen found that it takes noticeably longer than expected when the user cancels halfway through.
The review ran the importer on the sample set 411 and on a copy of last month's production
input (18 files, 90 MB in total). The effect was seen in 18 of 63 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 11: start-up time

- **reviewer**: Dana
- **status**: resolved

While reviewing the importer, Dana found that it keeps a file open longer than needed when the input mixes Windows and Unix line endings.
The review ran the importer on the sample set 333 and on a copy of last month's production
input (54 files, 657 MB in total). The effect was seen in 17 of 79 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 12: Unicode text

- **reviewer**: Dana
- **status**: resolved

While reviewing the importer, Dana found that it allocates a new buffer for every record when a record is longer than 64 KiB.
The review ran the importer on the sample set 139 and on a copy of last month's production
input (27 files, 721 MB in total). The effect was seen in 9 of 45 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 13: error messages

- **reviewer**: Ben
- **status**: resolved

While reviewing the importer, Ben found that it ignores the configured limit when two runs start within the same second.
The review ran the importer on the sample set 550 and on a copy of last month's production
input (8 files, 320 MB in total). The effect was seen in 6 of 72 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 14: large files

- **reviewer**: Goran
- **status**: resolved

While reviewing the importer, Goran found that it returns a confusing message when the network drops for a few seconds.
The review ran the importer on the sample set 899 and on a copy of last month's production
input (2 files, 627 MB in total). The effect was seen in 34 of 51 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 15: retries

- **reviewer**: Goran
- **status**: resolved

While reviewing the importer, Goran found that it reports the wrong line number when the locale is not English.
The review ran the importer on the sample set 306 and on a copy of last month's production
input (70 files, 146 MB in total). The effect was seen in 2 of 69 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 16: configuration loading

- **reviewer**: Dana
- **status**: resolved

While reviewing the importer, Dana found that it allocates a new buffer for every record when the configuration file sets a value twice.
The review ran the importer on the sample set 533 and on a copy of last month's production
input (80 files, 776 MB in total). The effect was seen in 40 of 68 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 17: large files

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it returns a confusing message when a path contains a space.
The review ran the importer on the sample set 899 and on a copy of last month's production
input (5 files, 608 MB in total). The effect was seen in 18 of 58 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 18: the output format

- **reviewer**: Chen
- **status**: resolved

While reviewing the importer, Chen found that it keeps a file open longer than needed when the user cancels halfway through.
The review ran the importer on the sample set 365 and on a copy of last month's production
input (79 files, 800 MB in total). The effect was seen in 5 of 76 runs.

Fixed by reporting the first failing record with its line number.

## Observation 19: error messages

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it repeats work that it has already done when two runs start within the same second.
The review ran the importer on the sample set 737 and on a copy of last month's production
input (29 files, 773 MB in total). The effect was seen in 21 of 57 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 20: the cache

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it writes a warning to the log when the input holds a blank line at the end.
The review ran the importer on the sample set 745 and on a copy of last month's production
input (58 files, 593 MB in total). The effect was seen in 16 of 67 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 21: input handling

- **reviewer**: Ben
- **status**: resolved

While reviewing the importer, Ben found that it allocates a new buffer for every record when two runs start within the same second.
The review ran the importer on the sample set 806 and on a copy of last month's production
input (54 files, 406 MB in total). The effect was seen in 9 of 78 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 22: the output format

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it returns a confusing message when the input holds a blank line at the end.
The review ran the importer on the sample set 554 and on a copy of last month's production
input (6 files, 254 MB in total). The effect was seen in 25 of 75 runs.

Fixed by reporting the first failing record with its line number.

## Observation 23: the command-line options

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it ignores the configured limit when the locale is not English.
The review ran the importer on the sample set 699 and on a copy of last month's production
input (35 files, 832 MB in total). The effect was seen in 37 of 62 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 24: the documentation

- **reviewer**: Dana
- **status**: resolved

While reviewing the importer, Dana found that it returns a confusing message when the locale is not English.
The review ran the importer on the sample set 788 and on a copy of last month's production
input (80 files, 151 MB in total). The effect was seen in 33 of 65 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 25: the documentation

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it ignores the configured limit when the network drops for a few seconds.
The review ran the importer on the sample set 597 and on a copy of last month's production
input (82 files, 618 MB in total). The effect was seen in 13 of 48 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 26: logging

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it repeats work that it has already done when the disk is almost full.
The review ran the importer on the sample set 821 and on a copy of last month's production
input (55 files, 814 MB in total). The effect was seen in 11 of 44 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 27: network timeouts

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it repeats work that it has already done when a path contains a space.
The review ran the importer on the sample set 563 and on a copy of last month's production
input (47 files, 404 MB in total). The effect was seen in 29 of 79 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 28: start-up time

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it keeps a file open longer than needed when a path contains a space.
The review ran the importer on the sample set 236 and on a copy of last month's production
input (22 files, 670 MB in total). The effect was seen in 22 of 51 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 29: start-up time

- **reviewer**: Goran
- **status**: resolved

While reviewing the importer, Goran found that it reports the wrong line number when a record is longer than 64 KiB.
The review ran the importer on the sample set 265 and on a copy of last month's production
input (50 files, 98 MB in total). The effect was seen in 7 of 46 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 30: the command-line options

- **reviewer**: Ben
- **status**: resolved

While reviewing the importer, Ben found that it allocates a new buffer for every record when two runs start within the same second.
The review ran the importer on the sample set 332 and on a copy of last month's production
input (24 files, 506 MB in total). The effect was seen in 5 of 61 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 31: large files

- **reviewer**: Chen
- **status**: resolved

While reviewing the importer, Chen found that it reports the wrong line number when the locale is not English.
The review ran the importer on the sample set 991 and on a copy of last month's production
input (44 files, 627 MB in total). The effect was seen in 13 of 59 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 32: error messages

- **reviewer**: Eli
- **status**: resolved

While reviewing the importer, Eli found that it ignores the configured limit when two runs start within the same second.
The review ran the importer on the sample set 471 and on a copy of last month's production
input (27 files, 15 MB in total). The effect was seen in 27 of 56 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 33: configuration loading

- **reviewer**: Chen
- **status**: resolved

While reviewing the importer, Chen found that it repeats work that it has already done when a path contains a space.
The review ran the importer on the sample set 834 and on a copy of last month's production
input (30 files, 88 MB in total). The effect was seen in 32 of 48 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 34: the cache

- **reviewer**: Chen
- **status**: resolved

While reviewing the importer, Chen found that it takes noticeably longer than expected when a record is longer than 64 KiB.
The review ran the importer on the sample set 394 and on a copy of last month's production
input (72 files, 373 MB in total). The effect was seen in 11 of 48 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 35: network timeouts

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it takes noticeably longer than expected when the input mixes Windows and Unix line endings.
The review ran the importer on the sample set 306 and on a copy of last month's production
input (63 files, 404 MB in total). The effect was seen in 25 of 66 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 36: Unicode text

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it allocates a new buffer for every record when the user cancels halfway through.
The review ran the importer on the sample set 433 and on a copy of last month's production
input (17 files, 422 MB in total). The effect was seen in 35 of 80 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 37: network timeouts

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it returns a confusing message when the input holds a blank line at the end.
The review ran the importer on the sample set 725 and on a copy of last month's production
input (40 files, 261 MB in total). The effect was seen in 5 of 69 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 38: input handling

- **reviewer**: Chen
- **status**: resolved

While reviewing the importer, Chen found that it repeats work that it has already done when a path contains a space.
The review ran the importer on the sample set 907 and on a copy of last month's production
input (81 files, 633 MB in total). The effect was seen in 20 of 75 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 39: start-up time

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it takes noticeably longer than expected when the configuration file sets a value twice.
The review ran the importer on the sample set 174 and on a copy of last month's production
input (57 files, 861 MB in total). The effect was seen in 15 of 61 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 40: configuration loading

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it takes noticeably longer than expected when a record is longer than 64 KiB.
The review ran the importer on the sample set 800 and on a copy of last month's production
input (33 files, 566 MB in total). The effect was seen in 26 of 78 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 41: the cache

- **reviewer**: Chen
- **status**: resolved

While reviewing the importer, Chen found that it returns a confusing message when the disk is almost full.
The review ran the importer on the sample set 651 and on a copy of last month's production
input (3 files, 813 MB in total). The effect was seen in 33 of 78 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 42: configuration loading

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it takes noticeably longer than expected when a path contains a space.
The review ran the importer on the sample set 116 and on a copy of last month's production
input (74 files, 76 MB in total). The effect was seen in 33 of 73 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 43: time zones

- **reviewer**: Ben
- **status**: resolved

While reviewing the importer, Ben found that it reports the wrong line number when a path contains a space.
The review ran the importer on the sample set 298 and on a copy of last month's production
input (67 files, 327 MB in total). The effect was seen in 5 of 41 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 44: start-up time

- **reviewer**: Ben
- **status**: resolved

While reviewing the importer, Ben found that it ignores the configured limit when the user cancels halfway through.
The review ran the importer on the sample set 920 and on a copy of last month's production
input (38 files, 666 MB in total). The effect was seen in 18 of 45 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 45: the output format

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it keeps a file open longer than needed when the configuration file sets a value twice.
The review ran the importer on the sample set 536 and on a copy of last month's production
input (49 files, 223 MB in total). The effect was seen in 33 of 64 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 46: start-up time

- **reviewer**: Dana
- **status**: resolved

While reviewing the importer, Dana found that it reports the wrong line number when the input mixes Windows and Unix line endings.
The review ran the importer on the sample set 804 and on a copy of last month's production
input (34 files, 384 MB in total). The effect was seen in 18 of 58 runs.

Fixed by reporting the first failing record with its line number.

## Observation 47: retries

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it returns a confusing message when a record is longer than 64 KiB.
The review ran the importer on the sample set 402 and on a copy of last month's production
input (60 files, 535 MB in total). The effect was seen in 24 of 54 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 48: logging

- **reviewer**: Eli
- **status**: resolved

While reviewing the importer, Eli found that it writes a warning to the log when a record is longer than 64 KiB.
The review ran the importer on the sample set 667 and on a copy of last month's production
input (62 files, 636 MB in total). The effect was seen in 24 of 64 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 49: input handling

- **reviewer**: Chen
- **status**: resolved

While reviewing the importer, Chen found that it keeps a file open longer than needed when the input holds a blank line at the end.
The review ran the importer on the sample set 776 and on a copy of last month's production
input (46 files, 860 MB in total). The effect was seen in 6 of 53 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 50: file permissions

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it writes a warning to the log when the input mixes Windows and Unix line endings.
The review ran the importer on the sample set 427 and on a copy of last month's production
input (30 files, 432 MB in total). The effect was seen in 3 of 45 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 51: retries

- **reviewer**: Fatima
- **status**: open

While reviewing the importer, Fatima found that it a file whose last line has no newline drops that line.
The review ran the importer on the sample set 842 and on a copy of last month's production
input (29 files, 359 MB in total). The effect was seen in 2 of 79 runs.

No fix has been agreed yet; the owner still needs to choose an approach.

## Observation 52: retries

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it keeps a file open longer than needed when the locale is not English.
The review ran the importer on the sample set 830 and on a copy of last month's production
input (52 files, 207 MB in total). The effect was seen in 31 of 54 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 53: logging

- **reviewer**: Goran
- **status**: resolved

While reviewing the importer, Goran found that it ignores the configured limit when the user cancels halfway through.
The review ran the importer on the sample set 824 and on a copy of last month's production
input (48 files, 860 MB in total). The effect was seen in 2 of 45 runs.

Fixed by reporting the first failing record with its line number.

## Observation 54: retries

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it ignores the configured limit when two runs start within the same second.
The review ran the importer on the sample set 946 and on a copy of last month's production
input (13 files, 82 MB in total). The effect was seen in 27 of 65 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 55: the documentation

- **reviewer**: Dana
- **status**: resolved

While reviewing the importer, Dana found that it repeats work that it has already done when the locale is not English.
The review ran the importer on the sample set 711 and on a copy of last month's production
input (82 files, 886 MB in total). The effect was seen in 13 of 52 runs.

Fixed by reporting the first failing record with its line number.

## Observation 56: error messages

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it returns a confusing message when the input mixes Windows and Unix line endings.
The review ran the importer on the sample set 207 and on a copy of last month's production
input (45 files, 465 MB in total). The effect was seen in 16 of 80 runs.

Fixed by reporting the first failing record with its line number.

## Observation 57: large files

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it repeats work that it has already done when two runs start within the same second.
The review ran the importer on the sample set 702 and on a copy of last month's production
input (90 files, 613 MB in total). The effect was seen in 31 of 57 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 58: the command-line options

- **reviewer**: Dana
- **status**: resolved

While reviewing the importer, Dana found that it writes a warning to the log when two runs start within the same second.
The review ran the importer on the sample set 440 and on a copy of last month's production
input (23 files, 418 MB in total). The effect was seen in 9 of 53 runs.

Fixed by reporting the first failing record with its line number.

## Observation 59: the documentation

- **reviewer**: Chen
- **status**: resolved

While reviewing the importer, Chen found that it keeps a file open longer than needed when the disk is almost full.
The review ran the importer on the sample set 541 and on a copy of last month's production
input (82 files, 83 MB in total). The effect was seen in 31 of 53 runs.

Fixed by reporting the first failing record with its line number.

## Observation 60: the output format

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it takes noticeably longer than expected when a record is longer than 64 KiB.
The review ran the importer on the sample set 641 and on a copy of last month's production
input (24 files, 171 MB in total). The effect was seen in 6 of 48 runs.

Fixed by reporting the first failing record with its line number.

## Observation 61: input handling

- **reviewer**: Goran
- **status**: resolved

While reviewing the importer, Goran found that it ignores the configured limit when a record is longer than 64 KiB.
The review ran the importer on the sample set 104 and on a copy of last month's production
input (79 files, 455 MB in total). The effect was seen in 8 of 74 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 62: start-up time

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it ignores the configured limit when the configuration file sets a value twice.
The review ran the importer on the sample set 509 and on a copy of last month's production
input (19 files, 18 MB in total). The effect was seen in 38 of 70 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 63: input handling

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it writes a warning to the log when the configuration file sets a value twice.
The review ran the importer on the sample set 443 and on a copy of last month's production
input (80 files, 64 MB in total). The effect was seen in 14 of 77 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 64: Unicode text

- **reviewer**: Dana
- **status**: resolved

While reviewing the importer, Dana found that it takes noticeably longer than expected when the configuration file sets a value twice.
The review ran the importer on the sample set 993 and on a copy of last month's production
input (28 files, 125 MB in total). The effect was seen in 30 of 50 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 65: empty input

- **reviewer**: Goran
- **status**: resolved

While reviewing the importer, Goran found that it returns a confusing message when the input mixes Windows and Unix line endings.
The review ran the importer on the sample set 580 and on a copy of last month's production
input (69 files, 874 MB in total). The effect was seen in 4 of 68 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 66: file permissions

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it allocates a new buffer for every record when the network drops for a few seconds.
The review ran the importer on the sample set 247 and on a copy of last month's production
input (7 files, 805 MB in total). The effect was seen in 14 of 42 runs.

Fixed by reporting the first failing record with its line number.

## Observation 67: the command-line options

- **reviewer**: Eli
- **status**: resolved

While reviewing the importer, Eli found that it repeats work that it has already done when the locale is not English.
The review ran the importer on the sample set 290 and on a copy of last month's production
input (6 files, 212 MB in total). The effect was seen in 17 of 68 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 68: logging

- **reviewer**: Ben
- **status**: resolved

While reviewing the importer, Ben found that it returns a confusing message when the user cancels halfway through.
The review ran the importer on the sample set 733 and on a copy of last month's production
input (80 files, 564 MB in total). The effect was seen in 29 of 79 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 69: the output format

- **reviewer**: Goran
- **status**: resolved

While reviewing the importer, Goran found that it ignores the configured limit when the input mixes Windows and Unix line endings.
The review ran the importer on the sample set 264 and on a copy of last month's production
input (16 files, 385 MB in total). The effect was seen in 23 of 50 runs.

Fixed by reporting the first failing record with its line number.

## Observation 70: configuration loading

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it repeats work that it has already done when the configuration file sets a value twice.
The review ran the importer on the sample set 225 and on a copy of last month's production
input (53 files, 299 MB in total). The effect was seen in 39 of 56 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 71: start-up time

- **reviewer**: Eli
- **status**: resolved

While reviewing the importer, Eli found that it repeats work that it has already done when two runs start within the same second.
The review ran the importer on the sample set 378 and on a copy of last month's production
input (17 files, 169 MB in total). The effect was seen in 18 of 64 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 72: concurrent runs

- **reviewer**: Eli
- **status**: resolved

While reviewing the importer, Eli found that it repeats work that it has already done when the configuration file sets a value twice.
The review ran the importer on the sample set 523 and on a copy of last month's production
input (27 files, 185 MB in total). The effect was seen in 7 of 57 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 73: retries

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it reports the wrong line number when two runs start within the same second.
The review ran the importer on the sample set 305 and on a copy of last month's production
input (84 files, 808 MB in total). The effect was seen in 38 of 49 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 74: time zones

- **reviewer**: Ben
- **status**: resolved

While reviewing the importer, Ben found that it repeats work that it has already done when the input holds a blank line at the end.
The review ran the importer on the sample set 467 and on a copy of last month's production
input (5 files, 872 MB in total). The effect was seen in 12 of 76 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 75: empty input

- **reviewer**: Ada
- **status**: open

While reviewing the importer, Ada found that it returns a confusing message when a path contains a space.
The review ran the importer on the sample set 760 and on a copy of last month's production
input (62 files, 588 MB in total). The effect was seen in 26 of 43 runs.

No fix has been agreed yet; the owner still needs to choose an approach.

## Observation 76: the command-line options

- **reviewer**: Ben
- **status**: resolved

While reviewing the importer, Ben found that it takes noticeably longer than expected when a path contains a space.
The review ran the importer on the sample set 393 and on a copy of last month's production
input (15 files, 702 MB in total). The effect was seen in 5 of 41 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 77: the cache

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it reports the wrong line number when the network drops for a few seconds.
The review ran the importer on the sample set 950 and on a copy of last month's production
input (50 files, 526 MB in total). The effect was seen in 17 of 48 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 78: retries

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it allocates a new buffer for every record when the input holds a blank line at the end.
The review ran the importer on the sample set 936 and on a copy of last month's production
input (11 files, 428 MB in total). The effect was seen in 20 of 66 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 79: empty input

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it writes a warning to the log when the configuration file sets a value twice.
The review ran the importer on the sample set 699 and on a copy of last month's production
input (49 files, 246 MB in total). The effect was seen in 7 of 80 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 80: the command-line options

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it ignores the configured limit when a path contains a space.
The review ran the importer on the sample set 944 and on a copy of last month's production
input (36 files, 586 MB in total). The effect was seen in 24 of 60 runs.

Fixed by reporting the first failing record with its line number.

## Observation 81: input handling

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it takes noticeably longer than expected when the disk is almost full.
The review ran the importer on the sample set 706 and on a copy of last month's production
input (62 files, 527 MB in total). The effect was seen in 40 of 46 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 82: the cache

- **reviewer**: Eli
- **status**: resolved

While reviewing the importer, Eli found that it reports the wrong line number when the input holds a blank line at the end.
The review ran the importer on the sample set 380 and on a copy of last month's production
input (34 files, 666 MB in total). The effect was seen in 15 of 57 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 83: error messages

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it writes a warning to the log when two runs start within the same second.
The review ran the importer on the sample set 894 and on a copy of last month's production
input (42 files, 480 MB in total). The effect was seen in 37 of 64 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 84: empty input

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it reports the wrong line number when two runs start within the same second.
The review ran the importer on the sample set 142 and on a copy of last month's production
input (60 files, 805 MB in total). The effect was seen in 34 of 75 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 85: large files

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it ignores the configured limit when a record is longer than 64 KiB.
The review ran the importer on the sample set 863 and on a copy of last month's production
input (6 files, 667 MB in total). The effect was seen in 11 of 47 runs.

Fixed by reporting the first failing record with its line number.

## Observation 86: the cache

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it keeps a file open longer than needed when the input holds a blank line at the end.
The review ran the importer on the sample set 524 and on a copy of last month's production
input (78 files, 548 MB in total). The effect was seen in 36 of 67 runs.

Fixed by reporting the first failing record with its line number.

## Observation 87: network timeouts

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it allocates a new buffer for every record when the locale is not English.
The review ran the importer on the sample set 666 and on a copy of last month's production
input (13 files, 865 MB in total). The effect was seen in 12 of 50 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 88: memory use

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it allocates a new buffer for every record when two runs start within the same second.
The review ran the importer on the sample set 965 and on a copy of last month's production
input (84 files, 611 MB in total). The effect was seen in 11 of 65 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 89: empty input

- **reviewer**: Goran
- **status**: resolved

While reviewing the importer, Goran found that it keeps a file open longer than needed when two runs start within the same second.
The review ran the importer on the sample set 618 and on a copy of last month's production
input (58 files, 569 MB in total). The effect was seen in 13 of 56 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 90: input handling

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it allocates a new buffer for every record when a record is longer than 64 KiB.
The review ran the importer on the sample set 326 and on a copy of last month's production
input (25 files, 425 MB in total). The effect was seen in 22 of 53 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 91: the cache

- **reviewer**: Dana
- **status**: resolved

While reviewing the importer, Dana found that it keeps a file open longer than needed when the disk is almost full.
The review ran the importer on the sample set 540 and on a copy of last month's production
input (74 files, 613 MB in total). The effect was seen in 36 of 56 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 92: the command-line options

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it reports the wrong line number when a path contains a space.
The review ran the importer on the sample set 689 and on a copy of last month's production
input (89 files, 257 MB in total). The effect was seen in 13 of 63 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 93: time zones

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it reports the wrong line number when two runs start within the same second.
The review ran the importer on the sample set 824 and on a copy of last month's production
input (7 files, 507 MB in total). The effect was seen in 22 of 44 runs.

Fixed by reporting the first failing record with its line number.

## Observation 94: Unicode text

- **reviewer**: Goran
- **status**: resolved

While reviewing the importer, Goran found that it takes noticeably longer than expected when the user cancels halfway through.
The review ran the importer on the sample set 568 and on a copy of last month's production
input (17 files, 634 MB in total). The effect was seen in 7 of 50 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 95: the command-line options

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it writes a warning to the log when the locale is not English.
The review ran the importer on the sample set 148 and on a copy of last month's production
input (78 files, 160 MB in total). The effect was seen in 35 of 76 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 96: start-up time

- **reviewer**: Chen
- **status**: resolved

While reviewing the importer, Chen found that it repeats work that it has already done when the configuration file sets a value twice.
The review ran the importer on the sample set 122 and on a copy of last month's production
input (7 files, 165 MB in total). The effect was seen in 5 of 43 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 97: the documentation

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it returns a confusing message when the disk is almost full.
The review ran the importer on the sample set 783 and on a copy of last month's production
input (17 files, 396 MB in total). The effect was seen in 32 of 70 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 98: configuration loading

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it repeats work that it has already done when two runs start within the same second.
The review ran the importer on the sample set 514 and on a copy of last month's production
input (69 files, 248 MB in total). The effect was seen in 23 of 75 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 99: start-up time

- **reviewer**: Goran
- **status**: resolved

While reviewing the importer, Goran found that it repeats work that it has already done when a path contains a space.
The review ran the importer on the sample set 430 and on a copy of last month's production
input (40 files, 218 MB in total). The effect was seen in 17 of 69 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 100: start-up time

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it keeps a file open longer than needed when a record is longer than 64 KiB.
The review ran the importer on the sample set 574 and on a copy of last month's production
input (25 files, 299 MB in total). The effect was seen in 4 of 62 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 101: input handling

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it keeps a file open longer than needed when the user cancels halfway through.
The review ran the importer on the sample set 447 and on a copy of last month's production
input (11 files, 25 MB in total). The effect was seen in 28 of 66 runs.

Fixed by reporting the first failing record with its line number.

## Observation 102: empty input

- **reviewer**: Dana
- **status**: resolved

While reviewing the importer, Dana found that it reports the wrong line number when the network drops for a few seconds.
The review ran the importer on the sample set 981 and on a copy of last month's production
input (90 files, 205 MB in total). The effect was seen in 18 of 74 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 103: network timeouts

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it writes a warning to the log when two runs start within the same second.
The review ran the importer on the sample set 948 and on a copy of last month's production
input (57 files, 457 MB in total). The effect was seen in 35 of 49 runs.

Fixed by reporting the first failing record with its line number.

## Observation 104: network timeouts

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it takes noticeably longer than expected when the network drops for a few seconds.
The review ran the importer on the sample set 864 and on a copy of last month's production
input (32 files, 818 MB in total). The effect was seen in 22 of 47 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 105: file permissions

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it writes a warning to the log when the configuration file sets a value twice.
The review ran the importer on the sample set 362 and on a copy of last month's production
input (48 files, 546 MB in total). The effect was seen in 13 of 45 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 106: the command-line options

- **reviewer**: Ben
- **status**: resolved

While reviewing the importer, Ben found that it keeps a file open longer than needed when the input holds a blank line at the end.
The review ran the importer on the sample set 473 and on a copy of last month's production
input (62 files, 553 MB in total). The effect was seen in 21 of 47 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 107: error messages

- **reviewer**: Eli
- **status**: resolved

While reviewing the importer, Eli found that it ignores the configured limit when two runs start within the same second.
The review ran the importer on the sample set 329 and on a copy of last month's production
input (35 files, 487 MB in total). The effect was seen in 15 of 67 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 108: empty input

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it writes a warning to the log when two runs start within the same second.
The review ran the importer on the sample set 500 and on a copy of last month's production
input (49 files, 600 MB in total). The effect was seen in 28 of 72 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 109: the cache

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it keeps a file open longer than needed when the network drops for a few seconds.
The review ran the importer on the sample set 756 and on a copy of last month's production
input (9 files, 499 MB in total). The effect was seen in 30 of 45 runs.

Fixed by reporting the first failing record with its line number.

## Observation 110: network timeouts

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it allocates a new buffer for every record when the input mixes Windows and Unix line endings.
The review ran the importer on the sample set 577 and on a copy of last month's production
input (67 files, 770 MB in total). The effect was seen in 33 of 78 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 111: network timeouts

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it reports the wrong line number when two runs start within the same second.
The review ran the importer on the sample set 321 and on a copy of last month's production
input (11 files, 461 MB in total). The effect was seen in 19 of 66 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 112: time zones

- **reviewer**: Goran
- **status**: resolved

While reviewing the importer, Goran found that it writes a warning to the log when a record is longer than 64 KiB.
The review ran the importer on the sample set 393 and on a copy of last month's production
input (73 files, 743 MB in total). The effect was seen in 13 of 45 runs.

Fixed by reporting the first failing record with its line number.

## Observation 113: logging

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it returns a confusing message when two runs start within the same second.
The review ran the importer on the sample set 845 and on a copy of last month's production
input (60 files, 876 MB in total). The effect was seen in 3 of 61 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 114: error messages

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it returns a confusing message when the configuration file sets a value twice.
The review ran the importer on the sample set 592 and on a copy of last month's production
input (78 files, 891 MB in total). The effect was seen in 29 of 41 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 115: configuration loading

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it writes a warning to the log when a record is longer than 64 KiB.
The review ran the importer on the sample set 133 and on a copy of last month's production
input (81 files, 137 MB in total). The effect was seen in 32 of 70 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 116: file permissions

- **reviewer**: Eli
- **status**: resolved

While reviewing the importer, Eli found that it allocates a new buffer for every record when the locale is not English.
The review ran the importer on the sample set 346 and on a copy of last month's production
input (18 files, 838 MB in total). The effect was seen in 13 of 46 runs.

Fixed by reporting the first failing record with its line number.

## Observation 117: retries

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it repeats work that it has already done when the network drops for a few seconds.
The review ran the importer on the sample set 678 and on a copy of last month's production
input (76 files, 741 MB in total). The effect was seen in 24 of 66 runs.

Fixed by reporting the first failing record with its line number.

## Observation 118: time zones

- **reviewer**: Ben
- **status**: resolved

While reviewing the importer, Ben found that it writes a warning to the log when the disk is almost full.
The review ran the importer on the sample set 974 and on a copy of last month's production
input (67 files, 341 MB in total). The effect was seen in 36 of 43 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 119: input handling

- **reviewer**: Goran
- **status**: resolved

While reviewing the importer, Goran found that it returns a confusing message when the network drops for a few seconds.
The review ran the importer on the sample set 301 and on a copy of last month's production
input (74 files, 338 MB in total). The effect was seen in 35 of 53 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 120: error messages

- **reviewer**: Goran
- **status**: resolved

While reviewing the importer, Goran found that it writes a warning to the log when the network drops for a few seconds.
The review ran the importer on the sample set 664 and on a copy of last month's production
input (12 files, 802 MB in total). The effect was seen in 13 of 79 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 121: network timeouts

- **reviewer**: Ada
- **status**: resolved

While reviewing the importer, Ada found that it reports the wrong line number when the disk is almost full.
The review ran the importer on the sample set 246 and on a copy of last month's production
input (13 files, 445 MB in total). The effect was seen in 26 of 65 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 122: empty input

- **reviewer**: Chen
- **status**: resolved

While reviewing the importer, Chen found that it returns a confusing message when the input holds a blank line at the end.
The review ran the importer on the sample set 124 and on a copy of last month's production
input (41 files, 667 MB in total). The effect was seen in 39 of 64 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 123: Unicode text

- **reviewer**: Eli
- **status**: resolved

While reviewing the importer, Eli found that it keeps a file open longer than needed when two runs start within the same second.
The review ran the importer on the sample set 356 and on a copy of last month's production
input (71 files, 726 MB in total). The effect was seen in 32 of 65 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 124: the output format

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it repeats work that it has already done when the network drops for a few seconds.
The review ran the importer on the sample set 623 and on a copy of last month's production
input (34 files, 691 MB in total). The effect was seen in 27 of 57 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 125: network timeouts

- **reviewer**: Fatima
- **status**: resolved

While reviewing the importer, Fatima found that it reports the wrong line number when the input mixes Windows and Unix line endings.
The review ran the importer on the sample set 896 and on a copy of last month's production
input (49 files, 705 MB in total). The effect was seen in 8 of 80 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 126: time zones

- **reviewer**: Ben
- **status**: resolved

While reviewing the importer, Ben found that it ignores the configured limit when the input mixes Windows and Unix line endings.
The review ran the importer on the sample set 564 and on a copy of last month's production
input (57 files, 618 MB in total). The effect was seen in 8 of 45 runs.

Fixed by reporting the first failing record with its line number.

## Observation 127: empty input

- **reviewer**: Hana
- **status**: resolved

While reviewing the importer, Hana found that it reports the wrong line number when the input mixes Windows and Unix line endings.
The review ran the importer on the sample set 186 and on a copy of last month's production
input (51 files, 572 MB in total). The effect was seen in 20 of 69 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 128: concurrent runs

- **reviewer**: Eli
- **status**: resolved

While reviewing the importer, Eli found that it writes a warning to the log when a record is longer than 64 KiB.
The review ran the importer on the sample set 699 and on a copy of last month's production
input (52 files, 714 MB in total). The effect was seen in 2 of 52 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 129: network timeouts

- **reviewer**: Eli
- **status**: resolved

While reviewing the importer, Eli found that it writes a warning to the log when the network drops for a few seconds.
The review ran the importer on the sample set 102 and on a copy of last month's production
input (56 files, 11 MB in total). The effect was seen in 20 of 56 runs.

Fixed by reporting the first failing record with its line number.

## Observation 130: concurrent runs

- **reviewer**: Ben
- **status**: resolved

While reviewing the importer, Ben found that it allocates a new buffer for every record when a record is longer than 64 KiB.
The review ran the importer on the sample set 830 and on a copy of last month's production
input (60 files, 19 MB in total). The effect was seen in 16 of 42 runs.

Fixed by reporting the first failing record with its line number.
