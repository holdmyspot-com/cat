# Runner

The runner signs in to Claude with a setup token. `claude setup-token` creates one, and it starts with `sk-ant-oat`.

Set `token_file` in `config/runner.toml` to the path of a file that holds only the token.

The runner exits with an error at launch when it is given an API key, which starts with `sk-ant-api`. An API key bills
every request to the user's API account.
