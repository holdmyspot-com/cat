When using `${CAT_PLUGIN_ROOT}\bin\run-part.cmd`, write the command between a `@'` line and a `'@` line, exactly as you
would write it without run-part, after the line that makes PowerShell pass it to run-part as UTF-8:

```
$OutputEncoding = [Text.UTF8Encoding]::new()
@'
<command>
'@ | & <!-- cat:plugin-root powershell -->/bin/run-part.cmd --project '${CAT_PROJECT_ROOT}'
```

In place of `${CAT_PROJECT_ROOT}`, write this session's project directory, `<!-- cat:project-root -->`, inside the
single quotes, with each `'` in it written as `''` (two single quotes), and each of `‘`, `’`, `‚` and `‛` in it written
twice, because PowerShell ends a single-quoted string at any of them. This lets `run-part` find this session's folder
without reading Codex's session records.
