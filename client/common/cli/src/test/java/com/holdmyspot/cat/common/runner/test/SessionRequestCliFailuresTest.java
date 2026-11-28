package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.SessionRequestCli;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests how {@link SessionRequestCli} reports the errors that its user causes: it prints one line and ends with the
 * status that refusals and failures have, and keeps a stack trace for an internal error.
 */
public final class SessionRequestCliFailuresTest
{
	/**
	 * Creates the test.
	 */
	public SessionRequestCliFailuresTest()
	{
	}

	/**
	 * Returns the invocations that a user gets wrong, each in a different way that the command can notice.
	 *
	 * @return for each, the options, the variables that set the command in a nested session or outside it, the status
	 *         that it ends with, and what its one-line message holds
	 */
	@DataProvider(name = "userErrors")
	public Object[][] userErrors()
	{
		return new Object[][]
			{
				{"reply with a turn that is no number", new String[]{"--reply", "folder", "--turn", "x"}, false,
					HarnessRunnerOptions.REFUSED_LAUNCH_STATUS, "--turn needs a turn number"},
				{"reply without a turn", new String[]{"--reply", "folder"}, false,
					HarnessRunnerOptions.REFUSED_LAUNCH_STATUS, "--reply requires a folder and --turn"},
				{"nested request with an unknown option", new String[]{"--bogus", "value"}, true,
					HarnessRunnerOptions.REFUSED_LAUNCH_STATUS, "Unsupported option: --bogus"},
				{"nested request without an option's value", new String[]{"--harness"}, true,
					HarnessRunnerOptions.REFUSED_LAUNCH_STATUS, "Missing value for --harness"},
				{"nested request that names no prompt", new String[]{"--harness", "harness-a", "--project", "p"}, true,
					HarnessRunnerOptions.REFUSED_LAUNCH_STATUS, "at least one --prompt"},
				{"nested await of an unsafe identifier", new String[]{"--await", "../escape"}, true,
					HarnessRunnerOptions.REFUSED_LAUNCH_STATUS, "--await"},
				{"nested request with a wait that is no number", new String[]{"--wait", "soon"}, true,
					HarnessRunnerOptions.REFUSED_LAUNCH_STATUS, "--wait"},
				{"request outside a session", new String[]{"--await", "an-identifier"}, false,
					HarnessRunnerOptions.FAILED_LAUNCH_STATUS, "Session requests are unavailable"}
			};
	}

	/**
	 * Verifies that an error that the user causes prints one line, with no stack trace, and ends with the status of a
	 * refusal when the options are wrong and the status of a failure when a file or the session cannot be used.
	 *
	 * @param description what the user got wrong
	 * @param args        the command's options
	 * @param nested      whether the command runs in a nested session
	 * @param status      the status that the command ends with
	 * @param message     what the printed line holds
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "userErrors")
	public void printsOneLineForUserErrors(String description, String[] args, boolean nested, int status,
		String message) throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "request-failure-")).toRealPath();
			Path requests = Files.createDirectories(root.resolve("requests"));
			Map<String, String> environment = Map.of("HOME", root.toString(), "USERPROFILE", root.toString());
			if (nested)
			{
				environment = Map.of("HOME", root.toString(), "USERPROFILE", root.toString(),
					SessionRequestAccess.REQUESTS_VARIABLE, requests.toString(), SessionRequestAccess.SHELL_VARIABLE,
					SessionRequestAccess.Shell.POSIX.name());
			}
			StringWriter errors = new StringWriter();

			int actual = SessionRequestCli.run(args, environment, root.resolve("plugin"),
				Yielding.waiting(), new PrintWriter(new StringWriter(), true), new PrintWriter(errors, true));

			requireThat(actual, "status").isEqualTo(status);
			requireThat(errors.toString(), "errors").contains(message).doesNotContain("\tat ").
				doesNotContain("Exception");
			requireThat(errors.toString().lines().count(), "lines").isEqualTo(1L);
		}
	}

	/**
	 * Verifies that a failure of the command itself, rather than of its user's input, still ends the command with its
	 * stack trace, so that the defect is seen.
	 */
	@Test
	public void keepsTraceForInternalErrors()
	{
		expectThrows(NullPointerException.class, () -> SessionRequestCli.run(null, Map.of(), Path.of("plugin"),
			Yielding.waiting(), new PrintWriter(new StringWriter(), true), new PrintWriter(new StringWriter(), true)));
	}
}
