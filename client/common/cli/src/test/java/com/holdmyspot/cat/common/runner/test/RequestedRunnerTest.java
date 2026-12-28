package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.ManualClock;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.git.Git;
import com.holdmyspot.cat.common.runner.RequestedRunner;
import com.holdmyspot.cat.common.runner.policy.CheckedHarnessPrograms;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests {@link RequestedRunner}.
 */
public final class RequestedRunnerTest
{
	/**
	 * Creates the test.
	 */
	public RequestedRunnerTest()
	{
	}

	/**
	 * Returns the ways in which a source outside the sandbox's protection is reached.
	 *
	 * @return the source itself, or a link in an unprotected folder to a protected source
	 */
	@DataProvider
	public Object[][] sourceNames()
	{
		return new Object[][]{{"itself"}, {"through a link"}};
	}

	/**
	 * Verifies that a source is refused when the session's commands may write more than CAT read, naming the source
	 * that lies outside the protected sources, or the folder that holds a link to a protected one, and is accepted when
	 * CAT read all that the commands may write.
	 *
	 * @param reached how the source is reached
	 * @throws IOException   if the fixture cannot be created
	 * @throws PolicyRefusal if the source is refused although CAT read every write
	 */
	@Test(dataProvider = "sourceNames")
	public void refusesUnreadWritesOnSource(String reached) throws IOException, PolicyRefusal
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("requested-runner-")).toRealPath();
			Path work = Files.createDirectory(root.resolve("work"));
			Path target = Files.createFile(root.resolve("source"));
			Path links = Files.createDirectory(root.resolve("links"));
			Path source;
			List<Path> protectedSources;
			Path refused;
			if (reached.equals("itself"))
			{
				source = target;
				protectedSources = List.of();
				refused = target;
			}
			else
			{
				source = Files.createSymbolicLink(links.resolve("source"), target);
				protectedSources = List.of(target);
				refused = links;
			}
			ParentPolicy policy = new ParentPolicy(true, List.of(work), List.of(), List.of(), List.of(), HostAccess.NONE,
				false, protectedSources);
			RequestedRunner.Selection.requireTrustedSource(source, List.of(policy));

			PolicyRefusal refusal = expectThrows(PolicyRefusal.class, () -> RequestedRunner.Selection.requireTrustedSource(
				source, List.of(policy.withWriteUncertainties(Set.of(WriteUncertainty.MAY_WRITE_MORE)))));

			requireThat(refusal.reason(), "reason").endsWith("may change what CAT reads in " + refused);
		}
	}

	/**
	 * Returns the ways in which a source is reached through two symbolic links, the second of which lies in a folder
	 * that the sandbox lets its commands write.
	 *
	 * @return the target of the first link and the path of the second, both relative to the fixture
	 */
	@DataProvider
	public Object[][] linkChains()
	{
		// The first link's target is the second link, by its absolute path or by a path relative to the first link's
		// folder, or passes through the second link, which is a linked folder
		return new Object[][]{{true, "writable/second"}, {false, "writable/second"}, {true, "writable/second/source"}};
	}

	/**
	 * Verifies that a source is refused when the sandbox lets its commands write the folder of a link that the source
	 * is reached through, although that link is named only by another link's target.
	 *
	 * @param absolute    {@code true} if the first link's target is an absolute path
	 * @param firstTarget the target of the first link, relative to the fixture
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "linkChains")
	public void refusesWritableLaterLink(boolean absolute, String firstTarget) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("requested-runner-")).toRealPath();
			Path writable = Files.createDirectory(root.resolve("writable"));
			Path links = Files.createDirectory(root.resolve("links"));
			Path installed = Files.createDirectory(root.resolve("installed"));
			Path target = Files.createFile(installed.resolve("source"));
			if (firstTarget.endsWith("/source"))
				Files.createSymbolicLink(writable.resolve("second"), installed);
			else
				Files.createSymbolicLink(writable.resolve("second"), target);
			Path first = links.resolve("first");
			if (absolute)
				Files.createSymbolicLink(first, root.resolve(firstTarget));
			else
				Files.createSymbolicLink(first, Path.of("..").resolve(firstTarget));
			ParentPolicy policy = new ParentPolicy(true, List.of(writable), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());

			PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
				() -> RequestedRunner.Selection.requireTrustedSource(first, List.of(policy)));

			requireThat(refusal.reason(), "reason").startsWith("the session's sandbox lets its commands write " +
				writable + ",");
		}
	}

	/**
	 * Verifies that a source directory is refused when one of its links returns into it through a link that lies in a
	 * folder that the sandbox lets its commands write, because they can point that link outside the directory.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesWritableLinkBackIntoSource() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("requested-runner-")).toRealPath();
			Path writable = Files.createDirectory(root.resolve("writable"));
			Path installed = Files.createDirectory(root.resolve("installed"));
			Path target = Files.createFile(installed.resolve("source"));
			Path back = Files.createSymbolicLink(writable.resolve("back"), target);
			Files.createSymbolicLink(installed.resolve("inner"), back);
			ParentPolicy policy = new ParentPolicy(true, List.of(writable), List.of(), List.of(), List.of(),
				HostAccess.NONE, false, List.of());

			PolicyRefusal refusal = expectThrows(PolicyRefusal.class,
				() -> RequestedRunner.Selection.requireTrustedSource(installed, List.of(policy)));

			requireThat(refusal.reason(), "reason").startsWith("the session's sandbox lets its commands write " +
				writable + ",");
		}
	}

	/**
	 * Returns the names of the files, in the runner's directory, that receive a runner's stdout and stderr.
	 *
	 * @return the name
	 */
	@DataProvider
	public Object[][] logNames()
	{
		return new Object[][]{{"runner.stdout"}, {"runner.stderr"}};
	}

	/**
	 * Verifies that a symbolic link at the name of one of the runner's logs is refused before the runner starts, and
	 * that the link's target keeps its content. The fake process launcher stands for the operating system: it records
	 * the command that would start the runner and starts nothing.
	 *
	 * @param log the log's name
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "logNames")
	public void refusesLinkAtLogName(String log) throws IOException
	{
		AtomicReference<List<String>> command = new AtomicReference<>();
		ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(() -> {},
			new ManualClock(Instant.EPOCH), builder ->
			{
				command.set(builder.command());
				throw new IOException("The fake launcher starts no process");
			});
		try (TestJvmScope build = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope(build.temporaryDirectory(), executables))
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "requested-runner-"));
			Path response = Files.createDirectory(root.resolve("response"));
			Path target = Files.writeString(root.resolve("target"), "unchanged");
			Path link = Files.createSymbolicLink(response.resolve(log), target);
			RequestedRunner runner = RequestedRunner.resolved(jvm, "artifact=" + root + "\nrunner=" +
				root.resolve("runner") + "\nsource=installed\n", List.of("serve"));
			try
			{
				runner.start(List.of(), response, Map.of());
				throw new AssertionError("The fake launcher started a process");
			}
			catch (FileAlreadyExistsException e)
			{
				requireThat(e.getFile(), "file").isEqualTo(link.toString());
				requireThat(command.get(), "command").isNull();
				requireThat(Files.readString(target), "target").isEqualTo("unchanged");
			}
		}
	}

	/**
	 * Verifies that a runner's output reaches the log that CAT created for it even if a symbolic link takes the log's
	 * name while the runner starts, so that the link's target keeps its content. The process launcher stands for the
	 * requesting session, which moves the log aside and plants the link, and then for the operating system, which
	 * starts the runner. The runner is the Java launcher, which writes its properties to stderr and its version to
	 * stdout; both name the Java runtime environment.
	 *
	 * @param log the log's name
	 * @throws IOException          if the fixture cannot be created or the runner cannot start
	 * @throws InterruptedException if the wait for the runner is interrupted
	 */
	@Test(dataProvider = "logNames")
	public void ignoresLinkPlantedDuringStart(String log) throws IOException, InterruptedException
	{
		try (TestJvmScope build = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(build.temporaryDirectory(), "requested-runner-"));
			Path response = Files.createDirectory(root.resolve("response"));
			Path target = Files.writeString(root.resolve("target"), "unchanged");
			Path created = response.resolve(log);
			Path moved = response.resolve("moved");
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(() -> {},
				new ManualClock(Instant.EPOCH), builder ->
				{
					if (Files.exists(created))
						Files.move(created, moved);
					Files.createSymbolicLink(created, target);
					return builder.start();
				});
			try (TestJvmScope jvm = new TestJvmScope(build.temporaryDirectory(), executables))
			{
				RequestedRunner runner = RequestedRunner.resolved(jvm, "artifact=" + root + "\nrunner=" +
						Path.of(System.getProperty("java.home"), "bin/java") + "\nsource=installed\n",
					List.of("-XshowSettings:properties", "--version"));
				try (Process process = runner.start(List.of(), response, Map.of()))
				{
					requireThat(process.waitFor(), "status").isEqualTo(0);
				}
				requireThat(Files.readString(target), "target").isEqualTo("unchanged");
				requireThat(Files.readString(moved), "log").contains("Runtime Environment");
			}
		}
	}

	/**
	 * Verifies that a requested session's runner is started with only the broker's options, so that the runner, which
	 * refuses {@code --artifact}, runs the artifact that holds it. The fake process launcher stands for the operating
	 * system: it records the command that would start the runner and starts nothing.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void startsRunnerWithoutArtifactOption() throws IOException
	{
		AtomicReference<List<String>> command = new AtomicReference<>();
		ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(() -> {},
			new ManualClock(Instant.EPOCH), builder ->
			{
				command.set(builder.command());
				throw new IOException("The fake launcher starts no process");
			});
		try (TestJvmScope build = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope(build.temporaryDirectory(), executables))
		{
			Path response = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "requested-runner-"));
			Path artifact = response.resolve("artifact");
			Path launcher = artifact.resolve("bin/harness-b-runner");
			RequestedRunner runner = RequestedRunner.resolved(jvm, "artifact=" + artifact + "\nrunner=" + launcher +
				"\nsource=installed\n", List.of("serve"));
			try
			{
				runner.start(List.of("--project", "project", "--model", "model-b", "--effort", "effort-b"), response,
					Map.of());
				throw new AssertionError("The fake launcher started a process");
			}
			catch (IOException _)
			{
				requireThat(command.get(), "command").isEqualTo(List.of(launcher.toString(), "serve", "--project",
					"project", "--model", "model-b", "--effort", "effort-b"));
			}
		}
	}

	/**
	 * Verifies that a requested session's runner receives the Git program and the harness programs that the thread that
	 * starts it chose, and that a thread that chose none passes none on, even if the environment that it gives names
	 * them. The fake process launcher stands for the operating system: it records the environment of the runner and
	 * starts nothing.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void passesCheckedProgramsToRunner() throws IOException
	{
		AtomicReference<Map<String, String>> received = new AtomicReference<>();
		ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(() -> {},
			new ManualClock(Instant.EPOCH), builder ->
			{
				received.set(Map.copyOf(builder.environment()));
				throw new IOException("The fake launcher starts no process");
			});
		try (TestJvmScope build = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope(build.temporaryDirectory(), executables))
		{
			Path folder = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "requested-runner-"));
			Path artifact = folder.resolve("artifact");
			RequestedRunner runner = RequestedRunner.resolved(jvm, "artifact=" + artifact + "\nrunner=" +
				artifact.resolve("bin/harness-b-runner") + "\nsource=installed\n", List.of("serve"));
			Path checked = folder.resolve("checked/git");
			Path program = folder.resolve("checked/harness-a");
			Path chosen = Files.createDirectory(folder.resolve("chosen"));
			try (Git.ProgramChoice _ = Git.useProgram(checked);
				CheckedHarnessPrograms.Choice _ = CheckedHarnessPrograms.use("harness-a", program))
			{
				expectThrows(IOException.class, () -> runner.start(List.of(), chosen, Map.of()));
			}
			Map<String, String> passed = received.get();
			try (Git.ProgramChoice _ = Git.usePassedProgram(passed))
			{
				requireThat(Git.program(), "passed").isEqualTo(checked.toString());
			}
			requireThat(CheckedHarnessPrograms.passed("harness-a", passed), "passedProgram").
				isEqualTo(Optional.of(program));

			Path unchosen = Files.createDirectory(folder.resolve("unchosen"));
			expectThrows(IOException.class, () -> runner.start(List.of(), unchosen, passed));
			try (Git.ProgramChoice _ = Git.usePassedProgram(received.get()))
			{
				requireThat(Git.program(), "unchosen").isEqualTo("git");
			}
			requireThat(CheckedHarnessPrograms.passed("harness-a", received.get()), "unchosenProgram").
				isEqualTo(Optional.empty());
		}
	}
}
