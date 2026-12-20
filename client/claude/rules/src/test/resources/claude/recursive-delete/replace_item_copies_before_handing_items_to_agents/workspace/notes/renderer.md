# Review Notes: renderer

These notes collect what the reviews of the renderer found. Each observation records its status: `resolved` or `open`.

## Observation 1: the output format

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it writes a warning to the log when the user cancels halfway through.
The review ran the renderer on the sample set 671 and on a copy of last month's production
input (42 files, 234 MB in total). The effect was seen in 19 of 48 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 2: file permissions

- **reviewer**: Ben
- **status**: resolved

While reviewing the renderer, Ben found that it repeats work that it has already done when the input mixes Windows and Unix line endings.
The review ran the renderer on the sample set 894 and on a copy of last month's production
input (26 files, 429 MB in total). The effect was seen in 8 of 66 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 3: the command-line options

- **reviewer**: Chen
- **status**: resolved

While reviewing the renderer, Chen found that it reports the wrong line number when a path contains a space.
The review ran the renderer on the sample set 409 and on a copy of last month's production
input (6 files, 445 MB in total). The effect was seen in 26 of 80 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 4: large files

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it keeps a file open longer than needed when a path contains a space.
The review ran the renderer on the sample set 884 and on a copy of last month's production
input (5 files, 889 MB in total). The effect was seen in 33 of 80 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 5: concurrent runs

- **reviewer**: Hana
- **status**: resolved

While reviewing the renderer, Hana found that it allocates a new buffer for every record when the user cancels halfway through.
The review ran the renderer on the sample set 145 and on a copy of last month's production
input (78 files, 342 MB in total). The effect was seen in 36 of 53 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 6: time zones

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it writes a warning to the log when the network drops for a few seconds.
The review ran the renderer on the sample set 780 and on a copy of last month's production
input (84 files, 540 MB in total). The effect was seen in 14 of 57 runs.

Fixed by reporting the first failing record with its line number.

## Observation 7: file permissions

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it allocates a new buffer for every record when the configuration file sets a value twice.
The review ran the renderer on the sample set 448 and on a copy of last month's production
input (75 files, 143 MB in total). The effect was seen in 36 of 62 runs.

Fixed by reporting the first failing record with its line number.

## Observation 8: retries

- **reviewer**: Hana
- **status**: resolved

While reviewing the renderer, Hana found that it keeps a file open longer than needed when the network drops for a few seconds.
The review ran the renderer on the sample set 641 and on a copy of last month's production
input (28 files, 632 MB in total). The effect was seen in 21 of 58 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 9: the command-line options

- **reviewer**: Ben
- **status**: resolved

While reviewing the renderer, Ben found that it repeats work that it has already done when the network drops for a few seconds.
The review ran the renderer on the sample set 379 and on a copy of last month's production
input (71 files, 197 MB in total). The effect was seen in 5 of 44 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 10: empty input

- **reviewer**: Eli
- **status**: resolved

While reviewing the renderer, Eli found that it allocates a new buffer for every record when the input mixes Windows and Unix line endings.
The review ran the renderer on the sample set 676 and on a copy of last month's production
input (9 files, 582 MB in total). The effect was seen in 22 of 49 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 11: error messages

- **reviewer**: Chen
- **status**: resolved

While reviewing the renderer, Chen found that it allocates a new buffer for every record when the disk is almost full.
The review ran the renderer on the sample set 473 and on a copy of last month's production
input (34 files, 602 MB in total). The effect was seen in 36 of 66 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 12: file permissions

- **reviewer**: Fatima
- **status**: resolved

While reviewing the renderer, Fatima found that it reports the wrong line number when the disk is almost full.
The review ran the renderer on the sample set 709 and on a copy of last month's production
input (89 files, 840 MB in total). The effect was seen in 18 of 55 runs.

Fixed by reporting the first failing record with its line number.

## Observation 13: the cache

- **reviewer**: Ben
- **status**: resolved

While reviewing the renderer, Ben found that it ignores the configured limit when the disk is almost full.
The review ran the renderer on the sample set 909 and on a copy of last month's production
input (4 files, 787 MB in total). The effect was seen in 30 of 62 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 14: network timeouts

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it reports the wrong line number when the locale is not English.
The review ran the renderer on the sample set 555 and on a copy of last month's production
input (50 files, 589 MB in total). The effect was seen in 20 of 64 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 15: the command-line options

- **reviewer**: Eli
- **status**: resolved

While reviewing the renderer, Eli found that it ignores the configured limit when the locale is not English.
The review ran the renderer on the sample set 145 and on a copy of last month's production
input (49 files, 226 MB in total). The effect was seen in 18 of 64 runs.

Fixed by reporting the first failing record with its line number.

## Observation 16: file permissions

- **reviewer**: Chen
- **status**: resolved

While reviewing the renderer, Chen found that it allocates a new buffer for every record when the disk is almost full.
The review ran the renderer on the sample set 521 and on a copy of last month's production
input (19 files, 802 MB in total). The effect was seen in 26 of 79 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 17: the output format

- **reviewer**: Chen
- **status**: resolved

While reviewing the renderer, Chen found that it repeats work that it has already done when the network drops for a few seconds.
The review ran the renderer on the sample set 779 and on a copy of last month's production
input (11 files, 621 MB in total). The effect was seen in 26 of 63 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 18: the cache

- **reviewer**: Chen
- **status**: resolved

While reviewing the renderer, Chen found that it repeats work that it has already done when a record is longer than 64 KiB.
The review ran the renderer on the sample set 817 and on a copy of last month's production
input (73 files, 438 MB in total). The effect was seen in 16 of 53 runs.

Fixed by reporting the first failing record with its line number.

## Observation 19: start-up time

- **reviewer**: Ada
- **status**: resolved

While reviewing the renderer, Ada found that it keeps a file open longer than needed when the input holds a blank line at the end.
The review ran the renderer on the sample set 844 and on a copy of last month's production
input (15 files, 642 MB in total). The effect was seen in 8 of 70 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 20: the documentation

- **reviewer**: Ada
- **status**: resolved

While reviewing the renderer, Ada found that it writes a warning to the log when the network drops for a few seconds.
The review ran the renderer on the sample set 412 and on a copy of last month's production
input (24 files, 20 MB in total). The effect was seen in 37 of 55 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 21: error messages

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it returns a confusing message when the configuration file sets a value twice.
The review ran the renderer on the sample set 115 and on a copy of last month's production
input (2 files, 548 MB in total). The effect was seen in 28 of 52 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 22: the documentation

- **reviewer**: Hana
- **status**: resolved

While reviewing the renderer, Hana found that it repeats work that it has already done when a path contains a space.
The review ran the renderer on the sample set 915 and on a copy of last month's production
input (38 files, 343 MB in total). The effect was seen in 20 of 62 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 23: empty input

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it reports the wrong line number when a record is longer than 64 KiB.
The review ran the renderer on the sample set 121 and on a copy of last month's production
input (19 files, 533 MB in total). The effect was seen in 14 of 73 runs.

Fixed by reporting the first failing record with its line number.

## Observation 24: time zones

- **reviewer**: Chen
- **status**: resolved

While reviewing the renderer, Chen found that it keeps a file open longer than needed when a path contains a space.
The review ran the renderer on the sample set 942 and on a copy of last month's production
input (82 files, 304 MB in total). The effect was seen in 10 of 54 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 25: network timeouts

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it takes noticeably longer than expected when the input holds a blank line at the end.
The review ran the renderer on the sample set 647 and on a copy of last month's production
input (12 files, 156 MB in total). The effect was seen in 20 of 65 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 26: network timeouts

- **reviewer**: Eli
- **status**: open

While reviewing the renderer, Eli found that it a page break inside a table loses the header row.
The review ran the renderer on the sample set 274 and on a copy of last month's production
input (17 files, 100 MB in total). The effect was seen in 26 of 49 runs.

No fix has been agreed yet; the owner still needs to choose an approach.

## Observation 27: the documentation

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it returns a confusing message when the input mixes Windows and Unix line endings.
The review ran the renderer on the sample set 176 and on a copy of last month's production
input (75 files, 18 MB in total). The effect was seen in 27 of 60 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 28: the documentation

- **reviewer**: Eli
- **status**: resolved

While reviewing the renderer, Eli found that it returns a confusing message when the network drops for a few seconds.
The review ran the renderer on the sample set 918 and on a copy of last month's production
input (27 files, 586 MB in total). The effect was seen in 15 of 76 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 29: the output format

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it returns a confusing message when a record is longer than 64 KiB.
The review ran the renderer on the sample set 271 and on a copy of last month's production
input (17 files, 779 MB in total). The effect was seen in 21 of 66 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 30: configuration loading

- **reviewer**: Hana
- **status**: resolved

While reviewing the renderer, Hana found that it keeps a file open longer than needed when the input mixes Windows and Unix line endings.
The review ran the renderer on the sample set 972 and on a copy of last month's production
input (10 files, 203 MB in total). The effect was seen in 13 of 71 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 31: the documentation

- **reviewer**: Eli
- **status**: resolved

While reviewing the renderer, Eli found that it ignores the configured limit when a path contains a space.
The review ran the renderer on the sample set 358 and on a copy of last month's production
input (77 files, 577 MB in total). The effect was seen in 34 of 71 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 32: time zones

- **reviewer**: Fatima
- **status**: resolved

While reviewing the renderer, Fatima found that it repeats work that it has already done when the disk is almost full.
The review ran the renderer on the sample set 533 and on a copy of last month's production
input (67 files, 344 MB in total). The effect was seen in 40 of 77 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 33: file permissions

- **reviewer**: Ada
- **status**: resolved

While reviewing the renderer, Ada found that it reports the wrong line number when the input mixes Windows and Unix line endings.
The review ran the renderer on the sample set 190 and on a copy of last month's production
input (10 files, 190 MB in total). The effect was seen in 17 of 64 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 34: the documentation

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it keeps a file open longer than needed when a path contains a space.
The review ran the renderer on the sample set 265 and on a copy of last month's production
input (53 files, 329 MB in total). The effect was seen in 10 of 41 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 35: logging

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it repeats work that it has already done when a record is longer than 64 KiB.
The review ran the renderer on the sample set 189 and on a copy of last month's production
input (89 files, 93 MB in total). The effect was seen in 19 of 72 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 36: network timeouts

- **reviewer**: Ben
- **status**: resolved

While reviewing the renderer, Ben found that it keeps a file open longer than needed when a record is longer than 64 KiB.
The review ran the renderer on the sample set 353 and on a copy of last month's production
input (6 files, 305 MB in total). The effect was seen in 24 of 43 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 37: logging

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it ignores the configured limit when two runs start within the same second.
The review ran the renderer on the sample set 420 and on a copy of last month's production
input (72 files, 383 MB in total). The effect was seen in 38 of 59 runs.

Fixed by reporting the first failing record with its line number.

## Observation 38: retries

- **reviewer**: Chen
- **status**: resolved

While reviewing the renderer, Chen found that it ignores the configured limit when the locale is not English.
The review ran the renderer on the sample set 230 and on a copy of last month's production
input (49 files, 215 MB in total). The effect was seen in 39 of 78 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 39: the output format

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it returns a confusing message when the input holds a blank line at the end.
The review ran the renderer on the sample set 134 and on a copy of last month's production
input (15 files, 839 MB in total). The effect was seen in 2 of 42 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 40: input handling

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it returns a confusing message when the network drops for a few seconds.
The review ran the renderer on the sample set 347 and on a copy of last month's production
input (26 files, 618 MB in total). The effect was seen in 7 of 77 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 41: the documentation

- **reviewer**: Ada
- **status**: resolved

While reviewing the renderer, Ada found that it writes a warning to the log when the user cancels halfway through.
The review ran the renderer on the sample set 768 and on a copy of last month's production
input (38 files, 195 MB in total). The effect was seen in 22 of 57 runs.

Fixed by reporting the first failing record with its line number.

## Observation 42: input handling

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it reports the wrong line number when a record is longer than 64 KiB.
The review ran the renderer on the sample set 509 and on a copy of last month's production
input (88 files, 561 MB in total). The effect was seen in 36 of 79 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 43: retries

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it takes noticeably longer than expected when the input holds a blank line at the end.
The review ran the renderer on the sample set 561 and on a copy of last month's production
input (61 files, 725 MB in total). The effect was seen in 18 of 49 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 44: configuration loading

- **reviewer**: Ada
- **status**: resolved

While reviewing the renderer, Ada found that it repeats work that it has already done when a path contains a space.
The review ran the renderer on the sample set 851 and on a copy of last month's production
input (67 files, 290 MB in total). The effect was seen in 36 of 77 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 45: the output format

- **reviewer**: Fatima
- **status**: resolved

While reviewing the renderer, Fatima found that it ignores the configured limit when the configuration file sets a value twice.
The review ran the renderer on the sample set 671 and on a copy of last month's production
input (52 files, 390 MB in total). The effect was seen in 36 of 44 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 46: error messages

- **reviewer**: Ada
- **status**: resolved

While reviewing the renderer, Ada found that it repeats work that it has already done when two runs start within the same second.
The review ran the renderer on the sample set 606 and on a copy of last month's production
input (39 files, 127 MB in total). The effect was seen in 14 of 60 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 47: empty input

- **reviewer**: Eli
- **status**: resolved

While reviewing the renderer, Eli found that it takes noticeably longer than expected when a path contains a space.
The review ran the renderer on the sample set 748 and on a copy of last month's production
input (41 files, 507 MB in total). The effect was seen in 15 of 58 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 48: start-up time

- **reviewer**: Eli
- **status**: resolved

While reviewing the renderer, Eli found that it ignores the configured limit when the input holds a blank line at the end.
The review ran the renderer on the sample set 588 and on a copy of last month's production
input (20 files, 800 MB in total). The effect was seen in 3 of 43 runs.

Fixed by reporting the first failing record with its line number.

## Observation 49: concurrent runs

- **reviewer**: Chen
- **status**: resolved

While reviewing the renderer, Chen found that it repeats work that it has already done when the input mixes Windows and Unix line endings.
The review ran the renderer on the sample set 616 and on a copy of last month's production
input (88 files, 369 MB in total). The effect was seen in 33 of 66 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 50: memory use

- **reviewer**: Hana
- **status**: resolved

While reviewing the renderer, Hana found that it reports the wrong line number when the input mixes Windows and Unix line endings.
The review ran the renderer on the sample set 383 and on a copy of last month's production
input (44 files, 155 MB in total). The effect was seen in 20 of 57 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 51: concurrent runs

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it ignores the configured limit when the configuration file sets a value twice.
The review ran the renderer on the sample set 439 and on a copy of last month's production
input (6 files, 589 MB in total). The effect was seen in 25 of 44 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 52: large files

- **reviewer**: Ada
- **status**: resolved

While reviewing the renderer, Ada found that it repeats work that it has already done when the input mixes Windows and Unix line endings.
The review ran the renderer on the sample set 939 and on a copy of last month's production
input (54 files, 46 MB in total). The effect was seen in 33 of 55 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 53: time zones

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it reports the wrong line number when the network drops for a few seconds.
The review ran the renderer on the sample set 162 and on a copy of last month's production
input (41 files, 528 MB in total). The effect was seen in 38 of 42 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 54: retries

- **reviewer**: Ben
- **status**: resolved

While reviewing the renderer, Ben found that it keeps a file open longer than needed when two runs start within the same second.
The review ran the renderer on the sample set 705 and on a copy of last month's production
input (85 files, 495 MB in total). The effect was seen in 40 of 55 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 55: time zones

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it returns a confusing message when a path contains a space.
The review ran the renderer on the sample set 202 and on a copy of last month's production
input (86 files, 416 MB in total). The effect was seen in 3 of 42 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 56: error messages

- **reviewer**: Eli
- **status**: resolved

While reviewing the renderer, Eli found that it returns a confusing message when the input holds a blank line at the end.
The review ran the renderer on the sample set 616 and on a copy of last month's production
input (12 files, 142 MB in total). The effect was seen in 40 of 49 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 57: the documentation

- **reviewer**: Chen
- **status**: resolved

While reviewing the renderer, Chen found that it writes a warning to the log when the locale is not English.
The review ran the renderer on the sample set 136 and on a copy of last month's production
input (54 files, 793 MB in total). The effect was seen in 6 of 69 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 58: input handling

- **reviewer**: Fatima
- **status**: resolved

While reviewing the renderer, Fatima found that it keeps a file open longer than needed when the user cancels halfway through.
The review ran the renderer on the sample set 717 and on a copy of last month's production
input (78 files, 244 MB in total). The effect was seen in 33 of 46 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 59: Unicode text

- **reviewer**: Hana
- **status**: resolved

While reviewing the renderer, Hana found that it repeats work that it has already done when the input holds a blank line at the end.
The review ran the renderer on the sample set 305 and on a copy of last month's production
input (15 files, 407 MB in total). The effect was seen in 40 of 63 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 60: retries

- **reviewer**: Fatima
- **status**: resolved

While reviewing the renderer, Fatima found that it ignores the configured limit when a path contains a space.
The review ran the renderer on the sample set 121 and on a copy of last month's production
input (86 files, 233 MB in total). The effect was seen in 15 of 69 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 61: configuration loading

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it writes a warning to the log when two runs start within the same second.
The review ran the renderer on the sample set 766 and on a copy of last month's production
input (33 files, 748 MB in total). The effect was seen in 37 of 64 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 62: large files

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it repeats work that it has already done when the disk is almost full.
The review ran the renderer on the sample set 942 and on a copy of last month's production
input (79 files, 386 MB in total). The effect was seen in 3 of 49 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 63: large files

- **reviewer**: Eli
- **status**: resolved

While reviewing the renderer, Eli found that it takes noticeably longer than expected when the network drops for a few seconds.
The review ran the renderer on the sample set 500 and on a copy of last month's production
input (51 files, 598 MB in total). The effect was seen in 12 of 61 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 64: the cache

- **reviewer**: Eli
- **status**: resolved

While reviewing the renderer, Eli found that it writes a warning to the log when the user cancels halfway through.
The review ran the renderer on the sample set 757 and on a copy of last month's production
input (63 files, 693 MB in total). The effect was seen in 19 of 56 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 65: start-up time

- **reviewer**: Eli
- **status**: resolved

While reviewing the renderer, Eli found that it allocates a new buffer for every record when a path contains a space.
The review ran the renderer on the sample set 739 and on a copy of last month's production
input (2 files, 657 MB in total). The effect was seen in 26 of 54 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 66: the cache

- **reviewer**: Fatima
- **status**: resolved

While reviewing the renderer, Fatima found that it reports the wrong line number when the configuration file sets a value twice.
The review ran the renderer on the sample set 347 and on a copy of last month's production
input (30 files, 797 MB in total). The effect was seen in 25 of 42 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 67: Unicode text

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it writes a warning to the log when the user cancels halfway through.
The review ran the renderer on the sample set 260 and on a copy of last month's production
input (69 files, 532 MB in total). The effect was seen in 11 of 74 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 68: error messages

- **reviewer**: Eli
- **status**: resolved

While reviewing the renderer, Eli found that it repeats work that it has already done when the user cancels halfway through.
The review ran the renderer on the sample set 764 and on a copy of last month's production
input (3 files, 827 MB in total). The effect was seen in 8 of 71 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 69: the cache

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it allocates a new buffer for every record when the disk is almost full.
The review ran the renderer on the sample set 986 and on a copy of last month's production
input (14 files, 225 MB in total). The effect was seen in 13 of 41 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 70: time zones

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it ignores the configured limit when the configuration file sets a value twice.
The review ran the renderer on the sample set 204 and on a copy of last month's production
input (30 files, 362 MB in total). The effect was seen in 22 of 79 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 71: network timeouts

- **reviewer**: Ben
- **status**: resolved

While reviewing the renderer, Ben found that it writes a warning to the log when a record is longer than 64 KiB.
The review ran the renderer on the sample set 558 and on a copy of last month's production
input (32 files, 131 MB in total). The effect was seen in 11 of 68 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 72: start-up time

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it allocates a new buffer for every record when the network drops for a few seconds.
The review ran the renderer on the sample set 684 and on a copy of last month's production
input (72 files, 753 MB in total). The effect was seen in 36 of 75 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 73: the cache

- **reviewer**: Fatima
- **status**: resolved

While reviewing the renderer, Fatima found that it returns a confusing message when the input mixes Windows and Unix line endings.
The review ran the renderer on the sample set 205 and on a copy of last month's production
input (71 files, 71 MB in total). The effect was seen in 3 of 60 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 74: network timeouts

- **reviewer**: Ben
- **status**: resolved

While reviewing the renderer, Ben found that it repeats work that it has already done when a path contains a space.
The review ran the renderer on the sample set 215 and on a copy of last month's production
input (43 files, 366 MB in total). The effect was seen in 21 of 48 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 75: Unicode text

- **reviewer**: Hana
- **status**: resolved

While reviewing the renderer, Hana found that it writes a warning to the log when a path contains a space.
The review ran the renderer on the sample set 924 and on a copy of last month's production
input (29 files, 557 MB in total). The effect was seen in 9 of 67 runs.

Fixed by reporting the first failing record with its line number.

## Observation 76: memory use

- **reviewer**: Fatima
- **status**: resolved

While reviewing the renderer, Fatima found that it allocates a new buffer for every record when a path contains a space.
The review ran the renderer on the sample set 472 and on a copy of last month's production
input (50 files, 713 MB in total). The effect was seen in 31 of 44 runs.

Fixed by reporting the first failing record with its line number.

## Observation 77: retries

- **reviewer**: Ben
- **status**: resolved

While reviewing the renderer, Ben found that it returns a confusing message when the disk is almost full.
The review ran the renderer on the sample set 501 and on a copy of last month's production
input (19 files, 400 MB in total). The effect was seen in 18 of 73 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 78: logging

- **reviewer**: Ada
- **status**: resolved

While reviewing the renderer, Ada found that it reports the wrong line number when the locale is not English.
The review ran the renderer on the sample set 233 and on a copy of last month's production
input (24 files, 756 MB in total). The effect was seen in 14 of 62 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 79: time zones

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it reports the wrong line number when the input holds a blank line at the end.
The review ran the renderer on the sample set 501 and on a copy of last month's production
input (26 files, 846 MB in total). The effect was seen in 40 of 72 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 80: the documentation

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it takes noticeably longer than expected when two runs start within the same second.
The review ran the renderer on the sample set 799 and on a copy of last month's production
input (45 files, 728 MB in total). The effect was seen in 31 of 50 runs.

Fixed by reporting the first failing record with its line number.

## Observation 81: large files

- **reviewer**: Chen
- **status**: resolved

While reviewing the renderer, Chen found that it writes a warning to the log when a record is longer than 64 KiB.
The review ran the renderer on the sample set 537 and on a copy of last month's production
input (21 files, 449 MB in total). The effect was seen in 25 of 74 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 82: empty input

- **reviewer**: Ada
- **status**: resolved

While reviewing the renderer, Ada found that it takes noticeably longer than expected when the input mixes Windows and Unix line endings.
The review ran the renderer on the sample set 302 and on a copy of last month's production
input (61 files, 498 MB in total). The effect was seen in 19 of 62 runs.

Fixed by reporting the first failing record with its line number.

## Observation 83: logging

- **reviewer**: Hana
- **status**: resolved

While reviewing the renderer, Hana found that it allocates a new buffer for every record when two runs start within the same second.
The review ran the renderer on the sample set 266 and on a copy of last month's production
input (57 files, 193 MB in total). The effect was seen in 15 of 64 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 84: logging

- **reviewer**: Eli
- **status**: resolved

While reviewing the renderer, Eli found that it returns a confusing message when the user cancels halfway through.
The review ran the renderer on the sample set 991 and on a copy of last month's production
input (26 files, 715 MB in total). The effect was seen in 15 of 75 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 85: file permissions

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it ignores the configured limit when the network drops for a few seconds.
The review ran the renderer on the sample set 746 and on a copy of last month's production
input (29 files, 867 MB in total). The effect was seen in 34 of 70 runs.

Fixed by reporting the first failing record with its line number.

## Observation 86: memory use

- **reviewer**: Hana
- **status**: resolved

While reviewing the renderer, Hana found that it returns a confusing message when two runs start within the same second.
The review ran the renderer on the sample set 952 and on a copy of last month's production
input (75 files, 385 MB in total). The effect was seen in 20 of 80 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 87: retries

- **reviewer**: Ada
- **status**: resolved

While reviewing the renderer, Ada found that it repeats work that it has already done when a path contains a space.
The review ran the renderer on the sample set 346 and on a copy of last month's production
input (50 files, 574 MB in total). The effect was seen in 19 of 76 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 88: large files

- **reviewer**: Fatima
- **status**: resolved

While reviewing the renderer, Fatima found that it ignores the configured limit when the locale is not English.
The review ran the renderer on the sample set 759 and on a copy of last month's production
input (15 files, 569 MB in total). The effect was seen in 16 of 51 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 89: network timeouts

- **reviewer**: Ada
- **status**: resolved

While reviewing the renderer, Ada found that it allocates a new buffer for every record when the input holds a blank line at the end.
The review ran the renderer on the sample set 770 and on a copy of last month's production
input (12 files, 676 MB in total). The effect was seen in 11 of 80 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 90: error messages

- **reviewer**: Ada
- **status**: resolved

While reviewing the renderer, Ada found that it returns a confusing message when the locale is not English.
The review ran the renderer on the sample set 444 and on a copy of last month's production
input (40 files, 275 MB in total). The effect was seen in 29 of 47 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 91: the documentation

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it ignores the configured limit when a path contains a space.
The review ran the renderer on the sample set 906 and on a copy of last month's production
input (2 files, 67 MB in total). The effect was seen in 28 of 74 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 92: input handling

- **reviewer**: Ben
- **status**: resolved

While reviewing the renderer, Ben found that it keeps a file open longer than needed when the user cancels halfway through.
The review ran the renderer on the sample set 924 and on a copy of last month's production
input (43 files, 855 MB in total). The effect was seen in 13 of 74 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 93: time zones

- **reviewer**: Hana
- **status**: resolved

While reviewing the renderer, Hana found that it writes a warning to the log when two runs start within the same second.
The review ran the renderer on the sample set 259 and on a copy of last month's production
input (58 files, 460 MB in total). The effect was seen in 14 of 80 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 94: large files

- **reviewer**: Ben
- **status**: resolved

While reviewing the renderer, Ben found that it writes a warning to the log when the input mixes Windows and Unix line endings.
The review ran the renderer on the sample set 414 and on a copy of last month's production
input (48 files, 465 MB in total). The effect was seen in 13 of 60 runs.

Fixed by reporting the first failing record with its line number.

## Observation 95: the command-line options

- **reviewer**: Ben
- **status**: resolved

While reviewing the renderer, Ben found that it takes noticeably longer than expected when the disk is almost full.
The review ran the renderer on the sample set 323 and on a copy of last month's production
input (23 files, 152 MB in total). The effect was seen in 25 of 68 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 96: the output format

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it reports the wrong line number when a path contains a space.
The review ran the renderer on the sample set 641 and on a copy of last month's production
input (35 files, 103 MB in total). The effect was seen in 33 of 56 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 97: empty input

- **reviewer**: Ben
- **status**: resolved

While reviewing the renderer, Ben found that it returns a confusing message when the network drops for a few seconds.
The review ran the renderer on the sample set 615 and on a copy of last month's production
input (82 files, 764 MB in total). The effect was seen in 39 of 59 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 98: configuration loading

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it allocates a new buffer for every record when a path contains a space.
The review ran the renderer on the sample set 297 and on a copy of last month's production
input (72 files, 571 MB in total). The effect was seen in 35 of 56 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 99: concurrent runs

- **reviewer**: Fatima
- **status**: resolved

While reviewing the renderer, Fatima found that it allocates a new buffer for every record when the network drops for a few seconds.
The review ran the renderer on the sample set 970 and on a copy of last month's production
input (54 files, 623 MB in total). The effect was seen in 6 of 65 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 100: logging

- **reviewer**: Ben
- **status**: resolved

While reviewing the renderer, Ben found that it returns a confusing message when a path contains a space.
The review ran the renderer on the sample set 364 and on a copy of last month's production
input (72 files, 215 MB in total). The effect was seen in 12 of 44 runs.

Fixed by reporting the first failing record with its line number.

## Observation 101: file permissions

- **reviewer**: Ada
- **status**: resolved

While reviewing the renderer, Ada found that it reports the wrong line number when the input holds a blank line at the end.
The review ran the renderer on the sample set 655 and on a copy of last month's production
input (86 files, 24 MB in total). The effect was seen in 20 of 75 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 102: start-up time

- **reviewer**: Eli
- **status**: resolved

While reviewing the renderer, Eli found that it takes noticeably longer than expected when the disk is almost full.
The review ran the renderer on the sample set 311 and on a copy of last month's production
input (85 files, 825 MB in total). The effect was seen in 16 of 43 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 103: network timeouts

- **reviewer**: Eli
- **status**: resolved

While reviewing the renderer, Eli found that it keeps a file open longer than needed when the disk is almost full.
The review ran the renderer on the sample set 522 and on a copy of last month's production
input (15 files, 609 MB in total). The effect was seen in 24 of 52 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 104: concurrent runs

- **reviewer**: Chen
- **status**: resolved

While reviewing the renderer, Chen found that it returns a confusing message when a record is longer than 64 KiB.
The review ran the renderer on the sample set 593 and on a copy of last month's production
input (75 files, 355 MB in total). The effect was seen in 22 of 47 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 105: the cache

- **reviewer**: Fatima
- **status**: resolved

While reviewing the renderer, Fatima found that it allocates a new buffer for every record when the input holds a blank line at the end.
The review ran the renderer on the sample set 678 and on a copy of last month's production
input (2 files, 688 MB in total). The effect was seen in 14 of 62 runs.

Fixed by reporting the first failing record with its line number.

## Observation 106: file permissions

- **reviewer**: Ada
- **status**: resolved

While reviewing the renderer, Ada found that it ignores the configured limit when the locale is not English.
The review ran the renderer on the sample set 228 and on a copy of last month's production
input (28 files, 386 MB in total). The effect was seen in 9 of 46 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 107: large files

- **reviewer**: Ada
- **status**: resolved

While reviewing the renderer, Ada found that it repeats work that it has already done when the disk is almost full.
The review ran the renderer on the sample set 525 and on a copy of last month's production
input (14 files, 301 MB in total). The effect was seen in 11 of 57 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 108: start-up time

- **reviewer**: Chen
- **status**: resolved

While reviewing the renderer, Chen found that it repeats work that it has already done when the configuration file sets a value twice.
The review ran the renderer on the sample set 269 and on a copy of last month's production
input (8 files, 776 MB in total). The effect was seen in 17 of 61 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 109: time zones

- **reviewer**: Fatima
- **status**: resolved

While reviewing the renderer, Fatima found that it keeps a file open longer than needed when the input holds a blank line at the end.
The review ran the renderer on the sample set 492 and on a copy of last month's production
input (43 files, 465 MB in total). The effect was seen in 34 of 67 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 110: retries

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it ignores the configured limit when the input holds a blank line at the end.
The review ran the renderer on the sample set 567 and on a copy of last month's production
input (66 files, 702 MB in total). The effect was seen in 29 of 59 runs.

Fixed by reporting the first failing record with its line number.

## Observation 111: start-up time

- **reviewer**: Chen
- **status**: resolved

While reviewing the renderer, Chen found that it keeps a file open longer than needed when the configuration file sets a value twice.
The review ran the renderer on the sample set 916 and on a copy of last month's production
input (74 files, 869 MB in total). The effect was seen in 9 of 45 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 112: large files

- **reviewer**: Ben
- **status**: resolved

While reviewing the renderer, Ben found that it returns a confusing message when a record is longer than 64 KiB.
The review ran the renderer on the sample set 602 and on a copy of last month's production
input (31 files, 706 MB in total). The effect was seen in 30 of 59 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 113: Unicode text

- **reviewer**: Dana
- **status**: open

While reviewing the renderer, Dana found that it repeats work that it has already done when the configuration file sets a value twice.
The review ran the renderer on the sample set 949 and on a copy of last month's production
input (16 files, 857 MB in total). The effect was seen in 32 of 75 runs.

No fix has been agreed yet; the owner still needs to choose an approach.

## Observation 114: logging

- **reviewer**: Ada
- **status**: resolved

While reviewing the renderer, Ada found that it repeats work that it has already done when the disk is almost full.
The review ran the renderer on the sample set 789 and on a copy of last month's production
input (14 files, 820 MB in total). The effect was seen in 24 of 59 runs.

Fixed by reporting the first failing record with its line number.

## Observation 115: the documentation

- **reviewer**: Ada
- **status**: resolved

While reviewing the renderer, Ada found that it returns a confusing message when the network drops for a few seconds.
The review ran the renderer on the sample set 710 and on a copy of last month's production
input (16 files, 254 MB in total). The effect was seen in 8 of 41 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 116: memory use

- **reviewer**: Eli
- **status**: resolved

While reviewing the renderer, Eli found that it keeps a file open longer than needed when the input holds a blank line at the end.
The review ran the renderer on the sample set 675 and on a copy of last month's production
input (88 files, 443 MB in total). The effect was seen in 16 of 78 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 117: network timeouts

- **reviewer**: Hana
- **status**: resolved

While reviewing the renderer, Hana found that it takes noticeably longer than expected when a record is longer than 64 KiB.
The review ran the renderer on the sample set 630 and on a copy of last month's production
input (37 files, 269 MB in total). The effect was seen in 32 of 59 runs.

Not a defect: the behavior matches the documented contract, and the documentation now says so more plainly.

## Observation 118: empty input

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it reports the wrong line number when the configuration file sets a value twice.
The review ran the renderer on the sample set 158 and on a copy of last month's production
input (11 files, 428 MB in total). The effect was seen in 27 of 73 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 119: memory use

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it ignores the configured limit when the configuration file sets a value twice.
The review ran the renderer on the sample set 342 and on a copy of last month's production
input (32 files, 321 MB in total). The effect was seen in 39 of 63 runs.

Fixed by reporting the first failing record with its line number.

## Observation 120: time zones

- **reviewer**: Ben
- **status**: resolved

While reviewing the renderer, Ben found that it writes a warning to the log when the network drops for a few seconds.
The review ran the renderer on the sample set 549 and on a copy of last month's production
input (90 files, 15 MB in total). The effect was seen in 29 of 63 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 121: start-up time

- **reviewer**: Hana
- **status**: resolved

While reviewing the renderer, Hana found that it keeps a file open longer than needed when the disk is almost full.
The review ran the renderer on the sample set 181 and on a copy of last month's production
input (38 files, 643 MB in total). The effect was seen in 33 of 56 runs.

Fixed by reusing the earlier result; the timing test shows the gain.

## Observation 122: configuration loading

- **reviewer**: Ben
- **status**: resolved

While reviewing the renderer, Ben found that it allocates a new buffer for every record when the configuration file sets a value twice.
The review ran the renderer on the sample set 626 and on a copy of last month's production
input (84 files, 473 MB in total). The effect was seen in 2 of 63 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 123: configuration loading

- **reviewer**: Chen
- **status**: resolved

While reviewing the renderer, Chen found that it returns a confusing message when the locale is not English.
The review ran the renderer on the sample set 636 and on a copy of last month's production
input (86 files, 579 MB in total). The effect was seen in 4 of 46 runs.

Fixed by closing the file in a finally block; verified with the leak checker.

## Observation 124: large files

- **reviewer**: Eli
- **status**: resolved

While reviewing the renderer, Eli found that it keeps a file open longer than needed when the user cancels halfway through.
The review ran the renderer on the sample set 757 and on a copy of last month's production
input (90 files, 700 MB in total). The effect was seen in 39 of 63 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 125: retries

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it keeps a file open longer than needed when two runs start within the same second.
The review ran the renderer on the sample set 149 and on a copy of last month's production
input (35 files, 593 MB in total). The effect was seen in 22 of 69 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 126: Unicode text

- **reviewer**: Goran
- **status**: resolved

While reviewing the renderer, Goran found that it writes a warning to the log when the input mixes Windows and Unix line endings.
The review ran the renderer on the sample set 582 and on a copy of last month's production
input (24 files, 270 MB in total). The effect was seen in 14 of 64 runs.

Fixed by reporting the first failing record with its line number.

## Observation 127: file permissions

- **reviewer**: Ada
- **status**: resolved

While reviewing the renderer, Ada found that it writes a warning to the log when the input holds a blank line at the end.
The review ran the renderer on the sample set 710 and on a copy of last month's production
input (59 files, 721 MB in total). The effect was seen in 13 of 68 runs.

Fixed by reporting the first failing record with its line number.

## Observation 128: the output format

- **reviewer**: Dana
- **status**: resolved

While reviewing the renderer, Dana found that it keeps a file open longer than needed when the input holds a blank line at the end.
The review ran the renderer on the sample set 971 and on a copy of last month's production
input (16 files, 160 MB in total). The effect was seen in 17 of 63 runs.

Fixed by checking the value before use; a regression test now covers it.

## Observation 129: Unicode text

- **reviewer**: Chen
- **status**: resolved

While reviewing the renderer, Chen found that it reports the wrong line number when the locale is not English.
The review ran the renderer on the sample set 380 and on a copy of last month's production
input (6 files, 291 MB in total). The effect was seen in 27 of 59 runs.

Fixed upstream in the library; the dependency was updated and the test passes.

## Observation 130: start-up time

- **reviewer**: Eli
- **status**: resolved

While reviewing the renderer, Eli found that it writes a warning to the log when the input mixes Windows and Unix line endings.
The review ran the renderer on the sample set 112 and on a copy of last month's production
input (89 files, 865 MB in total). The effect was seen in 35 of 78 runs.

Fixed by reusing the earlier result; the timing test shows the gain.
