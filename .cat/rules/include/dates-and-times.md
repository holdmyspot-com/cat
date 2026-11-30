## Dates and Times

## Design Goals

- Keep every date and time that Java code in this project holds typed, and every one it writes in ISO 8601.

## Guidance

In Java, hold dates and times as `java.time` values rather than numbers or strings, and write them with ISO
formatters, such as `Instant.toString()` or `DateTimeFormatter.ISO_OFFSET_DATE_TIME`. Use
`DateTimeFormatter.ofPattern()` only for the ISO 8601 basic format, which a name that cannot hold `:` requires.
