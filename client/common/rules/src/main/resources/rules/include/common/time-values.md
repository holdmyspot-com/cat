# Time Values

## Design Goals

- Code holds each date, time, instant and duration in a type that carries its unit and, for an instant or date-time, its
	zone or offset, so no caller has to know which unit or zone a bare number or string uses.

## Guidance

When code holds a date, a time of day, an instant or a duration, such as in a field, parameter, return value, variable
or collection element, declare it with the platform's date-time type, such as `Instant`, `LocalDate` or `Duration` in
Java, `datetime` or `timedelta` in Python, or `time.Time` or `time.Duration` in Go, not a count of seconds or
milliseconds or a formatted string. Give an instant or a date-time its zone or offset, such as a timezone-aware
`datetime`.

Convert a number or string in an external format, such as an epoch-seconds field of a file or a request, to that type
where the code reads it, and convert it back only where the code writes it, in the form that the format defines. When no
external format defines the written form, lazy load `./user-timezone.md` for it.

Keep the value in that type until the call that requires a number. The field or variable that stores a parameter of a
date-time type has that type too; do not convert the parameter to a count when you store it.

Keep a number only where an API that you call requires or returns one, such as a monotonic counter for elapsed time,
and convert its result to a duration type before passing it on.
