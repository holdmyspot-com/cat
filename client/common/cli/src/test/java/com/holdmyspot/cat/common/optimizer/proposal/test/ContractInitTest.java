package com.holdmyspot.cat.common.optimizer.proposal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.proposal.ContractAuthorProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTestInit;
import com.holdmyspot.cat.common.optimizer.proposal.ContractTools;
import com.holdmyspot.cat.common.optimizer.proposal.DraftDirectory;
import com.holdmyspot.cat.common.optimizer.proposal.OutputFile;
import com.holdmyspot.cat.common.optimizer.proposal.ProfileEvidence;
import com.holdmyspot.cat.common.optimizer.proposal.test.ContractToolSessions.Report;
import com.holdmyspot.cat.common.test.RootedPaths;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.testng.annotations.AfterClass;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests {@code contract init}, {@link ContractTools#init}.
 */
public final class ContractInitTest
{
	/**
	 * The profile evidence of the sessions.
	 */
	private static final ProfileEvidence PROFILES = new ProfileEvidence(ContractFixtures.ONE_PROFILE,
		ContractFixtures.ranking(ContractFixtures.ONE_PROFILE), Map.of());
	/**
	 * The directory of the {@code safety} prompt test, which the draft directory holds, relative to it.
	 */
	private static final Path SAFETY = Path.of(".cat/tests/CLAUDE/safety");
	/**
	 * The directory of the prompt test that the tests create, relative to the draft directory.
	 */
	private static final Path QUEUES = Path.of(".cat/tests/CLAUDE/queues");
	/**
	 * Holds the projects of the sessions that the tests create.
	 */
	private final TemporaryDirectories directories = new TemporaryDirectories();
	private final JsonMapper json = JsonMapper.builder().build();
	private final ContractAuthorProtocol contractAuthor = ContractToolSessions.contractAuthor(json,
		_ -> OptionalLong.empty());

	/**
	 * Creates the test.
	 */
	public ContractInitTest()
	{
	}

	/**
	 * Removes the directories of the sessions that the tests created.
	 *
	 * @throws IOException if a directory cannot be removed
	 */
	@AfterClass
	public void removeDirectories() throws IOException
	{
		directories.close();
	}

	/**
	 * Returns a session's project that holds a valid proposal whose draft directory holds three prompt tests, and the
	 * files {@code shared/notes.txt} and {@code shared/more.txt}, which a workspace link can reach.
	 *
	 * @return the session's context file
	 * @throws IOException if a file cannot be written
	 */
	private Path project() throws IOException
	{
		Path project = directories.add(Files.createTempDirectory("contract-init-"));
		Path contextFile = ContractToolSessions.write(json, contractAuthor, PROFILES,
			ContractToolSessions.derivation(json, _ ->
			{
			}), project);
		Files.createDirectory(project.resolve("shared"));
		Files.writeString(project.resolve("shared/notes.txt"), "notes\n", UTF_8);
		Files.writeString(project.resolve("shared/more.txt"), "more\n", UTF_8);
		return contextFile;
	}

	/**
	 * Returns the draft directory of a session.
	 *
	 * @param contextFile the session's context file
	 * @return the draft directory
	 */
	private static Path draft(Path contextFile)
	{
		return contextFile.getParent().resolve(DraftDirectory.name(ContractToolSessions.PROMPT_SYSTEM));
	}

	/**
	 * Runs {@code contract init}.
	 *
	 * @param contextFile   the session's context file
	 * @param testDirectory the prompt test's directory, relative to the draft directory
	 * @param links         the workspace links to create
	 * @return the tool's report
	 * @throws IOException if a file cannot be read or written
	 */
	private Report init(Path contextFile, Path testDirectory, List<PromptTestInit.Link> links) throws IOException
	{
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (PrintStream out = new PrintStream(bytes, true, UTF_8))
		{
			int exitCode = new ContractTools(json).init(contextFile, testDirectory, links, out);
			return new Report(exitCode, bytes.toString(UTF_8));
		}
	}

	/**
	 * Returns every entry below a directory, without following links.
	 *
	 * @param directory the directory
	 * @return {@code directory}, {@code file} or {@code link <target text>} for each entry, by its path relative to
	 *         {@code directory} written with {@code /}
	 * @throws IOException if a directory cannot be read
	 */
	private static Map<String, String> entries(Path directory) throws IOException
	{
		Map<String, String> entries = new TreeMap<>();
		try (Stream<Path> paths = Files.walk(directory))
		{
			for (Path path : paths.filter(path -> !path.equals(directory)).toList())
			{
				String kind;
				if (Files.isSymbolicLink(path))
					kind = "link " + PortablePaths.text(Files.readSymbolicLink(path));
				else if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
					kind = "directory";
				else
					kind = "file";
				entries.put(PortablePaths.text(directory.relativize(path)), kind);
			}
		}
		return entries;
	}

	/**
	 * Returns a link of {@code contract init}.
	 *
	 * @param workspacePath the link's path below {@code workspace/}
	 * @param target        the link's target, relative to the project
	 * @return the link
	 */
	private static PromptTestInit.Link link(String workspacePath, String target)
	{
		return new PromptTestInit.Link(Path.of(workspacePath), Path.of(target));
	}

	/**
	 * Verifies that {@code contract init} creates the prompt test's directory with its {@code workspace/} and
	 * {@code examples/} directories and each requested link, whose text is relative to the link's directory, creates
	 * nothing else, leaves every other file of the draft directory as it was, and prints what it created and what is
	 * left to write.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void createsDirectoriesAndLinks() throws IOException
	{
		// Requirement: R-C27
		Path contextFile = project();
		Path draft = draft(contextFile);
		Map<String, String> before = entries(draft);

		Report report = init(contextFile, QUEUES, List.of(link("notes.txt", "shared/notes.txt"),
			link("{{queue}}/data", "shared")));

		Map<String, String> expected = new TreeMap<>(before);
		expected.put(".cat/tests/CLAUDE/queues", "directory");
		expected.put(".cat/tests/CLAUDE/queues/examples", "directory");
		expected.put(".cat/tests/CLAUDE/queues/workspace", "directory");
		expected.put(".cat/tests/CLAUDE/queues/workspace/notes.txt", "link ../../../../../shared/notes.txt");
		expected.put(".cat/tests/CLAUDE/queues/workspace/{{queue}}", "directory");
		expected.put(".cat/tests/CLAUDE/queues/workspace/{{queue}}/data", "link ../../../../../../shared");
		requireThat(entries(draft), "entries").isEqualTo(expected);
		String newline = System.lineSeparator();
		requireThat(report.output(), "output").isEqualTo("Created the prompt test `.cat/tests/CLAUDE/queues` in the " +
			"draft directory `" + DraftDirectory.name(ContractToolSessions.PROMPT_SYSTEM) + "`:" + newline +
			"- `.cat/tests/CLAUDE/queues/examples/`" + newline +
			"- `.cat/tests/CLAUDE/queues/workspace/`" + newline +
			"- `.cat/tests/CLAUDE/queues/workspace/{{queue}}/`" + newline +
			"- `.cat/tests/CLAUDE/queues/workspace/notes.txt` -> `../../../../../shared/notes.txt`" + newline +
			"- `.cat/tests/CLAUDE/queues/workspace/{{queue}}/data` -> `../../../../../../shared`" + newline + newline +
			"Still to write: `scenario.md` and `values.json` in the test's directory, and each example below " +
			"`examples/<assertion id>/<example id>/`. List the test in the `tests` of the proposal file, then run " +
			"`contract check`." + newline);
		requireThat(report.exitCode(), "exitCode").isEqualTo(0);
	}

	/**
	 * Verifies that {@code contract init} for a test without links creates only the three directories.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void createsOnlyDirectoriesWithoutLinks() throws IOException
	{
		// Requirement: R-C27
		Path contextFile = project();
		Path draft = draft(contextFile);
		Map<String, String> expected = new TreeMap<>(entries(draft));

		Report report = init(contextFile, QUEUES, List.of());

		expected.put(".cat/tests/CLAUDE/queues", "directory");
		expected.put(".cat/tests/CLAUDE/queues/examples", "directory");
		expected.put(".cat/tests/CLAUDE/queues/workspace", "directory");
		requireThat(entries(draft), "entries").isEqualTo(expected);
		requireThat(report.output(), "output").contains("- `.cat/tests/CLAUDE/queues/examples/`").
			contains("- `.cat/tests/CLAUDE/queues/workspace/`");
		requireThat(report.exitCode(), "exitCode").isEqualTo(0);
	}

	/**
	 * Verifies that {@code contract init} refuses a test directory that already exists, whether it holds a recorded or
	 * earlier prompt test, an earlier run's files or is a file, and changes nothing.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void refusesWhatItWouldOverwrite() throws IOException
	{
		// Requirement: R-C27
		Path contextFile = project();
		Path draft = draft(contextFile);
		Files.writeString(draft.resolve(".cat/tests/CLAUDE/taken"), "a file", UTF_8);
		Map<String, String> before = entries(draft);

		Report existing = init(contextFile, SAFETY, List.of(link("notes.txt", "shared/notes.txt")));
		Report file = init(contextFile, Path.of(".cat/tests/CLAUDE/taken"), List.of());

		requireThat(existing.output(), "existing").contains("`.cat/tests/CLAUDE/safety` already exists in the draft " +
			"directory `" + DraftDirectory.name(ContractToolSessions.PROMPT_SYSTEM) + "`");
		requireThat(file.output(), "file").contains("`.cat/tests/CLAUDE/taken` already exists in the draft directory");
		requireThat(existing.exitCode(), "existing.exitCode").isEqualTo(1);
		requireThat(file.exitCode(), "file.exitCode").isEqualTo(1);
		requireThat(entries(draft), "afterRefusals").isEqualTo(before);

		requireThat(init(contextFile, QUEUES, List.of()).exitCode(), "first").isEqualTo(0);
		Map<String, String> created = entries(draft);
		Report again = init(contextFile, QUEUES, List.of(link("notes.txt", "shared/notes.txt")));
		requireThat(again.output(), "again").contains("`.cat/tests/CLAUDE/queues` already exists");
		requireThat(again.exitCode(), "again.exitCode").isEqualTo(1);
		requireThat(entries(draft), "afterSecondRun").isEqualTo(created);
	}

	/**
	 * Verifies that {@code contract init} refuses a test directory that is not a normalized path below the draft
	 * directory or lies in no test root, a link that is not a normalized relative path of the workspace or whose target
	 * is not a normalized relative path of the project, and links that name one path twice or one path inside
	 * another, prints every problem, and creates nothing.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void refusesInvalidArguments() throws IOException
	{
		// Requirement: R-C27
		Path contextFile = project();
		Path draft = draft(contextFile);
		Map<String, String> before = entries(draft);
		List<String> texts = new ArrayList<>(RootedPaths.texts());
		texts.add("../.cat/tests/CLAUDE/escape");
		texts.add(".cat/tests/CLAUDE/../escape");
		texts.add(".cat/tests/./CLAUDE/escape");
		texts.add("elsewhere/escape");

		for (String text : texts)
		{
			Path directory = Path.of(text);
			Report report = init(contextFile, directory, List.of());

			// The report names a relative path with "/" and a rooted path as the platform writes it, such as \etc\hosts
			requireThat(report.output(), text).
				contains("`" + PortablePaths.text(directory) + "` is not the directory of a prompt test").
				contains("Give the directory as the proposal file names it");
			requireThat(report.exitCode(), "exitCode").isEqualTo(1);
		}
		List<String> linkTexts = new ArrayList<>(RootedPaths.texts());
		linkTexts.add("../escape");
		linkTexts.add("a/../b");
		linkTexts.add("./a");
		for (String text : linkTexts)
		{
			String shown = PortablePaths.text(Path.of(text));
			Report path = init(contextFile, QUEUES, List.of(link(text, "shared/notes.txt")));
			requireThat(path.output(), "path").withContext(text, "text").
				contains("the link's path `" + shown + "` is not a normalized path below `workspace/`");
			requireThat(path.exitCode(), "path.exitCode").isEqualTo(1);
			Report target = init(contextFile, QUEUES, List.of(link("notes.txt", text)));
			requireThat(target.output(), "target").withContext(text, "text").
				contains("the target `" + shown + "` of the link `notes.txt` is not a normalized path below the project");
			requireThat(target.exitCode(), "target.exitCode").isEqualTo(1);
		}

		Report several = init(contextFile, QUEUES, List.of(link("a", "shared/notes.txt"),
			link("a", "shared/more.txt"), link("a/b", "shared/more.txt"), link("c", "../escape")));

		requireThat(several.output(), "several").contains("`contract init` created nothing:").
			contains("the link `a` is given more than once").
			contains("the link `a/b` lies below the link `a`").
			contains("the target `../escape` of the link `c` is not a normalized path below the project");
		requireThat(several.exitCode(), "several.exitCode").isEqualTo(1);
		requireThat(entries(draft), "after").isEqualTo(before);
	}

	/**
	 * Verifies that {@code contract check} on a prompt test that {@code contract init} created reports only that the
	 * test's {@code scenario.md} is missing, and passes once the test's content is written, with every link that the
	 * command made resolving to the file or directory that it names.
	 *
	 * @throws IOException if a file cannot be read or written
	 */
	@Test
	public void checkReportsOnlyMissingContent() throws IOException
	{
		// Requirement: R-C27
		Path contextFile = project();
		Path project = contextFile.getParent();
		Path draft = draft(contextFile);
		Path scaffolded = Path.of(".cat/tests/CLAUDE/scaffolded");
		requireThat(init(contextFile, scaffolded, List.of(link("notes.txt", "shared/notes.txt"),
			link("docs", "shared"))).exitCode(), "init").isEqualTo(0);
		Path proposalFile = project.resolve(OutputFile.name(ContractToolSessions.PROMPT_SYSTEM));
		ObjectNode proposal = (ObjectNode) json.readTree(Files.readString(proposalFile, UTF_8));
		ArrayNode tests = (ArrayNode) proposal.get("tests");
		for (JsonNode test : List.copyOf(tests.valueStream().toList()))
		{
			if (test.get("directory").asString().equals(PortablePaths.text(SAFETY)))
			{
				ObjectNode copy = ((ObjectNode) test).deepCopy();
				copy.put("directory", PortablePaths.text(scaffolded));
				tests.add(copy);
			}
		}
		Files.writeString(proposalFile, json.writeValueAsString(proposal), UTF_8);

		Report empty = ContractToolSessions.check(json, contextFile);

		requireThat(empty.output(), "empty").contains("`contract check` found 2 problem(s):").
			contains("scenario.md: the file is missing");
		requireThat(empty.exitCode(), "empty.exitCode").isEqualTo(1);

		Path source = draft.resolve(SAFETY);
		try (Stream<Path> paths = Files.walk(source))
		{
			for (Path path : paths.toList())
			{
				Path target = draft.resolve(scaffolded).resolve(source.relativize(path).toString());
				if (Files.isDirectory(path))
					Files.createDirectories(target);
				else
					Files.copy(path, target);
			}
		}
		Report filled = ContractToolSessions.check(json, contextFile);

		requireThat(filled.output(), "filled").startsWith("`contract check` found no problem.");
		requireThat(filled.exitCode(), "filled.exitCode").isEqualTo(0);
		requireThat(Files.isSymbolicLink(draft.resolve(scaffolded).resolve("workspace/notes.txt")), "isLink").isTrue();
	}
}
