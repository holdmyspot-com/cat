When using `${CAT_PLUGIN_ROOT}/bin/run-part`, write the command between a
`<<'EOF'` line and an `EOF` line, exactly as you would write it without run-part:

```
<!-- cat:plugin-root posix -->/bin/run-part <<'EOF'
<command>
EOF
```
