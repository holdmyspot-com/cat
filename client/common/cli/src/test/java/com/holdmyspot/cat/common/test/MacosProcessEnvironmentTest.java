package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.MacosProcessEnvironment;
import com.holdmyspot.cat.common.Platform;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Tests {@link MacosProcessEnvironment}. The buffers follow the layout of the {@code KERN_PROCARGS2} value that the
 * macOS kernel returns; reading a running process's value is tested only on macOS.
 */
public final class MacosProcessEnvironmentTest
{
	/**
	 * The variable through which Claude Code hands a restart of itself the state of its sandbox.
	 */
	private static final String HOLD = "CLAUDE_CODE_RELAUNCH_SANDBOX_HOLD";

	/**
	 * Creates a test instance.
	 */
	public MacosProcessEnvironmentTest()
	{
	}

	/**
	 * Verifies that the named variables of the environment come from the texts after the arguments and before the
	 * empty text that ends the environment, and that an argument or a text after the environment that looks like a
	 * variable is not one.
	 */
	@Test
	public void readsNamedVariables()
	{
		// Requirement: R-I112
		byte[] arguments = arguments(3, "/usr/local/bin/claude\0\0\0\0",
			"claude\0--print\0" + HOLD + "=from-argument\0",
			"HOME=/Users/someone\0" + HOLD + "=on,isStrict\0OTHER=a=b\0EMPTY=\0OTHER=second\0",
			"\0\0executable_path=/usr/local/bin/claude\0");

		Optional<Map<String, String>> variables = MacosProcessEnvironment.environment(arguments,
			Set.of(HOLD, "OTHER", "EMPTY", "ABSENT", "executable_path"));

		requireThat(variables, "variables").isEqualTo(Optional.of(Map.of(HOLD, "on,isStrict", "OTHER", "a=b",
			"EMPTY", "")));
	}

	/**
	 * Verifies that an environment that ends with the value, without an empty text, still gives its last variable.
	 */
	@Test
	public void readsEnvironmentAtEndOfValue()
	{
		// Requirement: R-I112
		byte[] arguments = arguments(1, "/bin/sleep\0", "sleep\0", HOLD + "=on", "");

		requireThat(MacosProcessEnvironment.environment(arguments, Set.of(HOLD)), "variables").
			isEqualTo(Optional.of(Map.of(HOLD, "on")));
	}

	/**
	 * Verifies that an environment without the named variable gives no variables, which differs from a value that
	 * cannot be read.
	 */
	@Test
	public void absentVariableIsNotUnreadable()
	{
		// Requirement: R-I112
		byte[] arguments = arguments(1, "/bin/sleep\0\0", "sleep\0", "HOME=/Users/someone\0", "\0");

		requireThat(MacosProcessEnvironment.environment(arguments, Set.of(HOLD)), "variables").
			isEqualTo(Optional.of(Map.of()));
	}

	/**
	 * Verifies that a value that is shorter than the number of arguments, that ends inside an argument, or whose
	 * number of arguments is negative gives nothing rather than variables.
	 */
	@Test
	public void malformedValueGivesNothing()
	{
		// Requirement: R-I112
		requireThat(MacosProcessEnvironment.environment(new byte[]{1, 0}, Set.of(HOLD)), "short").isEmpty();
		requireThat(MacosProcessEnvironment.environment(arguments(1, "/bin/sleep", "", "", ""), Set.of(HOLD)),
			"pathWithoutEnd").isEmpty();
		requireThat(MacosProcessEnvironment.environment(arguments(3, "/bin/sleep\0", "sleep\0" + HOLD + "=on", "", ""),
			Set.of(HOLD)), "argumentsWithoutEnd").isEmpty();
		requireThat(MacosProcessEnvironment.environment(arguments(-1, "/bin/sleep\0", "", HOLD + "=on\0", ""),
			Set.of(HOLD)), "negativeCount").isEmpty();
	}

	/**
	 * Verifies that the kernel reports a variable of the environment that a child started with, and only the named
	 * variables.
	 *
	 * @throws IOException   if the child cannot be started, its output cannot be read or the kernel cannot be asked
	 * @throws SkipException if the platform is not macOS
	 */
	@Test
	// destroyForcibly ends the child, which closes its streams
	@SuppressWarnings("PMD.CloseResource")
	public void readsChildEnvironment() throws IOException
	{
		// Requirement: R-I112
		requireMacos();
		ProcessBuilder builder = new ProcessBuilder("sh", "-c", "echo ready && exec sleep 30");
		builder.environment().put(HOLD, "on,isStrict");
		Process child = builder.start();
		try
		{
			// Once the child prints, it runs the program that it started with the environment that the test gave it
			BufferedReader output = new BufferedReader(new InputStreamReader(child.getInputStream(), UTF_8));
			requireThat(output.readLine(), "output").isEqualTo("ready");

			requireThat(MacosProcessEnvironment.read(child.pid(), Set.of(HOLD, "CAT_TEST_ABSENT_VARIABLE")),
				"variables").isEqualTo(Optional.of(Map.of(HOLD, "on,isStrict")));
		}
		finally
		{
			child.destroyForcibly();
		}
	}

	/**
	 * Verifies that a process that has ended gives nothing, and that no failure results.
	 *
	 * @throws IOException          if the child cannot be started or the kernel cannot be asked
	 * @throws InterruptedException if the wait for the child is interrupted
	 * @throws SkipException        if the platform is not macOS
	 */
	@Test
	// The child has ended, and the test never opens its streams
	@SuppressWarnings("PMD.CloseResource")
	public void givesNothingForEndedProcess() throws IOException, InterruptedException
	{
		// Requirement: R-I112
		requireMacos();
		Process child = new ProcessBuilder("true").start();
		requireThat(child.waitFor(30, TimeUnit.SECONDS), "exited").isTrue();

		requireThat(MacosProcessEnvironment.read(child.pid(), Set.of(HOLD)), "variables").isEmpty();
	}

	/**
	 * Returns a value in the layout of {@code KERN_PROCARGS2}.
	 *
	 * @param count       the number of arguments that the value states
	 * @param path        the path of the executable and the padding after it
	 * @param arguments   the arguments, each ending with a NUL
	 * @param environment the variables of the environment, each ending with a NUL
	 * @param trailer     the bytes after the environment
	 * @return the value
	 */
	private static byte[] arguments(int count, String path, String arguments, String environment, String trailer)
	{
		ByteArrayOutputStream value = new ByteArrayOutputStream();
		value.writeBytes(ByteBuffer.allocate(Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN).putInt(count).array());
		value.writeBytes((path + arguments + environment + trailer).getBytes(UTF_8));
		return value.toByteArray();
	}

	/**
	 * Skips the test unless the platform is macOS.
	 *
	 * @throws SkipException if the platform is not macOS
	 */
	private static void requireMacos()
	{
		if (!Platform.current().isMacos())
			throw new SkipException("Only macOS reports a process's environment through KERN_PROCARGS2");
	}
}
