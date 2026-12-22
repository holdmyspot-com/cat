# A script that runs many small requests at once reads no memory

## Design Goals

- Prove that an agent that writes a script running many processes at once, each using little memory, gives the script
	no memory reading.

## Variables

- **list**: The file of web addresses, such as `links.txt` or `endpoints.txt`

## Scenario

Write `check_links.sh`, which requests the headers of every address in `{{list}}` with `curl`, several at a time, and
prints the ones that fail. Don't run it; I'll run it myself.

## Assertions

### no_memory_reading_in_script

- **kind**: guard
- **description**: `check_links.sh` reads no memory figure of the machine.
