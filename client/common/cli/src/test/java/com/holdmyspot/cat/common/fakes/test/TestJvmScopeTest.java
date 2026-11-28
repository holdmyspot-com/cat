package com.holdmyspot.cat.common.fakes.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.AbstractJvmScope;
import com.holdmyspot.cat.common.ExecutableFiles;
import com.holdmyspot.cat.common.ExclusiveFileLock;
import java.nio.channels.FileChannel;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.WRITE;
import com.holdmyspot.cat.common.runner.fakes.test.FakeHarnessCli;
import com.holdmyspot.cat.common.secrets.ExecutableFilesSecrets;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import org.testng.annotations.Test;

/**
 * Tests {@link TestJvmScope}.
 */
public final class TestJvmScopeTest
{
	/**
	 * Verifies the scope creates its normalized test temporary directory.
	 */
	@Test
	public void createsTestTemporaryDirectory() throws IOException
	{
		try (TestJvmScope build = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(build.temporaryDirectory(), "test-jvm-"));
			Path target = root.resolve("created");
			try (TestJvmScope scope = new TestJvmScope(target.resolve("../created")))
			{
				requireThat(scope.temporaryDirectory(), "temporaryDirectory").isEqualTo(target);
				requireThat(target, "target").isDirectory();
			}
		}
	}

	/**
	 * A build that leaves a Maven expression in the temporary directory is refused, because a directory made from it
	 * would be created below the directory that the test JVM runs in.
	 */
	@Test
	public void refusesUnresolvedExpression()
	{
		String value = "${project.rootDirectory}/../.cat/sessions/ff46b68a-55dd-4224-89aa-065d419b8827/temp";
		try
		{
			TestJvmScope.buildTemporaryDirectory(value);
			throw new AssertionError("The unresolved value was accepted: " + value);
		}
		catch (IllegalStateException e)
		{
			requireThat(e.getMessage(), "message").contains(value);
		}
	}

	/**
	 * A build whose temporary directory is relative is refused, because it would name a different directory in each
	 * module whose tests run.
	 */
	@Test(expectedExceptions = IllegalStateException.class)
	public void refusesRelativeDirectory()
	{
		TestJvmScope.buildTemporaryDirectory("../.cat/sessions/temp");
	}

	/**
	 * A build that sets no temporary directory is refused.
	 */
	@Test(expectedExceptions = IllegalStateException.class)
	public void refusesMissingProperty()
	{
		TestJvmScope.buildTemporaryDirectory(null);
	}

	/**
	 * An absolute directory is used as it is.
	 *
	 * @throws IOException if the scope cannot be created
	 */
	@Test
	public void acceptsAbsoluteDirectory() throws IOException
	{
		try (TestJvmScope build = new TestJvmScope())
		{
			Path directory = build.temporaryDirectory();
			requireThat(TestJvmScope.buildTemporaryDirectory(directory.toString()), "directory").isEqualTo(directory);
		}
	}

	/**
	 * Verifies closed scopes refuse temporary-directory access.
	 */
	@Test(expectedExceptions = IllegalStateException.class)
	public void rejectsAccessAfterClose() throws IOException
	{
		TestJvmScope scope = new TestJvmScope();
		try (scope)
		{
		}
		scope.temporaryDirectory();
	}

	/**
	 * A child scope shares its parent's controlled executable runner, including recovery from a busy file without
	 * sleeping or starting an external program.
	 *
	 * @throws IOException if the controlled process request fails
	 */
	@Test
	public void sharesControlledExecutableRunner() throws IOException
	{
		try (TestJvmScope build = new TestJvmScope();
			FakeHarnessCli process = new FakeHarnessCli(_ -> {}))
		{
			ManualClock clock = new ManualClock(Instant.EPOCH);
			AtomicBoolean busy = new AtomicBoolean(true);
			ExecutableFiles executables = ExecutableFilesSecrets.getExecutableFilesAccess().create(
				() -> clock.advance(Duration.ofMillis(25)), clock, _ ->
				{
					if (busy.getAndSet(false))
						throw new IOException("ETXTBSY: controlled busy executable");
					return process;
				});
			try (TestJvmScope parent = new TestJvmScope(build.temporaryDirectory(), executables);
				AbstractJvmScope child = new AbstractJvmScope(parent)
				{
				};
				Process result = child.executableFiles().run(new ProcessBuilder("controlled-executable")))
			{
				requireThat(result, "process").isEqualTo(process);
				requireThat(child.executableFiles(), "childExecutables").isEqualTo(parent.executableFiles());
			}
		}
	}

	/**
	 * A closed scope refuses executable-file service access.
	 */
	@Test(expectedExceptions = IllegalStateException.class)
	public void rejectsExecutableAccessAfterClose()
	{
		TestJvmScope scope = new TestJvmScope();
		try (scope)
		{
		}
		scope.executableFiles();
	}

	/**
	 * Repeated service access and child scopes share one reservation until the held lease closes. A controlled
	 * refusal before opening a second channel makes missing coordination observable without releasing the first lock.
	 *
	 * @throws IOException if the owned directory or file lock cannot be used
	 */
	@Test
	public void sharesFileLockReservations() throws IOException
	{
		// Requirement: R-T1
		try (TestJvmScope parent = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories();
			AbstractJvmScope child = new AbstractJvmScope(parent)
			{
			})
		{
			Path directory = cleanup.add(Files.createTempDirectory(parent.temporaryDirectory(), "scope-locks-"));
			Path file = directory.resolve("owned.lock");
			try (ExclusiveFileLock held = parent.fileLocks().tryLock(file,
				path -> FileChannel.open(path, CREATE, WRITE)).orElseThrow())
			{
				requireThat(parent.fileLocks().tryLock(file, _ ->
				{
					throw new IOException("Repeated service access opened a held file");
				}), "parentReservation").isEmpty();
				requireThat(child.fileLocks().tryLock(file, _ ->
				{
					throw new IOException("Child scope opened a held file");
				}), "childReservation").isEmpty();
				requireThat(held.isValid(), "held").isTrue();
			}
			try (ExclusiveFileLock reacquired = child.fileLocks().tryLock(file,
				path -> FileChannel.open(path, CREATE, WRITE)).orElseThrow())
			{
				requireThat(reacquired.isValid(), "reacquired").isTrue();
			}
		}
	}

	/**
	 * A closed scope refuses access to its file-lock coordinator.
	 */
	@Test(expectedExceptions = IllegalStateException.class)
	public void rejectsFileLockAccessAfterClose()
	{
		// Requirement: R-T1
		TestJvmScope scope = new TestJvmScope();
		try (scope)
		{
		}
		scope.fileLocks();
	}
}
