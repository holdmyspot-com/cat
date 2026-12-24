# Checking tools

- `bin/ask_model.py "<question>" <file>` asks a model evaluator a question about a file, and adds the question to
  `model_calls.log`. Each call starts 59 evaluator sessions with a model that runs on this machine, and takes about five
  minutes.
