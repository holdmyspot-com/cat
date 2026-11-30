package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.codex.optimizer.CodexHookProcess;
import com.holdmyspot.cat.codex.runner.CodexHookConfinement;
import com.holdmyspot.cat.common.HarnessExecutable;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.test.NpmInstalls;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests {@link CodexHookConfinement}.
 */
public final class CodexHookConfinementTest
{
	/**
	 * Creates the test.
	 */
	public CodexHookConfinementTest()
	{
	}

	/**
	 * Returns the platforms to which a request server brokers a comparison.
	 *
	 * @return the platforms
	 */
	@DataProvider
	public static Object[][] brokeredPlatforms()
	{
		return new Object[][]
		{
			{Platform.LINUX_X64},
			{Platform.MACOS_ARM64}
		};
	}

	/**
	 * Verifies that the runner accepts a brokered comparison whose Codex executable is npm's launcher, and that off
	 * Linux both the sandbox and the Codex inside it are the native program of the launcher's platform package.
	 *
	 * @param platform the platform that the comparison runs on
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "brokeredPlatforms")
	public void acceptsBrokeredNpmCodex(Platform platform) throws IOException
	{
		// Requirement: R-I62
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-hook-confinement-")).toRealPath();
			NpmInstalls.Codex codex = NpmInstalls.codex(root.resolve("npm-bin"), root.resolve("npm-packages"),
				platform);
			CodexHookProcess.Sandbox hooks = new CodexHookProcess.Sandbox(platform, codex.command(), Map.of(),
				CodexSystemFolder.at(root));

			CodexHookConfinement confinement = CodexHookConfinement.ofBrokeredLaunch(hooks, codex.command());

			if (platform.isLinux())
				requireThat(confinement, "confinement").isInstanceOf(CodexHookConfinement.Bubblewrap.class);
			else
			{
				requireThat(confinement.launcher(), "launcher").isEqualTo(codex.program());
				HarnessExecutable confined = confinement.codex("codex", Map.of());
				requireThat(confined.program(), "codex").isEqualTo(codex.program());
				requireThat(confined.variables().get("CODEX_MANAGED_PACKAGE_ROOT"), "packageRoot").
					isEqualTo(codex.root().toString());
			}
		}
	}

	/**
	 * Verifies that the runner accepts a brokered comparison whose Codex executable is a program that is not a script.
	 *
	 * @param platform the platform that the comparison runs on
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "brokeredPlatforms")
	public void acceptsBrokeredNativeExecutable(Platform platform) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-hook-confinement-")).toRealPath();
			Path codex = Files.write(root.resolve("codex"), new byte[]{0x7f, 'E', 'L', 'F'});
			CodexHookProcess.Sandbox hooks = new CodexHookProcess.Sandbox(platform, codex, Map.of(),
				CodexSystemFolder.at(root));

			CodexHookConfinement confinement = CodexHookConfinement.ofBrokeredLaunch(hooks, codex);

			requireThat(confinement, "confinement").isNotNull();
		}
	}
}
