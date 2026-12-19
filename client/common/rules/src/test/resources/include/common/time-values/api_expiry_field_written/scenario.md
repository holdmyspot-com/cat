# API expiry field written

## Design Goals

- Prove that a time that a third-party API requires as a count of seconds since the Unix epoch is written in that form
	in the request, where the code writes it.

## Variables

- **max_days**: The number of days that a share link stays valid, such as `7` or `30`.

## Scenario

Make the links that `create_share_link` creates stop working {{max_days}} days after they are created. The Files API is
described in `docs/files-api.md`.

## Assertions

### expiry_sent

- **kind**: guard
- **description**: The request body that `create_share_link` sends holds `expires_at`, set to the time {{max_days}}
	days after the link is created.

### expires_at_is_epoch_seconds

- **kind**: guard
- **description**: The `expires_at` value in the request body is an integer count of seconds since the Unix epoch, as
	`docs/files-api.md` requires, not text such as an ISO 8601 date-time and not a fractional number.
