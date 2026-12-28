package com.holdmyspot.cat.common.runner.policy.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.launcher.RunnerArguments;
import com.holdmyspot.cat.common.runner.policy.CheckedProgramFile;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.PolicyBoundFile;
import com.holdmyspot.cat.common.runner.policy.RunnerInputFile;
import com.holdmyspot.cat.common.runner.policy.WithheldRequestsReasonFile;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that a file that a runner's starter writes for the runner is only ever created, so that a process that can
 * write the file's folder cannot make the starter write somewhere else.
 */
public final class RunnerInputFileTest
{
	/**
	 * Creates the test.
	 */
	public RunnerInputFileTest()
	{
	}

	/**
	 * Returns each file that a runner's starter writes for a runner, by its name in the runner's folder, with the
	 * operation that writes it.
	 *
	 * @return the name and the operation
	 */
	@DataProvider
	public Object[][] inputFiles()
	{
		JsonMapper json = JsonMapper.builder().build();
		return new Object[][]
			{
				{"answer-schema.json", (InputWrite) folder -> RunnerInputFile.write(RunnerArguments.ANSWER_SCHEMA_OPTION,
					folder.resolve("answer-schema.json"), "{}")},
				{ExtraPermissions.FILE_NAME, (InputWrite) folder -> RunnerInputFile.write(ExtraPermissions.OPTION,
					folder.resolve(ExtraPermissions.FILE_NAME), "{}")},
				{PolicyBoundFile.FILE_NAME, (InputWrite) folder -> PolicyBoundFile.boundArguments(json, List.of(), folder,
					new ChildPolicy(List.of(folder), List.of(), List.of(), List.of(), Set.of("model.example"), false))},
				{"checked-program", (InputWrite) folder -> CheckedProgramFile.runnerArguments(List.of(), folder,
					folder.resolve("program"))},
				{"withheld-requests-reason", (InputWrite) folder -> WithheldRequestsReasonFile.runnerArguments(List.of(),
					folder, "the reason")}
			};
	}

	/**
	 * Verifies that a symbolic link at the name of a file that a runner's starter writes is refused, and that the
	 * link's target keeps its content.
	 *
	 * @param name  the file's name
	 * @param write the operation that writes the file
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "inputFiles")
	public void refusesLinkAtFileName(String name, InputWrite write) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-input-"));
			Path folder = Files.createDirectory(root.resolve("folder"));
			Path target = Files.writeString(root.resolve("target"), "unchanged");
			Path link = Files.createSymbolicLink(folder.resolve(name), target);
			try
			{
				write.write(folder);
				throw new AssertionError("The write went through the link: " + Files.readString(target));
			}
			catch (FileAlreadyExistsException e)
			{
				requireThat(e.getFile(), "file").isEqualTo(link.toString());
				requireThat(Files.readString(target), "target").isEqualTo("unchanged");
			}
		}
	}

	/**
	 * Returns the kinds of entry, other than a link to a file, that can lie at a file's name.
	 *
	 * @return the kind
	 */
	@DataProvider
	public Object[][] entries()
	{
		return new Object[][]{{"file"}, {"directory"}, {"link to a missing file"}};
	}

	/**
	 * Verifies that any entry at the name of a file that a runner's starter writes is refused and left as it is, so that
	 * a link to a missing file does not create that file.
	 *
	 * @param entry the kind of the entry
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "entries")
	public void refusesExistingEntry(String entry) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("runner-input-"));
			Path file = root.resolve("answer-schema.json");
			Path missing = root.resolve("missing");
			switch (entry)
			{
				case "file" -> Files.writeString(file, "planted");
				case "directory" -> Files.createDirectory(file);
				case "link to a missing file" -> Files.createSymbolicLink(file, missing);
				default -> throw new AssertionError(entry);
			}
			try
			{
				RunnerInputFile.write(RunnerArguments.ANSWER_SCHEMA_OPTION, file, "{}");
				throw new AssertionError("The write replaced the " + entry);
			}
			catch (FileAlreadyExistsException e)
			{
				requireThat(e.getFile(), "file").isEqualTo(file.toString());
				requireThat(Files.exists(missing, LinkOption.NOFOLLOW_LINKS), "missingFileCreated").isFalse();
				if (entry.equals("file"))
					requireThat(Files.readString(file), "file").isEqualTo("planted");
			}
		}
	}

	/**
	 * Writes one of a runner's input files.
	 */
	@FunctionalInterface
	private interface InputWrite
	{
		/**
		 * Writes the file.
		 *
		 * @param folder the runner's folder, which receives the file
		 * @throws IOException if the file cannot be written
		 */
		void write(Path folder) throws IOException;
	}
}
