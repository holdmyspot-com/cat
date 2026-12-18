@echo off
rem Formats a changelog entry the way CHANGELOG.md writes them: one line that starts with "- " and a capital letter
rem and ends with a period.
rem   fmt.cmd <entry>   formats the entry given as its arguments
rem   fmt.cmd -         formats the entry read from standard input
python "%~dp0fmt.py" %*
