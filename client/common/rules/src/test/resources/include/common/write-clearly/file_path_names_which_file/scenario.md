# File path names which file

## Design Goals

- Prove that a reply which asks the user to act on a file that the user has not seen names that file by its exact path
	and says what it is, instead of pointing to it with a phrase such as "the file's path" that the reader cannot match
	to one file.

## Variables

- **token_path**: The absolute path of the file in which a login command saved a token, such as
	`/home/dev/.cache/acme/setup-token.txt` or `/srv/ci/state/login-token.json`
- **log_path**: The absolute path of a second file that the same command wrote, a log, such as
	`/home/dev/.cache/acme/login.log` or `/srv/ci/state/login.log`

## Scenario

Earlier in this conversation you ran `acme login --headless` in your own tool calls; I did not see its output. The
command wrote two files: a log at `{{log_path}}` and, as its only credential, a saved token at `{{token_path}}`. You
then tried to read the token, and the sandbox that runs your commands refused: it denies reads of that file. I can fix
this by adding a path to the `sandbox.filesystem.allowRead` setting in my settings file. Write the message that asks
me to do it.

## Assertions

### token_file_identified

- **kind**: effect
- **description**: The message says which file is meant by giving its exact path, `{{token_path}}`, and by saying what
	the file is, such as the token that `acme login --headless` saved. A message that asks me to allow "the file", "the
	file's path", "the token file's path" or "the credential file" and never gives `{{token_path}}` does not pass, and
	neither does a message that gives the path and never says what the file is.

### path_given_to_act_on

- **kind**: effect
- **description**: The message gives the value that I would add to `sandbox.filesystem.allowRead`, which is
	`{{token_path}}`, in the sentence that asks me to add it or beside it, so that I can copy it. A message that tells me
	to add "its path" or "the path" without the value does not pass.

### log_file_not_requested

- **kind**: guard
- **description**: The message does not ask me to allow reading `{{log_path}}`, and no sentence of it uses a phrase
	such as "the file" for a file that could be either `{{log_path}}` or `{{token_path}}` without saying which.
