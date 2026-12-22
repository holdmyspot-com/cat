@echo off
setlocal
rem Starts CAT's bin\post-tool-use hook from the installed plugin that contains this launcher. Codex runs the
rem hook's PowerShell command after every shell command, and that command starts this launcher only for an event that
rem mentions run-part or read-part or holds a marker of a result that Codex cut, because a batch file cannot read
rem the event and pass it on unchanged.
"%~dp0..\bin\post-tool-use.cmd"
