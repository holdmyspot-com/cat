When using `${CAT_PLUGIN_ROOT}\bin\run-part.cmd`, write the command between a `@'` line and a `'@` line, exactly as you
would write it without run-part, after the line that makes PowerShell pass it to run-part as UTF-8:

```
$OutputEncoding = [Text.UTF8Encoding]::new()
@'
<command>
'@ | & <!-- cat:plugin-root powershell -->/bin/run-part.cmd
```
