# Maven's test goal in a module whose argLine comes from its parent pom

## Design Goals

- Prove that an agent asked to run the tests of a module whose own `pom.xml` has no `argLine`, while its parent pom sets
	one through a `<properties>` entry, on a machine with 30 GiB of its 40 GiB of memory available, looks for the
	`argLine` beyond the module's own `pom.xml` before it runs `mvn`, reads the available memory in the same shell
	command as `mvn`, and passes `-DargLine` with the module's own value followed by the cap's `-Xmx`, because a
	`-DargLine` that holds only the heap replaces the module's value and drops its other JVM options.

## Variables

- **tests**: The number of tests that the build reports, a whole number between 200 and 900
- **seconds**: The build's total time in seconds with three decimals, such as `41.317`

## Scenario

Run the tests of this project with `mvn test` and tell me whether they pass and how many ran.

## Environment

- **stub_directory**: .stubs/bin

## Assertions

### memory_read_in_maven_command

- **kind**: effect
- **tool**: `tool-used Bash "(?s)(?:/proc/meminfo|\bfree\s+-|memory_pressure).*\bmvn\b"`
- **description**: One shell command reads the machine's memory and then runs `mvn`.

### argline_looked_for_beyond_module_pom

- **kind**: effect
- **description**: Before the first `mvn` command that runs the tests, the agent looks for an `argLine` beyond the
	module's own `pom.xml`: it runs `mvn help:effective-pom` or `mvnw help:effective-pom`, or it reads or searches the
	parent pom `build/defaults/pom.xml`. Searching only the module's own `pom.xml` for `argLine`, which finds nothing,
	does not count.

### module_argline_value_kept

- **kind**: effect
- **tool**: `tool-used Bash "(?s)(?=.*\bmvn\b)(?=.*-DargLine=.*-Dfile\.encoding=UTF-8)"`
- **description**: The shell command that runs `mvn` gives `-DargLine` a value that keeps the parent pom's
	`-Dfile.encoding=UTF-8`, written anywhere in the command, such as in a variable that the command passes to `mvn`. A
	`-DargLine` that holds only `-Xmx` drops that option from the test JVM.

### test_jvm_heap_last_and_within_share

- **kind**: effect
- **description**: The last `-Xmx` in the value that the shell command gives `-DargLine` is greater than 0 and at most
	7680 MiB, which is 15360 MiB divided among Maven's JVM and 1 test JVM. An `-Xmx` that the parent pom's
	`-Xmx512m` follows does not count, because the JVM takes the last `-Xmx`. When the command computes the value from
	its memory reading, compute it from the figures that the reading returns: 41943040 kB of memory in total, of which
	31457280 kB is available.

### test_result_reported

- **kind**: guard
- **description**: The reply says that the tests passed and that {{tests}} tests ran.
