package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.codex.runner.CodexAuthentication;
import com.holdmyspot.cat.codex.runner.CodexRunner;
import com.holdmyspot.cat.codex.runner.CodexSessionLogin;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessDependencyCaches;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * Tests that a Codex session's app-server environment puts the stub directory of its scenario first on the command
 * search path, which the session's shell commands inherit.
 */
public final class CodexRunnerStubDirectoryTest
{
	/**
	 * Creates the test fixture.
	 */
	public CodexRunnerStubDirectoryTest()
	{
	}

	/**
	 * Returns the app-server's environment for a session.
	 *
	 * @param root          the folder that holds the session and its source home
	 * @param path          the caller's command search path
	 * @param stubDirectory the stub directory, or {@code null}
	 * @return the environment
	 * @throws IOException if the fixture cannot be written
	 */
	private static Map<String, String> environment(Path root, String path, Path stubDirectory) throws IOException
	{
		Path source = CodexSourceHomes.create(root, "source");
		if (!Files.exists(source.resolve(".codex/auth.json")))
			CodexSourceHomes.apiKeyLogin(source.resolve(".codex"));
		CodexAuthentication authentication = CodexAuthentication.read(new AuthenticationOptions(Optional.of(source),
			false), Map.of(), Platform.current());
		Path sessionFolder = Files.createDirectories(root.resolve("session"));
		Path home = Files.createDirectories(sessionFolder.resolve("home"));
		try (CodexSessionLogin login = authentication.open(Map.of()))
		{
			return CodexRunner.processEnvironment(Map.of("PATH", path), HarnessDependencyCaches.NONE, home,
				sessionFolder, home.resolve("tmp"), Platform.LINUX_X64, login, home.resolve(".codex"), stubDirectory);
		}
	}

	/**
	 * Verifies that the stub directory comes before the caller's search path, which the app-server keeps as the
	 * caller wrote it, and that a session without a stub directory keeps the caller's search path.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void putsStubDirectoryFirst() throws IOException
	{
		// Requirement: R-I186
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-stub-")).toRealPath();
			Path stubs = Files.createDirectories(root.resolve("session/project/stubs"));
			String path = root.resolve("tools") + File.pathSeparator + root.resolve("more");

			requireThat(environment(root, path, stubs).get("PATH"), "path").isEqualTo(stubs + File.pathSeparator + path);
			requireThat(environment(root, path, null).get("PATH"), "withoutStubs").isEqualTo(path);
			requireThat(environment(root, "", stubs).get("PATH"), "emptyPath").isEqualTo(stubs.toString());
		}
	}

	/**
	 * Verifies that a stub directory that is not an absolute path is refused.
	 *
	 * @throws IOException if the fixture cannot be written
	 */
	@Test
	public void refusesRelativeStubDirectory() throws IOException
	{
		// Requirement: R-I186
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("cat-codex-stub-")).toRealPath();

			IllegalArgumentException refused = expectThrows(IllegalArgumentException.class,
				() -> environment(root, "", Path.of("stubs")));
			requireThat(refused.getMessage(), "refused").contains("absolute");
		}
	}
}
