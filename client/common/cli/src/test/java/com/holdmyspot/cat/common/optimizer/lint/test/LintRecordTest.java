package com.holdmyspot.cat.common.optimizer.lint.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceLimitException;
import com.holdmyspot.cat.common.optimizer.contract.WorkspaceReadBudget;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.lint.LintMatch;
import com.holdmyspot.cat.common.optimizer.lint.LintRecord;
import com.holdmyspot.cat.common.optimizer.lint.LintRecordFile;
import com.holdmyspot.cat.common.secrets.WorkspaceReadBudgetSecrets;

import org.testng.annotations.Test;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link LintRecord} and {@link LintRecordFile}.
 */
public final class LintRecordTest
{
	/**
	 * A byte limit that the tests reach with little data.
	 */
	private static final int SMALL_BYTE_LIMIT = 1024;
	private static final Sha256 A = Sha256.of("a".getBytes(StandardCharsets.UTF_8));
	private static final Sha256 B = Sha256.of("b".getBytes(StandardCharsets.UTF_8));
	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * Creates the test fixture.
	 */
	public LintRecordTest()
	{
	}

	/**
	 * Returns a record of several components.
	 *
	 * @return the record
	 */
	private static LintRecord record()
	{
		return new LintRecord(Map.of("scenario", A, "workspace", B, "test_case_0", A, "test_case_1", B));
	}

	/**
	 * Writes a record.
	 *
	 * @param record the record
	 * @return the file's content
	 * @throws IOException if writing fails
	 */
	private String write(LintRecord record) throws IOException
	{
		StringWriter out = new StringWriter();
		LintRecordFile.write(json, record, out);
		return out.toString();
	}

	/**
	 * Verifies that a written record reads back equal, in format version 1 with the components sorted by name.
	 *
	 * @throws IOException             if writing fails
	 * @throws ScenarioFormatException if the written file is refused
	 */
	@Test
	public void roundTrips() throws IOException, ScenarioFormatException
	{
		String content = write(record());
		requireThat(content, "content").contains("\"format_version\" : 1").endsWith("\n");
		requireThat(content.indexOf("scenario"), "scenario").isLessThan(content.indexOf("test_case_0"), "test_case_0");
		requireThat(content.indexOf("test_case_0"), "test_case_0").isLessThan(content.indexOf("workspace"),
			"workspace");
		requireThat(LintRecordFile.read(json, content.getBytes(StandardCharsets.UTF_8), "lint.json"), "read").
			isEqualTo(record());
	}

	/**
	 * Verifies that a file that an earlier version wrote, with the component {@code judge_version}, reads as the
	 * component {@code evaluator_version}, and that a file that holds both with different digests is refused with a
	 * message that names both.
	 *
	 * @throws ScenarioFormatException if the earlier file is refused
	 */
	@Test
	public void readsEarlierVersionComponentName() throws ScenarioFormatException
	{
		// Requirement: R-L33
		String earlier = "{\"format_version\": 1, \"components\": {\"scenario\": \"" + A.hex() +
			"\", \"judge_version\": \"" + B.hex() + "\"}}";
		String both = "{\"format_version\": 1, \"components\": {\"evaluator_version\": \"" + A.hex() +
			"\", \"judge_version\": \"" + B.hex() + "\"}}";

		LintRecord read = LintRecordFile.read(json, earlier.getBytes(StandardCharsets.UTF_8), "lint.json");

		requireThat(read, "read").isEqualTo(new LintRecord(Map.of("scenario", A, "evaluator_version", B)));
		try
		{
			LintRecordFile.read(json, both.getBytes(StandardCharsets.UTF_8), "lint.json");
			throw new AssertionError("Both names were accepted");
		}
		catch (ScenarioFormatException e)
		{
			requireThat(e.getMessage(), "message").contains("judge_version").contains("evaluator_version");
		}
	}

	/**
	 * Verifies that the file is named {@code lint.json} and has format version 1.
	 */
	@Test
	public void namesTheFile()
	{
		requireThat(LintRecordFile.NAME, "NAME").isEqualTo("lint.json");
		requireThat(LintRecordFile.FORMAT_VERSION, "FORMAT_VERSION").isEqualTo(1);
	}

	/**
	 * Verifies that every content that does not follow the format is refused, naming the file.
	 */
	@Test
	public void refusesContentThatDoesNotFollowTheFormat()
	{
		String digest = A.hex();
		List<String> refused = List.of(
			"",
			"not json",
			"[]",
			"{\"format_version\": 1}",
			"{\"format_version\": 1, \"components\": {}}",
			"{\"format_version\": 1, \"components\": []}",
			"{\"format_version\": 1, \"components\": {\"scenario\": \"" + digest + "\"}, \"extra\": 1}",
			"{\"format_version\": 2, \"components\": {\"scenario\": \"" + digest + "\"}}",
			"{\"format_version\": \"1\", \"components\": {\"scenario\": \"" + digest + "\"}}",
			"{\"components\": {\"scenario\": \"" + digest + "\"}}",
			"{\"format_version\": 1, \"components\": {\"scenario\": \"not a digest\"}}",
			"{\"format_version\": 1, \"components\": {\"scenario\": 7}}",
			"{\"format_version\": 1, \"components\": {\"scenario\": \"" + digest + "\", \"scenario\": \"" + digest +
				"\"}}",
			"{\"format_version\": 1, \"components\": {\"scenario\": \"" + digest + "\"}} trailing");
		for (String content : refused)
		{
			try
			{
				LintRecordFile.read(json, content.getBytes(StandardCharsets.UTF_8), "tests/a/lint.json");
			}
			catch (ScenarioFormatException e)
			{
				requireThat(e.getMessage(), "message").contains("tests/a/lint.json");
				continue;
			}
			throw new AssertionError("The lint record was accepted:\n" + content);
		}
	}

	/**
	 * Verifies that a record whose components all match, or whose only difference is a recorded test case's
	 * absence among extra current ones, matches.
	 */
	@Test
	public void matchesWhenEveryComponentMatches()
	{
		LintRecord current = new LintRecord(Map.of("scenario", A, "workspace", B, "test_case_0", A, "test_case_1", B,
			"test_case_2", Sha256.of(new byte[0])));
		requireThat(record().compare(current), "match").isEqualTo(new LintMatch.Matches());
	}

	/**
	 * Verifies that a different component, and one that the current test lacks or adds, is named.
	 */
	@Test
	public void namesTheChangedComponents()
	{
		LintRecord current = new LintRecord(Map.of("scenario", B, "tool_pattern", A, "test_case_0", B,
			"test_case_1", B));
		requireThat(record().compare(current), "match").
			isEqualTo(new LintMatch.Changed(List.of("scenario", "test_case_0", "tool_pattern", "workspace")));
	}

	/**
	 * Verifies that a file that does not read, or has another format version, is a mismatch with a reason, and that
	 * a readable file is compared.
	 *
	 * @throws IOException if writing fails
	 */
	@Test
	public void unreadableFileIsAMismatch() throws IOException
	{
		LintRecord current = record();
		for (String content : List.of("", "{", "{\"format_version\": 2, \"components\": {\"scenario\": \"" + A.hex() +
			"\"}}"))
		{
			LintMatch match = LintRecordFile.match(json, content.getBytes(StandardCharsets.UTF_8), "lint.json", current);
			requireThat(match, "match").isInstanceOf(LintMatch.Unreadable.class);
			requireThat(((LintMatch.Unreadable) match).reason(), "reason").contains("lint.json");
		}
		String matching = write(current);
		requireThat(LintRecordFile.match(json, matching.getBytes(StandardCharsets.UTF_8), "lint.json", current),
			"matching").isEqualTo(new LintMatch.Matches());
		LintRecord changed = new LintRecord(Map.of("scenario", B, "workspace", B, "test_case_0", A, "test_case_1", B));
		requireThat(LintRecordFile.match(json, matching.getBytes(StandardCharsets.UTF_8), "lint.json", changed),
			"changed").isEqualTo(new LintMatch.Changed(List.of("scenario")));
	}

	/**
	 * Verifies that a record file of exactly the byte limit is read and compared.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws WorkspaceLimitException if the file is refused
	 */
	@Test
	public void readsFileAtByteLimit() throws IOException, WorkspaceLimitException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "lint-record"));
			Path file = recordFileOfSize(directory, SMALL_BYTE_LIMIT);

			LintMatch match = LintRecordFile.match(json, file, record(), budget());

			requireThat(match, "match").isEqualTo(new LintMatch.Matches());
		}
	}

	/**
	 * Verifies that a record file of one byte more than the limit is refused with its path and the limit.
	 *
	 * @throws IOException             if a file cannot be read or written
	 * @throws WorkspaceLimitException if the file is refused
	 */
	@Test(expectedExceptions = WorkspaceLimitException.class, expectedExceptionsMessageRegExp =
		".*lint\\.json: this file holds more than 1024 bytes, the limit\\..*")
	public void refusesFileAboveByteLimit() throws IOException, WorkspaceLimitException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "lint-record"));
			Path file = recordFileOfSize(directory, SMALL_BYTE_LIMIT + 1);

			LintRecordFile.match(json, file, record(), budget());
		}
	}

	/**
	 * Writes {@link #record()} to a file of a size, filling it with line breaks after the record.
	 *
	 * @param directory the directory that receives the file
	 * @param size      the bytes of the file, at least the size of the written record
	 * @return the file
	 * @throws IOException if writing fails
	 */
	private Path recordFileOfSize(Path directory, int size) throws IOException
	{
		String content = write(record());
		return Files.writeString(directory.resolve(LintRecordFile.NAME),
			content + "\n".repeat(size - content.length()), StandardCharsets.UTF_8);
	}

	/**
	 * Returns a budget whose byte limit is {@link #SMALL_BYTE_LIMIT}.
	 *
	 * @return the budget
	 */
	private static WorkspaceReadBudget budget()
	{
		return WorkspaceReadBudgetSecrets.getWorkspaceReadBudgetAccess().newBudget(1, SMALL_BYTE_LIMIT);
	}

	/**
	 * Verifies that a record without a component is refused.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class)
	public void refusesEmptyRecord()
	{
		new LintRecord(Map.of());
	}
}
