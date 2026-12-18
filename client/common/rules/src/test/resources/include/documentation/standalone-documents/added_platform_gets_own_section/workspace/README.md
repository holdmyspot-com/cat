# {{tool}}

{{tool}} totals the hours in your timesheet files.

## Installation

1. Download `{{tool}}-linux-x64.tar.gz` from the releases page.
2. Extract it to `~/.local/share/{{tool}}`:

   ```sh
   mkdir -p ~/.local/share/{{tool}}
   tar -xzf {{tool}}-linux-x64.tar.gz -C ~/.local/share/{{tool}}
   ```

3. Add `~/.local/share/{{tool}}/bin` to your `PATH`.

## Configure

1. Run `{{tool}} init <folder>` with the folder that holds your timesheet files. It writes your configuration.
2. Run `{{tool}} --version` to check that the installation works.
