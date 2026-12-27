package com.holdmyspot.cat.common.runner.policy.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.runner.InvalidArgumentsException;
import com.holdmyspot.cat.common.runner.policy.CheckedProgramFile;
import com.holdmyspot.cat.common.runner.policy.RunnerInputFile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.testng.annotations.Test;

/**
 * Tests {@link CheckedProgramFile}.
 */
public final class CheckedProgramFileTest
{
	/**
	 * Creates the test.
	 */
	public CheckedProgramFileTest()
	{
	}

	/**
	 * Verifies that a runner reads the program that its arguments name, without that program's path among the
	 * arguments, that it can pass the program on to a runner that it starts, and that arguments for no checked program
	 * stay unchanged and name none.
	 *
	 * @throws IOException if the fixture cannot be created or the file that names the program cannot be used
	 */
	@Test
	public void namesProgramToStart() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("checked-program-"));
			Path program = directory.resolve("%PATH% & program");
			List<String> none = List.of("--prompt-file", "prompt");

			List<String> arguments = CheckedProgramFile.runnerArguments(none, directory.resolve("request"), program);
			Optional<Path> read = CheckedProgramFile.read(arguments.toArray(String[]::new));
			List<String> nested = CheckedProgramFile.runnerArguments(none, directory.resolve("nested"),
				read.orElse(null));

			requireThat(read, "read").isEqualTo(Optional.of(program));
			requireThat(arguments.subList(0, none.size()), "leadingArguments").isEqualTo(none);
			requireThat(arguments, "arguments").doesNotContain(program.toString());
			requireThat(CheckedProgramFile.read(nested.toArray(String[]::new)), "readNested").
				isEqualTo(Optional.of(program));
			requireThat(CheckedProgramFile.runnerArguments(none, directory, null), "withoutProgram").isEqualTo(none);
			requireThat(CheckedProgramFile.read(none.toArray(String[]::new)), "readWithoutProgram").
				isEqualTo(Optional.empty());
		}
	}

	/**
	 * Verifies that a runner is refused, rather than searching for the program, when its arguments name the file twice
	 * or give no file, or when the file holds no absolute path.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	@Test
	public void refusesUnusableFile() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("checked-program-"));
			Path written = Files.writeString(directory.resolve("file"), "relative/program");
			String file = written.toString();
			String option = CheckedProgramFile.OPTION;

			expectThrows(InvalidArgumentsException.class,
				() -> CheckedProgramFile.read(new String[]{option, file, option, file}));
			expectThrows(InvalidArgumentsException.class, () -> CheckedProgramFile.read(new String[]{option}));
			String digest = Sha256.of(Files.readAllBytes(written)).hex();
			IOException refusal = expectThrows(IOException.class, () -> CheckedProgramFile.read(
				new String[]{option, file, RunnerInputFile.digestOption(option), digest}));
			requireThat(refusal.getMessage(), "message").contains("holds no absolute path");
		}
	}
}
