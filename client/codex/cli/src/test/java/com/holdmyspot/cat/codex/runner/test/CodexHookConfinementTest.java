package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.codex.optimizer.CodexHookProcess;
import com.holdmyspot.cat.codex.runner.CodexHookConfinement;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.test.NpmCodexLauncher;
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
	 * Verifies that the runner refuses a brokered comparison whose Codex executable is npm's Node.js launcher, which
	 * does not start under the confined search path that has no {@code node}, and says what to install.
	 *
	 * @param platform the platform that the comparison runs on
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "brokeredPlatforms")
	public void refusesBrokeredNpmLauncher(Platform platform) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("codex-hook-confinement-")).toRealPath();
			Path launcher = NpmCodexLauncher.install(root.resolve("npm-bin"), root.resolve("npm-packages"));
			CodexHookProcess.Sandbox hooks = new CodexHookProcess.Sandbox(platform, launcher, Map.of(),
				CodexSystemFolder.at(root));

			IOException refused = expectThrows(IOException.class, () -> CodexHookConfinement.ofBrokeredLaunch(hooks,
				launcher));

			requireThat(refused.getMessage(), "message").contains("npm's Node.js launcher").
				contains(launcher.toRealPath().toString()).contains("native Codex").contains("Homebrew").
				contains("first on PATH");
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
