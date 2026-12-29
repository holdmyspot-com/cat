---
paths:
  - "client/common/distribution/src/main/java/**/PluginLaunchers.java"
  - "client/common/distribution/src/main/java/**/DistributionMain.java"
  - "client/common/distribution/src/main/java/**/PluginArtifactBuilder.java"
  - "client/common/distribution/src/main/java/**/InstallerLaunchers.java"
  - "client/common/distribution/src/main/java/**/LauncherTemplates.java"
  - "client/common/distribution/src/main/resources/com/holdmyspot/cat/distribution/bundle/*"
  - "client/**/src/main/resources/hooks/*.sh"
  - "client/**/src/main/resources/hooks/*.cmd"
  - "client/codex/plugin/src/main/resources/bin/run-part-overrides/*"
  - "client/**/*.bats"
---
# Jlink Launchers

## Design Goals

- Let every program that a generated jlink launcher starts name any file, whatever the caller's locale.
- Give every program the same view of the file system as its caller, so files it writes for a later call or reads on the
	caller's behalf are where the caller expects them.
- Give every program the environment, working directory, arguments, standard streams and exit status that its caller
	gave the launcher, so a script runs the program as it would run the command itself.
- Test the launcher template that all jlink launchers share once, rather than once for each program or harness, against
	a stub in place of Java, so that no test needs a build or a Java runtime.
- Start every program on Windows with the same JVM options and the same arguments as on Linux and macOS.
- Let a user who lists processes see which program each one runs.

## Guidance

Every jlink launcher runs Java in a UTF-8 `LC_CTYPE`, because Java names files and decodes its arguments in the
character set of `LC_CTYPE`, and the C locale cannot name a file whose name is not ASCII. Generate this in the template
that `PluginLaunchers` fills in for every launcher, not in one launcher or program. When the caller's `LC_CTYPE` is
already UTF-8, the launcher keeps the caller's locale. Otherwise it saves the caller's `LC_ALL` and `LC_CTYPE` in
`CAT_CALLER_LC_ALL` and `CAT_CALLER_LC_CTYPE`, unsets `LC_ALL` and sets `LC_CTYPE=C.UTF-8`.

The launcher templates are text files in
`client/common/distribution/src/main/resources/com/holdmyspot/cat/distribution/bundle/`: `launcher.sh.template` and
`launcher.cmd.template` for a plugin's programs, and `installer.sh.template` and `installer.ps1.template` for its
installer. The values that the templates share, such as the JVM options, the startup cache's path and the exit status of
an unusable runtime, are lines of `launcher-values.txt` in the same folder, which is their only source.
`PluginLaunchers` and `InstallerLaunchers` fill in the templates' `@NAME@` tokens through `LauncherTemplates`, and the
Bats helpers in `launcher-helpers.bash` fill in the same files with the same values, so change a launcher in its
template, a shared value in `launcher-values.txt`, and copy neither into a test.

When changing how the launcher template saves or sets the caller's locale, or how a program receives its arguments on
Windows, lazy load `${CAT_PROJECT_ROOT}/.cat/rules/include/jlink-launchers/programs.md`.

A launcher keeps its own working values out of the program's environment and out of its caller's. For the general
guidance, lazy load `${CAT_PLUGIN_ROOT}/rules/include/common/launcher-environment.md`. This project's launchers name
their internal variables `cat_launcher_*` and never export them; the prefix is reserved for the launcher, and the POSIX
hook scripts and the Codex `run-part-overrides/rg` shim follow it; the batch hook launchers keep their variables in a
`setlocal` scope instead. The POSIX launchers discard `JAVA_TOOL_OPTIONS`, `JDK_JAVA_OPTIONS`, `_JAVA_OPTIONS`,
`CLASSPATH` and `JLINK_VM_OPTIONS`, so the program does not receive them. The batch launcher ends its first `setlocal`
scope on the line that starts Java and clears those variables in a second scope for the program alone, so a batch caller
keeps its variables. `jlink-launchers.bats` and `installer-launcher.bats` run launchers generated from the templates,
with the names that the templates used before the prefix, such as `bin` and `java`, exported, and check that the stub in
place of Java receives the caller's values; `codex-plugin-launchers-windows.bats` checks the same of a batch launcher,
and that a batch caller keeps its own values after the launcher returns.

Every jlink launcher runs Java directly, sharing the caller's file system, including `/tmp`. Do not start Java through
Bubblewrap or another sandbox: inside a sandboxed agent session, such as Claude Code's, Bubblewrap cannot create another
namespace, so the launcher would fail. HotSpot shares a JVM's performance data through the file
`/tmp/hsperfdata_<user>/<pid>`, and JVMs in separate PID namespaces that share `/tmp` can have the same PID and would
write the same file, so the launchers' JVM options include `-XX:+PerfDisableSharedMem`, which keeps that data inside the
process. Do not hide part of the file system from a launcher or give one launcher a different template.

A launcher's program downloads a release of this project through the proxy that `HTTPS_PROXY` names, and a proxy that
asks for a Basic login names it in the proxy URL. The JDK refuses to send a Basic login when it opens an HTTPS tunnel
through a proxy unless the property `jdk.http.auth.tunneling.disabledSchemes` is empty, and without the login such a
proxy answers 407, so the launchers' JVM options include `-Djdk.http.auth.tunneling.disabledSchemes=`, which clears the
property. Do not remove it from the options or add `Basic` back to it. The download sends the login only to the proxy
whose URL holds it.

One Bats file, `jlink-launchers.bats`, verifies the POSIX launcher template for all launchers, and
`codex-plugin-launchers-windows.bats` verifies the batch template on Windows. Both generate the launcher from its
template and run it against a stub in place of Java that records its arguments, environment and standard input and gives
the exit status and output that a test sets. Java's own behavior, such as how it uses the startup cache, is not tested
there. Do not add a Bats test for a launcher or a harness merely to show that its launcher starts its program, runs from
a path with spaces, or works in another locale; extend those tests instead when a template changes. Test a program's own
behavior, such as its arguments, output and exit status, with Java tests that call it directly.

## Argument File

A plugin's program launcher passes Java the options that every run shares through the argument file `bin/launcher.args`,
so that a process listing shows Java, that file, the program and its arguments. `PluginLaunchers` fills in
`bin/launcher.args.template` from `launcher-values.txt`, and `LauncherArgumentFile.write` writes the file from that
template for the folder that holds it. Whatever places a plugin directory that is to run must call it once the folder,
its runtime and any startup cache are in place, before anything runs from the folder: an installation does so through
`StartupCacheTrainer`, and a runner does so for each copy of a plugin that it installs for a nested session. The file
holds absolute paths, because Java expands no variable in it and resolves a relative path against the current folder, so
its first line names the `bin` folder that it was written for. A launcher uses the file only when that line names the
launcher's own `bin` folder, and otherwise passes Java every option itself. Leave the file out of whatever moves a
plugin's files to another folder or identifies the packaged files, such as a release archive or a copy of a plugin
directory. Because no packaged identity covers the file and Java takes options such as `-javaagent` from it, keep the file covered
by whatever already stops a sandboxed session from changing a plugin's launchers, runtime and jars: checks and write
denials that cover the whole plugin folder or every file in it. `RunnerRuntimeManifest`'s verification, which
`fingerprint` and `packagedFingerprint` run, rejects a file that a launcher could use unless it is the one that
`LauncherArgumentFile.write` writes, but no production code calls those methods today, so do not rely on that
verification as a protection. When a launcher starts to accept more first lines, widen what that verification treats as
usable. Keep an option that differs between runs, such as
`-Djava.io.tmpdir`, on the command line before the file, and keep the program and its arguments at the end.
`LauncherArgumentFile` documents how the file's paths are escaped, for which folders no file is written and which files
verification rejects.

## Launchers That Agents Run

A plugin's `bin/` folder holds the launchers that agents run, such as `plugin-info`, `get-history` and `run-part`,
beside the `runtime` folder, and no launcher reads a runtime binding. The POSIX launcher runs the Java in `bin/runtime`
of the plugin that holds it, however the launcher is reached, including through a symbolic link. A batch launcher runs
the Java in the `bin\runtime` that lies beside the path it was run by, because `%~dp0` does not resolve symbolic links.
Do not put a symbolic link or
a forwarding script in `bin/` instead of a launcher: Codex drops symbolic links when it installs a plugin, and a
forwarding script adds a second launcher to keep in step. A batch launcher takes the extension `.cmd`, the name under
which this project's Windows rules tell agents to run it.

## Windows Launchers

On Windows, `PluginLaunchers` writes the batch launcher `client/bin/<name>.bat` beside the POSIX launcher
`client/bin/<name>`. `cmd.exe` and PowerShell run the batch launcher, and Git Bash, which Claude Code runs hooks in,
runs the POSIX launcher, so both must work there. Each batch launcher has the JVM options of the POSIX launchers, and
quotes every assignment of a folder, as in `set "CLIENT=%%~fI"`, because an unquoted `&` in a folder name, such as a
user's name, ends the command there. Keep both launchers' JVM options in one constant.

On Windows, the Codex plugin holds only the batch launchers. Codex runs commands in PowerShell, and this project's
rules name a launcher by its absolute path without an extension; PowerShell resolves that path to the POSIX launcher
whenever it exists, cannot run it, and hands it to the program that Windows associates with the file.
`DistributionMain.writeCodexLaunchers` therefore writes no POSIX launchers there, and `CodexImageLaunchersTest` checks
which launchers the generated Windows plugin holds, and `codex-plugin-launchers-windows.bats` runs batch launchers
generated from the template by that path from PowerShell. The Claude plugin keeps both launchers.

The JVM options include `-Dstdout.encoding=UTF-8` and `-Dstderr.encoding=UTF-8`, so a program writes UTF-8 whatever
the console's code page. They also include `--enable-native-access` for the module that holds `CommandLineArguments`.
Leave `--illegal-native-access` at its default, which warns about native access by any other module: with any value,
`deny` included, Java 27 switches off the startup cache's stored module graph and objects, which slows startup.
