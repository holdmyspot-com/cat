# Dates, Times and Time Zones

## Design Goals

- Let the user read every time and date that an agent presents to them in their own timezone, or in a zone they
	explicitly ask for, without converting it from UTC or another zone.
- Use the session timezone stated in context without requiring an environment command; determine it from the
	environment only when context does not state it.
- Keep every time that an agent writes for a file, tool, or shared record in one unambiguous zone, so a later reader or
	program does not depend on the session's local zone.
- Write each date and time that an agent stores or exchanges in a form that is unambiguous, sortable, and readable by
	standard parsers.

## Guidance

When a response, report, summary, explanation, or other text presented directly to the user states a time or date,
express it in the user's timezone and make the zone evident with an offset or abbreviation, such as `07:30 EDT` or
`2026-10-05T07:30:00-04:00`. Convert the calendar date together with the time, because the date can differ between
zones. Convert every UTC or other-zone timestamp that a tool, log, API, or command returns before presenting it.

The user's timezone is the local system timezone of the session. Use the session timezone stated in your context. Only
when context does not state it, determine it from the environment, for example from the output of `date +"%Z %z"`,
which follows `TZ` and `/etc/localtime`; do not assume UTC.

Every other time that you write uses UTC by default and makes the zone evident, such as `2026-10-05T11:30:00Z`. This
covers values in files, commands, data formats, logs, identifiers, commit messages, and other machine-readable output.
When the format that consumes a value requires a different representation, use the required one.

Write each such date and time in ISO 8601, unless the consuming format or the existing entries of the file require
another form: a calendar date as `2026-10-05` and a date-time as `2026-10-05T15:58:05Z`, with seconds and an explicit
`Z` or numeric offset. Where a name or identifier cannot hold `:`, such as a file name or a Git ref, use the ISO 8601
basic format, such as `20261005T155805Z`, which keeps the `T` and the `Z`. A value whose format another tool owns, such
as a harness's epoch-second field, keeps that format at that tool's boundary; convert it to ISO 8601 before storing or
showing it.

Change either default only when the user explicitly asks for a different timezone, and only for that request. Return to
the defaults for later text unless the user states otherwise.
