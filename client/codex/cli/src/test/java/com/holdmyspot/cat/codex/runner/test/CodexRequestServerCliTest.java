package com.holdmyspot.cat.codex.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.runner.CodexRequestServerCli;
import com.holdmyspot.cat.common.HarnessExecutable;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.RequestServer;
import com.holdmyspot.cat.common.runner.RequestedRunner;
import com.holdmyspot.cat.common.runner.launcher.test.FakeParentPolicySource;
import com.holdmyspot.cat.common.runner.policy.CheckedProgramFile;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import com.holdmyspot.cat.common.test.ServedSessions;
import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.testng.annotations.Test;

/**
 * Tests {@link CodexRequestServerCli}.
 */
public final class CodexRequestServerCliTest
{
	/**
	 * Creates the test.
	 */
	public CodexRequestServerCliTest()
	{
	}

	/**
	 * Verifies that the runner that the Codex request server selects for a Codex session refuses a session whose
	 * commands may change the {@code codex} program that the runner would start: the program itself, the link on the
	 * search path that leads to it, or a program of which CAT cannot tell every path that the commands may write.
	 *
	 * @throws IOException   if fixture I/O fails
	 * @throws PolicyRefusal if a session that cannot write the program is refused
	 */
	@Test
	public void refusesWritableCodexProgram() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "codex-program-")).toRealPath();
			Path bin = Files.createDirectory(root.resolve("bin"));
			Path tools = Files.createDirectory(root.resolve("tools"));
			Path work = Files.createDirectory(root.resolve("work"));
			String name = codexFileName();
			Path program = writeProgram(tools.resolve(name));
			Files.createSymbolicLink(bin.resolve(name), program);

			RequestedRunner.ProgramCheck check = CodexRequestServerCli.starter(jvm, root.resolve("plugin"),
				Map.of("PATH", bin.toString(), "PATHEXT", ".EXE"), Map.of()).select("codex").programCheck();

			check.requireTrusted(List.of(writing(work)));
			check.requireTrusted(List.of(ParentPolicy.UNSANDBOXED));
			for (ParentPolicy policy : List.of(writing(tools), writing(bin),
				writing(work).withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_MORE))))
			{
				try
				{
					check.requireTrusted(List.of(writing(work), policy));
					throw new AssertionError("Expected a refusal of " + policy);
				}
				catch (PolicyRefusal e)
				{
					requireThat(e.reason(), "reason").withContext(policy, "policy").contains(root.toString());
				}
			}
		}
	}

	/**
	 * Verifies that the runner starts the {@code codex} program that the Codex request server checked, so it does not
	 * run a {@code codex} that is created in an earlier folder of the search path after the check.
	 *
	 * @throws IOException   if fixture I/O fails
	 * @throws PolicyRefusal if the check refuses a session that cannot write the program that it found
	 */
	@Test
	public void startsCheckedCodex() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "codex-checked-")).toRealPath();
			Path earlier = Files.createDirectory(root.resolve("earlier"));
			Path bin = Files.createDirectory(root.resolve("bin"));
			Path request = Files.createDirectory(root.resolve("request"));
			String name = codexFileName();
			Path program = writeProgram(bin.resolve(name));
			Map<String, String> environment = Map.of("PATH", earlier + File.pathSeparator + bin, "PATHEXT", ".EXE");
			RequestedRunner.ProgramCheck check = CodexRequestServerCli.starter(jvm, root.resolve("plugin"), environment,
				Map.of()).select("codex").programCheck();

			Path checked = check.requireTrusted(List.of(writing(earlier))).orElse(null);
			writeProgram(earlier.resolve(name));

			List<String> arguments = CheckedProgramFile.runnerArguments(List.of(), request, checked);
			Path named = CheckedProgramFile.read(arguments.toArray(String[]::new)).orElse(null);
			String started = Objects.toString(named, "codex");
			requireThat(HarnessExecutable.find(started, Platform.current(), environment).program(), "program").
				isEqualTo(program);
		}
	}

	/**
	 * Verifies that a session with a sandbox is refused when the search path gives no absolute path of {@code codex},
	 * because the search finds no file or finds it in a relative folder: the runner would then resolve the name in a
	 * folder of its own.
	 *
	 * @throws IOException   if fixture I/O fails
	 * @throws PolicyRefusal if a session without a sandbox is refused
	 */
	@Test
	public void refusesCodexWithoutAbsolutePath() throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "codex-search-")).toRealPath();
			Path work = Files.createDirectory(root.resolve("work"));
			for (String searchPath : List.of(root.resolve("empty").toString(), "relative-folder"))
			{
				RequestedRunner.ProgramCheck check = CodexRequestServerCli.starter(jvm, root.resolve("plugin"),
					Map.of("PATH", searchPath, "PATHEXT", ".EXE"), Map.of()).select("codex").programCheck();

				check.requireTrusted(List.of(ParentPolicy.UNSANDBOXED));
				try
				{
					check.requireTrusted(List.of(writing(work)));
					throw new AssertionError("Expected a refusal with the search path " + searchPath);
				}
				catch (PolicyRefusal e)
				{
					requireThat(e.reason(), "reason").withContext(searchPath, "searchPath").contains("codex");
				}
			}
		}
	}

	/**
	 * Returns the policy of a sandbox that lets commands write one folder.
	 *
	 * @param folder the folder
	 * @return the policy
	 */
	private static ParentPolicy writing(Path folder)
	{
		return new ParentPolicy(true, List.of(folder), List.of(), List.of(), List.of(), HostAccess.NONE, false,
			List.of());
	}

	/**
	 * Returns the name of the file that the search path gives for {@code codex} on this platform.
	 *
	 * @return the file name
	 */
	private static String codexFileName()
	{
		if (Platform.current().isWindows())
			return "codex.exe";
		return "codex";
	}

	/**
	 * Writes an executable file that starts with the header of a native program.
	 *
	 * @param file the file to write
	 * @return {@code file}
	 * @throws IOException if the file cannot be written
	 */
	private static Path writeProgram(Path file) throws IOException
	{
		Files.write(file, new byte[]{0x7f, 'E', 'L', 'F', 0});
		requireThat(file.toFile().setExecutable(true), "executable").isTrue();
		return file;
	}

	/**
	 * Verifies that the Codex request server's host gives no refusal on any platform, native Windows included, where
	 * every Codex sandbox implementation counts as a sandbox.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void runsOnEveryPlatform() throws IOException
	{
		// Requirement: R-I37, R-I44
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path plugin = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "request-server-plugin-"));
			for (Platform platform : Platform.values())
			{
				requireThat(CodexRequestServerCli.host(jvm, Map.of(), plugin, platform, Thread::onSpinWait).
						refusal(), "refusal").
					withContext(platform, "platform").isEmpty();
			}
		}
	}

	/**
	 * Verifies that the Codex request server does not start when the session's commands may write the
	 * {@code git} that its {@code PATH} names: it names that file, says that the session requests no child sessions,
	 * and creates no session directory.
	 *
	 * @throws IOException if fixture I/O fails or the server fails
	 */
	@Test(timeOut = 60_000)
	public void refusesToServeWithWritableGit() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "request-server-git-")).
				toRealPath();
			Path bin = Files.createDirectory(root.resolve("bin"));
			String name = "git";
			if (Platform.current().isWindows())
				name += ".exe";
			Path git = Files.writeString(bin.resolve(name), "");
			requireThat(git.toFile().setExecutable(true), "executable").isTrue();
			Path project = Files.createDirectories(root.resolve("project/.cat")).getParent();
			Path home = Files.createDirectory(root.resolve("home"));
			RequestServer.Host host = CodexRequestServerCli.host(jvm, Map.of("PATH", bin.toString(), "PATHEXT", ".EXE",
				"HOME", home.toString(), "USERPROFILE", home.toString()), Files.createDirectory(root.resolve("plugin")),
				Platform.current(), Thread::onSpinWait);
			ParentPolicy policy = new ParentPolicy(true, List.of(project, bin), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());
			StringWriter errors = new StringWriter();

			int status = RequestServer.serve(new String[0], ServedSessions.of(host,
				new FakeParentPolicySource("Codex", policy), project, home), new PrintWriter(errors, true));

			requireThat(status, "status").withContext(errors.toString(), "errors").
				isEqualTo(HarnessRunnerOptions.REFUSED_LAUNCH_STATUS);
			requireThat(errors.toString(), "errors").contains(git.toString()).
				contains("requests no child sessions until PATH is fixed");
			requireThat(Files.exists(project.resolve(".cat/sessions")), "sessionDirectoryExists").isFalse();
		}
	}
}
