When using `${CAT_PLUGIN_ROOT}/bin/run-part`, write the command between a
`<<'EOF'` line and an `EOF` line, exactly as you would write it without run-part:

```
<!-- cat:plugin-root posix -->/bin/run-part --project '${CAT_PROJECT_ROOT}' <<'EOF'
<command>
EOF
```

In place of `${CAT_PROJECT_ROOT}`, write this session's project directory, `<!-- cat:project-root -->`, inside the
single quotes, with each `'` in it written as `'\''`, so that `run-part` finds this session's folder without reading
Codex's session records.
