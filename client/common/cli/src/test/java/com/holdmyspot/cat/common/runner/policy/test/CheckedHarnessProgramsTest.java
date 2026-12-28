package com.holdmyspot.cat.common.runner.policy.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.runner.policy.CheckedHarnessPrograms;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * Tests {@link CheckedHarnessPrograms}.
 */
public final class CheckedHarnessProgramsTest
{
	/**
	 * Creates the test.
	 */
	public CheckedHarnessProgramsTest()
	{
	}

	/**
	 * Verifies that a program started by a thread that was created while a choice was open receives that choice, and no
	 * choice that was closed, although the environment that it starts from passed one.
	 *
	 * @throws InterruptedException if the test is interrupted while the thread runs
	 */
	@Test
	public void passesOpenChoices() throws InterruptedException
	{
		Path first = Path.of("/harness-a").toAbsolutePath();
		Path second = Path.of("/harness-b").toAbsolutePath();
		Map<String, String> environment = new HashMap<>();
		try (CheckedHarnessPrograms.Choice _ = CheckedHarnessPrograms.use("harness-b", second))
		{
			CheckedHarnessPrograms.passTo(environment);
		}

		try (CheckedHarnessPrograms.Choice _ = CheckedHarnessPrograms.use("harness-a", first))
		{
			Thread starter = Thread.ofVirtual().start(() -> CheckedHarnessPrograms.passTo(environment));
			starter.join();
		}

		requireThat(CheckedHarnessPrograms.passed("harness-a", environment), "open").isEqualTo(Optional.of(first));
		requireThat(CheckedHarnessPrograms.passed("harness-b", environment), "closed").isEqualTo(Optional.empty());
	}

	/**
	 * Verifies that a program which takes over the choices passed to it passes them on until it closes them.
	 */
	@Test
	public void passesTakenOverChoicesOn()
	{
		Path program = Path.of("/harness-a").toAbsolutePath();
		Map<String, String> received = new HashMap<>();
		try (CheckedHarnessPrograms.Choice _ = CheckedHarnessPrograms.use("harness-a", program))
		{
			CheckedHarnessPrograms.passTo(received);
		}

		Map<String, String> whileOpen = new HashMap<>();
		try (CheckedHarnessPrograms.Choice _ = CheckedHarnessPrograms.usePassed(received))
		{
			CheckedHarnessPrograms.passTo(whileOpen);
		}
		Map<String, String> afterClosing = new HashMap<>();
		CheckedHarnessPrograms.passTo(afterClosing);

		requireThat(CheckedHarnessPrograms.passed("harness-a", whileOpen), "whileOpen").
			isEqualTo(Optional.of(program));
		requireThat(CheckedHarnessPrograms.passed("harness-a", afterClosing), "afterClosing").
			isEqualTo(Optional.empty());
	}

	/**
	 * Verifies that a passed program which is not named by an absolute path is refused, since the system would resolve
	 * it against a folder that nobody checked.
	 */
	@Test
	public void refusesRelativePassedProgram()
	{
		Map<String, String> environment = new HashMap<>();
		try (CheckedHarnessPrograms.Choice _ = CheckedHarnessPrograms.use("harness-a",
			Path.of("/harness-a").toAbsolutePath()))
		{
			CheckedHarnessPrograms.passTo(environment);
		}
		environment.replaceAll((_, _) -> "harness-a");

		expectThrows(IllegalArgumentException.class, () -> CheckedHarnessPrograms.passed("harness-a", environment));
		expectThrows(IllegalArgumentException.class, () -> CheckedHarnessPrograms.usePassed(environment));
	}
}
