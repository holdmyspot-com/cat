package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.Waiting;
import com.holdmyspot.cat.common.WriteProbeCleanup;
import com.holdmyspot.cat.common.WriteProbeCommand;
import com.holdmyspot.cat.common.WriteProbeResult;
import com.holdmyspot.cat.common.WriteProbeResult.Created;
import com.holdmyspot.cat.common.WriteProbeResult.Refused;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.testng.annotations.Test;

/**
 * Tests the command that creates and deletes a file in each folder it is given, and the code that deletes what it
 * could not.
 */
public final class WriteProbeCommandTest
{
	private static final String FIXED_SUFFIX = "0123456789abcdef0123456789abcdef";

	/**
	 * Creates the test fixture.
	 */
	public WriteProbeCommandTest()
	{
	}

	/**
	 * A writable folder is reported as created and deleted, and is empty afterwards. Each folder gets its own
	 * name of the form {@code .cat-write-test-<random>}.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void createsAndDeletesInWritableFolders() throws IOException
	{
		// Requirement: R-I56
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path first = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "probe-first-"));
			Path second = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "probe-second-"));

			List<WriteProbeResult> results = WriteProbeCommand.create().probe(List.of(first, second));

			requireThat(results, "results").size().isEqualTo(2);
			List<String> names = new ArrayList<>();
			List<Path> folders = List.of(first, second);
			for (int i = 0; i < folders.size(); ++i)
			{
				Path folder = folders.get(i);
				Created created = (Created) results.get(i);
				requireThat(created.folder(), "folder").isEqualTo(folder.toString());
				requireThat(created.deleted(), "deleted").isTrue();
				requireThat(created.name().matches("\\.cat-write-test-[0-9a-f]{32}"), "nameMatches").isTrue();
				names.add(created.name());
				try (Stream<Path> entries = Files.list(folder))
				{
					requireThat(entries.toList(), "entriesAfter").isEmpty();
				}
			}
			requireThat(names.get(0), "firstName").isNotEqualTo(names.get(1));
		}
	}

	/**
	 * The file is created with mode {@code 0600} off Windows. A deleter that keeps the file lets the test read its
	 * mode.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void createsFileWithOwnerOnlyMode() throws IOException
	{
		// Requirement: R-I56
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "probe-mode-"));
			WriteProbeCommand command = new WriteProbeCommand(() -> FIXED_SUFFIX, _ ->
			{
			});

			Created created = (Created) command.probe(folder);

			Path file = folder.resolve(WriteProbeCommand.NAME_PREFIX + FIXED_SUFFIX);
			requireThat(created.name(), "name").isEqualTo(file.getFileName().toString());
			requireThat(file, "file").isRegularFile();
			if (!Platform.current().isWindows())
			{
				requireThat(Files.getPosixFilePermissions(file), "mode").
					isEqualTo(PosixFilePermissions.fromString("rw-------"));
			}
		}
	}

	/**
	 * A folder that refuses the write is reported as refused with the operating system's reason, and nothing is
	 * left in it. A missing folder and a regular file in place of a folder are refused on every platform; a
	 * read-only folder is refused where the process is not allowed to write it anyway.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesFoldersThatRefuseTheWrite() throws IOException
	{
		// Requirement: R-I56
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "probe-refused-"));
			Path missing = root.resolve("missing");
			Path notFolder = Files.writeString(root.resolve("file"), "content", UTF_8);
			WriteProbeCommand command = WriteProbeCommand.create();

			Refused missingResult = (Refused) command.probe(missing);
			Refused notFolderResult = (Refused) command.probe(notFolder);

			requireThat(missingResult.folder(), "missingFolder").isEqualTo(missing.toString());
			requireThat(missingResult.reason(), "missingReason").contains("No such file or directory");
			requireThat(notFolderResult.reason(), "notFolderReason").isNotBlank();
			requireThat(Files.readString(notFolder, UTF_8), "fileContent").isEqualTo("content");
			requireThat(Files.exists(missing, NOFOLLOW_LINKS), "missingExists").isFalse();

			if (!Platform.current().isWindows())
			{
				Path readOnly = Files.createDirectory(root.resolve("read-only"),
					PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("r-xr-xr-x")));
				WriteProbeResult result = command.probe(readOnly);
				if (Files.isWritable(readOnly))
				{
					// The process is privileged, so the operating system does not refuse it
					requireThat(result, "result").isInstanceOf(Created.class);
				}
				else
				{
					requireThat(((Refused) result).reason(), "readOnlyReason").contains("Permission denied");
					try (Stream<Path> entries = Files.list(readOnly))
					{
						requireThat(entries.toList(), "entries").isEmpty();
					}
				}
				Files.setPosixFilePermissions(readOnly, Set.of(PosixFilePermission.OWNER_READ,
					PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE));
			}
		}
	}

	/**
	 * A file or a link that already has the name is never overwritten or followed: the exclusive create fails, the
	 * folder is reported as refused, and the existing file, the link and the file that the link names are unchanged.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void neverOverwritesOrFollowsAnExistingName() throws IOException
	{
		// Requirement: R-I56
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "probe-existing-"));
			String name = WriteProbeCommand.NAME_PREFIX + FIXED_SUFFIX;
			WriteProbeCommand command = new WriteProbeCommand(() -> FIXED_SUFFIX, Files::delete);

			Path fileFolder = Files.createDirectory(root.resolve("file-folder"));
			Path existing = Files.writeString(fileFolder.resolve(name), "keep", UTF_8);
			Refused fileResult = (Refused) command.probe(fileFolder);
			requireThat(fileResult.reason(), "fileReason").contains("File exists");
			requireThat(Files.readString(existing, UTF_8), "existingContent").isEqualTo("keep");

			Path target = Files.writeString(root.resolve("target"), "target", UTF_8);
			Path linkFolder = Files.createDirectory(root.resolve("link-folder"));
			Path link = Files.createSymbolicLink(linkFolder.resolve(name), target);
			Refused linkResult = (Refused) command.probe(linkFolder);
			requireThat(linkResult.reason(), "linkReason").contains("File exists");
			requireThat(Files.isSymbolicLink(link), "linkKept").isTrue();
			requireThat(Files.readString(target, UTF_8), "targetContent").isEqualTo("target");

			Path danglingTarget = root.resolve("dangling-target");
			Path danglingFolder = Files.createDirectory(root.resolve("dangling-folder"));
			Path danglingLink = Files.createSymbolicLink(danglingFolder.resolve(name), danglingTarget);
			Refused danglingResult = (Refused) command.probe(danglingFolder);
			requireThat(danglingResult.reason(), "danglingReason").contains("File exists");
			requireThat(Files.isSymbolicLink(danglingLink), "danglingLinkKept").isTrue();
			requireThat(Files.exists(danglingTarget, NOFOLLOW_LINKS), "danglingTargetCreated").isFalse();
		}
	}

	/**
	 * A delete that fails is reported: the folder is still writable, the result names the file that remains, and the
	 * file is still there for the code that started the command to delete.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportsFileThatCouldNotBeDeleted() throws IOException
	{
		// Requirement: R-I56
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "probe-stuck-"));
			WriteProbeCommand command = new WriteProbeCommand(() -> FIXED_SUFFIX, _ ->
			{
				throw new IOException("The file is in use");
			});

			WriteProbeResult result = command.probe(folder);

			Created created = (Created) result;
			requireThat(created.deleted(), "deleted").isFalse();
			requireThat(created.name(), "name").isEqualTo(WriteProbeCommand.NAME_PREFIX + FIXED_SUFFIX);
			requireThat(folder.resolve(created.name()), "leftover").isRegularFile();
			String line = result.toLine(scope.json());
			requireThat(line, "line").contains(WriteProbeCommand.NAME_PREFIX + FIXED_SUFFIX).
				doesNotContain("\n");
		}
	}

	/**
	 * Each result prints as one line that the code which starts the command reads back unchanged, in order.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void printsOneReadableLinePerFolder() throws IOException
	{
		// Requirement: R-I56
		try (TestJvmScope scope = new TestJvmScope())
		{
			List<WriteProbeResult> results = List.of(
				new Created("/folder with \"quotes\"", ".cat-write-test-" + FIXED_SUFFIX, true),
				new Refused("/read-only", "Read-only file system"),
				new Created("/stuck", ".cat-write-test-" + FIXED_SUFFIX, false));
			StringBuilder output = new StringBuilder();
			for (WriteProbeResult result : results)
				output.append(result.toLine(scope.json())).append('\n');

			requireThat(output.toString().lines().toList(), "lines").size().isEqualTo(3);
			requireThat(WriteProbeResult.parse(scope.json(), output.toString()), "parsed").isEqualTo(results);
		}
	}

	/**
	 * A delete that fails once is retried, after a wait, until it succeeds; the starter then reports no file left.
	 * The leftover is a folder that holds a file, which no platform deletes, until the wait removes the file.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void retriesAFailedDelete() throws IOException
	{
		// Requirement: R-I56
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "probe-retry-"));
			Path leftover = Files.createDirectory(folder.resolve(WriteProbeCommand.NAME_PREFIX + FIXED_SUFFIX));
			Path blocker = Files.writeString(leftover.resolve("blocker"), "x", UTF_8);
			AtomicInteger waits = new AtomicInteger();
			Waiting waiting = _ -> () ->
			{
				waits.incrementAndGet();
				Files.delete(blocker);
			};

			List<Path> remaining = WriteProbeCleanup.deleteLeftovers(List.of(
				new Created(folder.toString(), leftover.getFileName().toString(), false)), waiting);

			requireThat(remaining, "remaining").isEmpty();
			requireThat(waits.get(), "waits").isEqualTo(1);
			requireThat(Files.exists(leftover, NOFOLLOW_LINKS), "leftoverExists").isFalse();
		}
	}

	/**
	 * A delete that keeps failing is attempted a fixed number of times, and the file that remains is reported.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void reportsFileThatStaysAfterTheRetries() throws IOException
	{
		// Requirement: R-I56
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "probe-stays-"));
			Path leftover = Files.createDirectory(folder.resolve(WriteProbeCommand.NAME_PREFIX + FIXED_SUFFIX));
			Files.writeString(leftover.resolve("blocker"), "x", UTF_8);
			AtomicInteger waits = new AtomicInteger();
			Waiting waiting = _ -> waits::incrementAndGet;

			List<Path> remaining = WriteProbeCleanup.deleteLeftovers(List.of(
				new Created(folder.toString(), leftover.getFileName().toString(), false)), waiting);

			requireThat(remaining, "remaining").isEqualTo(List.of(leftover));
			requireThat(waits.get(), "waits").isEqualTo(WriteProbeCleanup.ATTEMPTS - 1);
		}
	}

	/**
	 * The starter deletes only a name that the command reports as created and not deleted, and only a name of the
	 * form that the command creates: a file that a result merely mentions is never deleted.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void deletesOnlyReportedLeftovers() throws IOException
	{
		// Requirement: R-I56
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "probe-only-"));
			Path folder = Files.createDirectory(root.resolve("folder"));
			String deletedName = WriteProbeCommand.NAME_PREFIX + FIXED_SUFFIX;
			Path deletedByCommand = Files.writeString(folder.resolve(deletedName), "x", UTF_8);
			Path unrelated = Files.writeString(folder.resolve("unrelated"), "x", UTF_8);
			Path left = Files.writeString(folder.resolve(WriteProbeCommand.NAME_PREFIX + "f".repeat(32)), "x", UTF_8);
			Path outside = Files.writeString(root.resolve("outside"), "x", UTF_8);
			Waiting waiting = _ -> Pause.interruptible(Thread::yield);

			List<Path> remaining = WriteProbeCleanup.deleteLeftovers(List.of(
				new Created(folder.toString(), deletedName, true),
				new Refused(folder.toString(), "Permission denied"),
				new Created(folder.toString(), "unrelated", false),
				new Created(folder.toString(), "../" + outside.getFileName(), false),
				new Created(folder.toString(), left.getFileName().toString(), false)), waiting);

			requireThat(remaining, "remaining").isEmpty();
			requireThat(Files.exists(deletedByCommand), "reportedDeleted").isTrue();
			requireThat(Files.exists(unrelated), "unrelated").isTrue();
			requireThat(Files.exists(outside), "outside").isTrue();
			requireThat(Files.exists(left), "left").isFalse();
		}
	}

	/**
	 * With {@code --stdin}, the command tests the folders that it reads from standard input, one for each line, and
	 * prints one result for each, in order. A blank line names no folder, and a Windows line ending is no part of a
	 * folder's name, so a batch launcher that cannot take a folder's characters as an argument loses none of them.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void readsFoldersFromStandardInput() throws IOException
	{
		// Requirement: R-I56
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "probe-stdin-"));
			Path first = Files.createDirectory(root.resolve("first 100% & more"));
			Path second = Files.createDirectory(root.resolve("second"));
			Path missing = root.resolve("missing");
			String input = first + "\r\n\n" + second + "\n" + missing;
			ByteArrayOutputStream output = new ByteArrayOutputStream();
			ByteArrayOutputStream error = new ByteArrayOutputStream();

			int exit = WriteProbeCommand.run(List.of("--stdin"), new ByteArrayInputStream(input.getBytes(UTF_8)),
				new PrintStream(output, true, UTF_8), new PrintStream(error, true, UTF_8), scope.json());

			requireThat(exit, "exit").isEqualTo(0);
			requireThat(error.toString(UTF_8), "error").isEmpty();
			List<WriteProbeResult> results = WriteProbeResult.parse(scope.json(), output.toString(UTF_8));
			requireThat(results, "results").size().isEqualTo(3);
			requireThat(((Created) results.get(0)).folder(), "first").isEqualTo(first.toString());
			requireThat(((Created) results.get(0)).deleted(), "firstDeleted").isTrue();
			requireThat(((Created) results.get(1)).folder(), "second").isEqualTo(second.toString());
			requireThat(((Refused) results.get(2)).folder(), "missing").isEqualTo(missing.toString());
			try (Stream<Path> entries = Files.list(first))
			{
				requireThat(entries.toList(), "entriesAfter").isEmpty();
			}
		}
	}

	/**
	 * Folders on the command line still work, and a command line that mixes {@code --stdin} with folders, or names no
	 * folder at all, is refused with the usage and tests nothing.
	 *
	 * @throws IOException if the test filesystem cannot be used
	 */
	@Test
	public void refusesAnAmbiguousOrEmptyCommandLine() throws IOException
	{
		// Requirement: R-I56
		try (TestJvmScope scope = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path folder = cleanup.add(Files.createTempDirectory(scope.temporaryDirectory(), "probe-usage-"));
			byte[] input = (folder + "\n").getBytes(UTF_8);

			ByteArrayOutputStream output = new ByteArrayOutputStream();
			ByteArrayOutputStream error = new ByteArrayOutputStream();
			int exit = WriteProbeCommand.run(List.of(folder.toString()), new ByteArrayInputStream(input),
				new PrintStream(output, true, UTF_8), new PrintStream(error, true, UTF_8), scope.json());
			requireThat(exit, "argumentExit").isEqualTo(0);
			requireThat(((Created) WriteProbeResult.parse(scope.json(), output.toString(UTF_8)).getFirst()).folder(),
				"argumentFolder").isEqualTo(folder.toString());

			for (List<String> arguments : List.<List<String>>of(List.of(), List.of("--stdin", folder.toString())))
			{
				output.reset();
				error.reset();
				exit = WriteProbeCommand.run(arguments, new ByteArrayInputStream(input),
					new PrintStream(output, true, UTF_8), new PrintStream(error, true, UTF_8), scope.json());
				requireThat(exit, "refusedExit").isEqualTo(1);
				requireThat(output.toString(UTF_8), "refusedOutput").isEmpty();
				requireThat(error.toString(UTF_8), "usage").contains("usage: write-probe");
			}
		}
	}
}
