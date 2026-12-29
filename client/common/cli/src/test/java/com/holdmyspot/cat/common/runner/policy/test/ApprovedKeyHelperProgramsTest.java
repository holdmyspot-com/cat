package com.holdmyspot.cat.common.runner.policy.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.ApprovedKeyHelperPrograms;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Tests which commands of the programs that pass without the user adding them a sandboxed requester's key helper may
 * run. The runner of each test has no home folder, so the user added no program.
 */
public final class ApprovedKeyHelperProgramsTest
{
	private static final String RECOVERY = "Name a script";
	private final ApprovedKeyHelperPrograms approved = new ApprovedKeyHelperPrograms(JsonMapper.builder().build(),
		Map.of(), Platform.LINUX_X64);

	/**
	 * Creates the test.
	 */
	public ApprovedKeyHelperProgramsTest()
	{
	}

	/**
	 * Returns commands with which a program only reads a value.
	 *
	 * @return each command, whose words are separated by single spaces
	 */
	@DataProvider
	public static Object[][] readingCommands()
	{
		// The forms of each program that read a value
		List<String> readingForms = List.of("cat token", "security find-generic-password -w",
			"security find-internet-password -w", "secret-tool lookup service key", "op read op://vault/key",
			"op item get key");
		// Options of op that write no file
		List<String> otherOptions = List.of("op read -n op://vault/key", "op read --no-newline op://vault/key",
			"op item get key --otp", "op item get key --format=json");
		// Values that hold the letters or the names of the options that write a file, and are not options
		List<String> optionValues = List.of("op read op://office/of", "op read --account office op://vault/key",
			"op read --account=office op://vault/key", "op item get office --vault=force",
			"op item get key --fields label=out-file");
		return toRows(Stream.of(readingForms, otherOptions, optionValues));
	}

	/**
	 * Verifies that a command which only reads a value passes.
	 *
	 * @param command the command
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal if the command does not pass
	 */
	@Test(dataProvider = "readingCommands")
	public void acceptsReadingCommand(String command) throws IOException, PolicyRefusal
	{
		requireApproved(command);
	}

	/**
	 * Returns {@code op} commands that read a value and carry an option which writes a file.
	 *
	 * @return each command, whose words are separated by single spaces
	 */
	@DataProvider
	public static Object[][] fileWritingCommands()
	{
		// The output file, in each spelling of its option
		List<String> outputFile = List.of("op read -o key op://vault/key", "op read -okey op://vault/key",
			"op read -o=key op://vault/key", "op read --out-file key op://vault/key",
			"op read --out-file=key op://vault/key", "op read op://vault/key --out-file=key",
			"op read --out-file=first\nsecond op://vault/key", "op item get key -o key",
			"op item get key --out-file=key");
		// One-letter options written together
		List<String> combined = List.of("op read -no key op://vault/key", "op read -nokey op://vault/key",
			"op read -nf op://vault/key", "op read -fn op://vault/key");
		// The options that decide how the output file is written
		List<String> writing = List.of("op read --file-mode 0644 op://vault/key",
			"op read --file-mode=0644 op://vault/key", "op read -f op://vault/key", "op read --force op://vault/key",
			"op read --force=true op://vault/key", "op item get key --force");
		return toRows(Stream.of(outputFile, combined, writing));
	}

	/**
	 * Verifies that an {@code op} command which carries an option that writes a file is refused, naming the forms that
	 * pass and the options that they may not carry.
	 *
	 * @param command the command
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal the expected refusal
	 */
	@Test(dataProvider = "fileWritingCommands", expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*op only as `op read \\.\\.\\.` or `op item get \\.\\.\\.`, without " +
			"`-o`, `--out-file`, `--file-mode`, `-f` or `--force`.*")
	public void refusesFileWritingOption(String command) throws IOException, PolicyRefusal
	{
		requireApproved(command);
	}

	/**
	 * Returns {@code secret-tool} commands other than a lookup.
	 *
	 * @return each command, whose words are separated by single spaces
	 */
	@DataProvider
	public static Object[][] otherKeyStoreCommands()
	{
		return toRows(Stream.of(List.of("secret-tool store --label=key service key", "secret-tool clear service key",
			"secret-tool search service key", "secret-tool --unlock lookup service key", "secret-tool")));
	}

	/**
	 * Verifies that {@code secret-tool} passes only to look a value up, and that the refusal names that form.
	 *
	 * @param command the command
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal the expected refusal
	 */
	@Test(dataProvider = "otherKeyStoreCommands", expectedExceptions = PolicyRefusal.class,
		expectedExceptionsMessageRegExp = ".*secret-tool only as `secret-tool lookup \\.\\.\\.`.*")
	public void refusesOtherKeyStoreForm(String command) throws IOException, PolicyRefusal
	{
		requireApproved(command);
	}

	/**
	 * Verifies that a program that is no script file passes only to read a value also when the command names it by its
	 * path.
	 *
	 * @throws IOException if the program cannot be written
	 */
	@Test
	public void refusesOtherFormOfBinaryNamedByPath() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			// The zero byte makes the file read as a native program rather than a script
			Path program = Files.writeString(cleanup.add(Files.createTempDirectory("approved-programs-")).resolve("op"),
				"native\0");

			PolicyRefusal refusal = expectThrows(PolicyRefusal.class, () ->
				approved.requireApproved(List.of(program.toString().replace('\\', '/'), "run"), program, List.of(),
					RECOVERY));

			requireThat(refusal.reason(), "reason").contains("op only as ");
		}
	}

	/**
	 * Returns the rows of a data provider whose only parameter is a command.
	 *
	 * @param categories the commands of each category
	 * @return one row for each command
	 */
	private static Object[][] toRows(Stream<List<String>> categories)
	{
		return categories.flatMap(List::stream).
			map(command -> new Object[]{command}).
			toArray(Object[][]::new);
	}

	/**
	 * Decides about a command as a runner decides about a key helper whose program leads to no file.
	 *
	 * @param command the command, whose words are separated by single spaces
	 * @throws IOException   if a file cannot be read
	 * @throws PolicyRefusal if the command does not pass
	 */
	private void requireApproved(String command) throws IOException, PolicyRefusal
	{
		approved.requireApproved(List.of(command.split(" ")), null, List.of(), RECOVERY);
	}
}
