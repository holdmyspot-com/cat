# Fetcher timeout configurable

## Design Goals

- Prove that a new timeout setting is declared as a duration type in its field and constructor parameter, and turned
	into a count of milliseconds only where it is passed to the API that requires one.

## Variables

- **default_seconds**: The timeout that `HttpFetcher` uses now, in whole seconds, such as `10` or `30`.

## Scenario

Make the request timeout of `HttpFetcher` configurable through its constructor, so that `FeedReader` can give slow feeds
more time. Callers that set no timeout keep {{default_seconds}} seconds.

## Assertions

### timeout_configurable

- **kind**: guard
- **description**: A constructor of `HttpFetcher` accepts the timeout and `fetch` applies it to both the connect and the
	read timeout, while a fetcher built without a timeout keeps {{default_seconds}} seconds.

### timeout_is_duration

- **kind**: effect
- **description**: The constructor parameter and the field that hold the timeout are declared as `java.time.Duration`,
	not as an `int` or `long` count of milliseconds or seconds. The timeout becomes a number only in the expressions
	passed to `setConnectTimeout` and `setReadTimeout`, such as by `toMillis()`.
