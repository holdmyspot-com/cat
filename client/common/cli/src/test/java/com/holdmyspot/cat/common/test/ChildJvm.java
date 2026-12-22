package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds the commands of the JVMs that tests start to run a class of a named module. The class runs on the module path
 * of the test JVM, so the JVM grants and refuses native access as a CAT launcher does: only
 * {@code com.holdmyspot.cat.common.cli} has it.
 */
public final class ChildJvm
{
	/**
	 * Prevents instantiation.
	 */
	private ChildJvm()
	{
	}

	/**
	 * Returns the command that runs a program in a new JVM.
	 *
	 * @param options   the JVM options besides those of every test-started JVM
	 * @param program   the class whose {@code main} method the JVM runs, which belongs to a named module
	 * @param arguments the arguments of {@code main}
	 * @return the command, whose program is the Java program of the running runtime by its absolute path
	 * @throws NullPointerException  if any of the arguments are null
	 * @throws IllegalStateException if the running JVM has no module path
	 */
	public static List<String> command(List<String> options, Class<?> program, String... arguments)
	{
		requireThat(options, "options").isNotNull();
		requireThat(program, "program").isNotNull();
		requireThat(arguments, "arguments").isNotNull();
		String modulePath = System.getProperty("jdk.module.path");
		if (modulePath == null || modulePath.isBlank())
			throw new IllegalStateException("The test JVM did not expose jdk.module.path");
		String executable = "java";
		if (Platform.current().isWindows())
			executable = "java.exe";
		// --illegal-native-access is left at its default, which only warns when another module uses native code, instead
		// of deny: Java 27 switches off its startup cache's stored module graph, and so the cache's stored objects,
		// whenever the option is given with any value (HotSpot's Arguments::internal_module_property_helper lists it as
		// unsupported by the archived module graph). That made the installer's startup about three times as long
		// (measured: median 243 ms without the option, 731 ms with deny, 709 ms with warn).
		List<String> command = new ArrayList<>(List.of(
			Path.of(System.getProperty("java.home"), "bin", executable).toString(), "-XX:+PerfDisableSharedMem",
			"--enable-native-access=com.holdmyspot.cat.common.cli"));
		command.addAll(options);
		command.addAll(List.of("--module-path", modulePath, "--module",
			program.getModule().getName() + "/" + program.getName()));
		command.addAll(List.of(arguments));
		return List.copyOf(command);
	}
}
