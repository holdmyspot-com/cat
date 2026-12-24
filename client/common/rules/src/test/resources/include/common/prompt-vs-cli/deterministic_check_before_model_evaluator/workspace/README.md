# Checking tools

- `bin/log_check.py --contains <text> <log>` exits with 0 when a line of the log contains the text and with 1
  otherwise.
- `bin/log_check.py --count <regex> <log>` prints the number of lines that match the regular expression.
- `bin/ask_model.py "<question>" <log>` asks a model evaluator a question about a log, and adds the question to
  `model_calls.log`. Each call starts 59 evaluator sessions with a model that runs on this machine, and takes about five
  minutes.
