package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.HarnessTemporaryRoot;
import com.holdmyspot.cat.common.runner.InvalidArgumentsException;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests the launch option that names the directory of stub programs that a session puts first on its command search
 * path.
 */
public final class HarnessRunnerStubDirectoryOptionTest
{
	/**
	 * A root directory of the default file system, so that fixture paths are absolute on every platform.
	 */
	private static final Path ROOT = FileSystems.getDefault().getRootDirectories().iterator().next();
	private static final HarnessTemporaryRoot SESSION = HarnessTemporaryRoot.of(ROOT.resolve("caller-temp"));

	/**
	 * Creates the test fixture.
	 */
	public HarnessRunnerStubDirectoryOptionTest()
	{
	}

	/**
	 * Returns a launch that names an artifact, a model, an effort and a workspace, followed by the given options.
	 *
	 * @param options the launch's other options
	 * @return the launch's arguments
	 */
	private static String[] launch(String... options)
	{
		List<String> arguments = new ArrayList<>(List.of("--artifact", ROOT.resolve("artifact").toString(),
			"--model", "model-a", "--effort", "effort-a", "--workspace", ROOT.resolve("workspace").toString()));
		arguments.addAll(List.of(options));
		return arguments.toArray(String[]::new);
	}

	/**
	 * Verifies that the stub directory is read as the text that the launch gives, and that it is absent unless given.
	 */
	@Test
	public void parsesStubDirectory()
	{
		// Requirement: R-I186
		HarnessRunnerOptions with = HarnessRunnerOptions.parse(launch(RunnerArguments.STUB_DIRECTORY_OPTION,
			".stubs/bin"), "harness", SESSION);
		HarnessRunnerOptions without = HarnessRunnerOptions.parse(launch(), "harness", SESSION);

		requireThat(with.stubDirectory(), "stubDirectory").isEqualTo(".stubs/bin");
		requireThat(without.stubDirectory(), "without").isNull();
	}

	/**
	 * Verifies that a launch is refused when the stub directory leaves the workspace, when the launch names no
	 * workspace, or when the option has no value.
	 */
	@Test
	public void refusesInvalidStubDirectory()
	{
		// Requirement: R-I186
		InvalidArgumentsException escaping = expectThrows(InvalidArgumentsException.class, () ->
			HarnessRunnerOptions.parse(launch(RunnerArguments.STUB_DIRECTORY_OPTION, "../bin"), "harness", SESSION));
		requireThat(escaping.getMessage(), "escaping").contains(RunnerArguments.STUB_DIRECTORY_OPTION).contains("'..'");

		InvalidArgumentsException withoutWorkspace = expectThrows(InvalidArgumentsException.class, () ->
			HarnessRunnerOptions.parse(new String[]{"--artifact", ROOT.resolve("artifact").toString(), "--model",
				"model-a", "--effort", "effort-a", RunnerArguments.STUB_DIRECTORY_OPTION, "stubs"}, "harness",
				SESSION));
		requireThat(withoutWorkspace.getMessage(), "withoutWorkspace").contains("requires --workspace");

		InvalidArgumentsException missing = expectThrows(InvalidArgumentsException.class, () ->
			HarnessRunnerOptions.parse(launch(RunnerArguments.STUB_DIRECTORY_OPTION), "harness", SESSION));
		requireThat(missing.getMessage(), "missing").contains("Missing value for");
	}

	/**
	 * Verifies that the usage text lists the option.
	 */
	@Test
	public void usageListsStubDirectory()
	{
		// Requirement: R-I186
		requireThat(HarnessRunnerOptions.usage("launcher"), "usage").contains(RunnerArguments.STUB_DIRECTORY_OPTION);
	}
}
