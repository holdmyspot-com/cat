package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.runner.SessionRequestForwarder;
import com.holdmyspot.cat.common.runner.fakes.test.RequestingNestedSession;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.testng.annotations.Test;

/**
 * Tests that a served session's stub directory reaches the nested session's runner as the option that names it, with
 * the stub programs of the workspace still runnable.
 */
public final class ServedSessionStubDirectoryTest
{
	private static final String COMMAND = "The prompt optimizer";
	private static final String RECORDS = """
		{"type":"turn","prompt":"task"}
		{"type":"complete"}
		""";
	private static final String OPTION = "--stub-directory";

	/**
	 * Creates the test.
	 */
	public ServedSessionStubDirectoryTest()
	{
	}

	/**
	 * Returns the options of a session that names its project, results folder, model, effort and workspace.
	 *
	 * @param root      the folder that holds the session's inputs
	 * @param workspace the session's workspace
	 * @return the options
	 * @throws IOException if the project cannot be written
	 */
	private static List<String> arguments(Path root, Path workspace) throws IOException
	{
		Path project = Files.createDirectories(root.resolve("project"));
		Files.writeString(project.resolve("marker"), "project bytes");
		List<String> arguments = new ArrayList<>(List.of("--project", project.toString(), "--results",
			root.resolve("results").toString(), "--model", "model-a", "--effort", "effort-a"));
		if (workspace != null)
			arguments.addAll(List.of("--workspace", workspace.toString()));
		return arguments;
	}

	/**
	 * Returns a pause that fails a session that does not end within a bounded number of checks.
	 *
	 * @return the pause
	 */
	private static Pause bounded()
	{
		AtomicInteger checks = new AtomicInteger();
		return () ->
		{
			if (checks.incrementAndGet() > 10_000_000)
				throw new IOException("The served session did not end");
			Thread.yield();
		};
	}

	/**
	 * Verifies that a served session's launch names the stub directory, and that the workspace copy that the nested
	 * session receives keeps the stub program runnable. The mode is read the way the platform decides what it runs.
	 *
	 * @throws IOException if fixture or session I/O fails
	 */
	@Test(timeOut = 30_000)
	public void launchNamesStubDirectory() throws IOException
	{
		// Requirement: R-I186
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "served-")).toRealPath();
			Path workspace = Files.createDirectories(root.resolve("workspace/stubs"));
			Path stub = Files.writeString(workspace.resolve("find.cmd"), "exit 0\n");
			PortableFiles.setMode(stub, Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
				PosixFilePermission.OWNER_EXECUTE));
			try (RequestingNestedSession parent = new RequestingNestedSession(root.resolve("parent"), jvm.fileLocks(), 1))
			{
				List<String> arguments = new ArrayList<>(arguments(root, root.resolve("workspace")));
				arguments.addAll(List.of(OPTION, "stubs"));

				SessionRequestForwarder.serve(COMMAND, "claude", Files.createDirectories(root.resolve("own")), arguments,
					new StringReader(RECORDS), new StringWriter(), parent.requests(), bounded());

				List<String> launch = parent.launches().getFirst();
				int index = launch.indexOf(OPTION);
				requireThat(index, "index").isNotNegative();
				requireThat(launch.get(index + 1), "value").isEqualTo("stubs");
				Path received = Path.of(launch.get(launch.indexOf("--workspace") + 1)).resolve("stubs/find.cmd");
				requireThat(PortableFiles.mode(received), "mode").contains(PosixFilePermission.OWNER_EXECUTE);
			}
		}
	}

	/**
	 * Verifies that a launch without a stub directory has no such option, so that a session without one starts as
	 * before.
	 *
	 * @throws IOException if fixture or session I/O fails
	 */
	@Test(timeOut = 30_000)
	public void launchWithoutStubDirectoryHasNoOption() throws IOException
	{
		// Requirement: R-I186
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "served-")).toRealPath();
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			Files.writeString(workspace.resolve("notes.txt"), "notes");
			try (RequestingNestedSession parent = new RequestingNestedSession(root.resolve("parent"), jvm.fileLocks(), 1))
			{
				SessionRequestForwarder.serve(COMMAND, "claude", Files.createDirectories(root.resolve("own")),
					arguments(root, workspace), new StringReader(RECORDS), new StringWriter(), parent.requests(),
					bounded());

				requireThat(parent.launches().getFirst(), "launch").doesNotContain(OPTION);
			}
		}
	}

	/**
	 * Verifies that a launch is refused before it sends anything when its stub directory leaves the workspace or when
	 * the launch has no workspace.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test(timeOut = 30_000)
	public void refusesInvalidStubDirectory() throws IOException
	{
		// Requirement: R-I186
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "served-")).toRealPath();
			Path workspace = Files.createDirectories(root.resolve("workspace"));
			Files.writeString(workspace.resolve("notes.txt"), "notes");
			try (RequestingNestedSession parent = new RequestingNestedSession(root.resolve("parent"), jvm.fileLocks(), 1))
			{
				List<String> escaping = new ArrayList<>(arguments(root, workspace));
				escaping.addAll(List.of(OPTION, "../bin"));
				IllegalArgumentException refusedEscaping = expectThrows(IllegalArgumentException.class,
					() -> SessionRequestForwarder.serve(COMMAND, "claude", root.resolve("own"), escaping,
						new StringReader(RECORDS), new StringWriter(), parent.requests(), bounded()));
				requireThat(refusedEscaping.getMessage(), "escaping").contains(OPTION).contains("'..'");

				List<String> withoutWorkspace = new ArrayList<>(arguments(root, null));
				withoutWorkspace.addAll(List.of(OPTION, "stubs"));
				IllegalArgumentException refusedWithout = expectThrows(IllegalArgumentException.class,
					() -> SessionRequestForwarder.serve(COMMAND, "claude", root.resolve("own"), withoutWorkspace,
						new StringReader(RECORDS), new StringWriter(), parent.requests(), bounded()));
				requireThat(refusedWithout.getMessage(), "withoutWorkspace").contains(OPTION).contains("--workspace");

				requireThat(parent.launches(), "launches").isEmpty();
			}
		}
	}
}
