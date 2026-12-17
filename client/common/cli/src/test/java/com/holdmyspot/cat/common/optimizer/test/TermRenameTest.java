package com.holdmyspot.cat.common.optimizer.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.test.TextSearch;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.testng.annotations.Test;

/**
 * Guards the names of two concepts of the prompt optimizer: the trial failure class, which the code, the prompts and
 * the tests once called the impact of a failure, and the decomposition of an assertion into a built-in tool's part and
 * a narrow evaluated assertion, which the prompts once called a split.
 * <p>
 * The test reads every file under a {@code src} folder of the client, so a word that comes back anywhere is reported
 * with its file and line. Each use of a word that means something else is listed in {@link #IMPACT_ALLOWED} or
 * {@link #SPLIT_ALLOWED} with the reason.
 */
public final class TermRenameTest
{
	/**
	 * The client folder, as seen from the working directory of this module's tests.
	 */
	private static final Path CLIENT = Path.of("../..");
	/**
	 * The folder of the recorded optimizer sessions, which the split search skips: a recording keeps the text of the
	 * session that was captured.
	 */
	private static final String RECORDED_SESSIONS = "/src/test/resources/optimizer/sessions/";
	private static final Set<String> SKIPPED_FOLDERS = Set.of("target", ".git", ".mvn");
	private static final Set<String> TEXT_EXTENSIONS = Set.of(".java", ".md", ".json", ".jsonl", ".txt", ".toml",
		".sh", ".bats", ".xml", ".yml", ".properties", ".cmd");
	private static final Pattern IMPACT = Pattern.compile("impact", Pattern.CASE_INSENSITIVE);
	private static final Pattern SPLIT = Pattern.compile("\\bsplit\\w*", Pattern.CASE_INSENSITIVE);
	/**
	 * The words that tie a sentence about a split to the checks of an assertion.
	 */
	private static final Pattern ASSERTION_VOCABULARY = Pattern.compile("assertion|mechanical",
		Pattern.CASE_INSENSITIVE);
	private static final Pattern SENTENCE_END = Pattern.compile("[.!?](?=\\s)|\\n\\s*\\n");

	/**
	 * Names where the word impact is allowed to stay.
	 */
	private static final List<Allowed> IMPACT_ALLOWED = List.of(
		new Allowed("common/rules/src/main/resources/rules/include/common/failure-prevention.md", null,
			"a shipped rule that uses the generic word for the effect of a failure on a workflow"),
		new Allowed("common/rules/src/main/resources/rules/include/common/external-workarounds.md", null,
			"a shipped rule that uses the generic word for the effect of an external defect"),
		new Allowed("common/rules/src/main/resources/rules/include/common/workflow-error-reporting.md", null,
			"a shipped rule that uses the generic word for the observed effect of a broken instruction"),
		new Allowed("common/rules/src/main/resources/rules/include/common/design-quality.md", null,
			"a shipped rule that lists impact among the evidence for choosing an approach"),
		new Allowed("common/rules/src/main/resources/rules/include/common/question-plan.md", null,
			"the question-plan rule that lists impact among the evidence for ranking a plan's elements"),
		new Allowed("common/cli/src/test/java/com/holdmyspot/cat/common/optimizer/test/TermRenameTest.java", null,
			"this test names the word that it searches for"),
		new Allowed("common/cli/src/test/java/com/holdmyspot/cat/common/optimizer/execution/prompt/test/" +
			"TrialFailureClassifierPromptTest.java", "doesNotContain(",
			"asserts that the classifier prompt no longer uses the word"),
		new Allowed("common/cli/src/test/java/com/holdmyspot/cat/common/optimizer/execution/prompt/test/" +
			"PromptAuthorTest.java", "doesNotContain(", "asserts that the prompt author's brief no longer uses the word"),
		new Allowed("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/store/CampaignJson.java",
			"EARLIER_TRIAL_FAILURE_CLASS", "the key that earlier versions stored, which the reader still accepts"),
		new Allowed("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/store/CampaignJson.java",
			"{@code impact}", "the documentation of the earlier key that the reader accepts"),
		new Allowed("common/cli/src/test/java/com/holdmyspot/cat/common/optimizer/store/test/" +
			"FileCampaignStoreTest.java", "impact", "the tests of reading the key that earlier versions stored"),
		new Allowed("codex/cli/src/test/resources/optimizer/sessions/deriver-turn-1.jsonl", null,
			"the recorded contract author session holds the generic word of the shipped design-quality rule"),
		new Allowed("codex/cli/src/test/resources/optimizer/sessions/interrupt-turn-1.jsonl", null,
			"the recorded interrupted session holds the generic word of the shipped design-quality rule"),
		new Allowed("codex/cli/src/test/resources/optimizer/sessions/author-turn-1.jsonl", null,
			"the recorded prompt author session is an input, kept as captured: its prompt and its failure records " +
				"use the key of the capture's time"),
		new Allowed("codex/cli/src/test/resources/optimizer/sessions/prompt-approach-ranker-turn-1.jsonl", null,
			"the recorded prompt approach ranker session is an input, kept as captured: its failure records use " +
				"the key of the capture's time"));
	/**
	 * Names where the word split is allowed to stay in a sentence about assertions or mechanical checks.
	 */
	private static final List<Allowed> SPLIT_ALLOWED = List.of(
		new Allowed("common/rules/src/main/resources/rules/include/common/testing.md", "splitting independently",
			"a rule about the outcomes of a verification artifact, not about an assertion of a prompt test"),
		new Allowed("common/cli/src/main/resources/optimizer/proposal/contract-author.md",
			"so that prompt certification measures the prompts",
			"the split of test cases into the development and held-out parts"),
		new Allowed("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/contract/Contract.java", null,
			"the split of test cases into the development and held-out parts"),
		new Allowed("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/execution/EvaluatorSelection.java",
			null, "the split of test cases into the development and held-out parts"),
		new Allowed("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/proposal/LintRepairProtocol.java",
			null, "the split of test cases into the development and held-out parts"),
		new Allowed("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/proposal/ProposalCheck.java", null,
			"the split of test cases into the development and held-out parts"),
		new Allowed("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/proposal/TestRevisionCheck.java",
			null, "the split of test cases into the development and held-out parts"),
		new Allowed("common/cli/src/main/java/com/holdmyspot/cat/common/optimizer/contract/BuiltInTool.java",
			"Splits an assertion's", "string splitting: the method divides a tool line into its arguments"),
		new Allowed("common/cli/src/test/java/com/holdmyspot/cat/common/optimizer/test/TermRenameTest.java", null,
			"this test names the word that it searches for"));

	/**
	 * Creates the test.
	 */
	public TermRenameTest()
	{
	}

	/**
	 * Verifies that no identifier, key, file name, comment, test text or prompt text of the client still says impact
	 * for the trial failure class, or says split for the decomposition of an assertion, and that each name in the
	 * lists of allowed uses is still in use.
	 */
	@Test
	public void noFileCarriesAnOldWord()
	{
		List<String> findings = new ArrayList<>();
		List<Allowed> used = new ArrayList<>();
		for (Path file : sourceFiles())
		{
			String path = CLIENT.relativize(file).toString().replace('\\', '/');
			String text = read(file);
			if (IMPACT.matcher(file.getFileName().toString()).find())
				findings.add(path + ": file name holds impact");
			if (text == null)
				continue;
			if (TextSearch.containsIgnoreCase(text, "impact"))
				report(path, text, text, IMPACT, null, IMPACT_ALLOWED, used, findings);
			if (!path.contains(RECORDED_SESSIONS) && !file.toString().endsWith(".jsonl") &&
				TextSearch.containsIgnoreCase(text, "split"))
			{
				String prose = text;
				if (path.endsWith(".java"))
					prose = prose(text);
				report(path, text, prose, SPLIT, ASSERTION_VOCABULARY, SPLIT_ALLOWED, used, findings);
			}
		}
		for (Allowed allowed : concat(IMPACT_ALLOWED, SPLIT_ALLOWED))
		{
			if (!used.contains(allowed))
				findings.add("allow-list entry matches nothing: " + allowed.path() + " " + allowed.text());
		}
		requireThat(String.join("\n", findings), "findings").isEmpty();
	}

	/**
	 * Adds the findings of one word in one file.
	 *
	 * @param path       the file's path below the client folder
	 * @param text       the file's text
	 * @param searched   the text to search, which has the same offsets as {@code text}
	 * @param word       the word to find
	 * @param sentenceOf if not null, a pattern that the hit's sentence must match to count
	 * @param allowed    the uses of the word that stay
	 * @param used       receives the allow-list entries that matched a hit
	 * @param findings   receives one entry for each hit that no allow-list entry covers
	 */
	private static void report(String path, String text, String searched, Pattern word, Pattern sentenceOf,
		List<Allowed> allowed, List<Allowed> used, List<String> findings)
	{
		Matcher matcher = word.matcher(searched);
		List<Integer> boundaries = null;
		int lastLine = 0;
		while (matcher.find())
		{
			int offset = matcher.start();
			if (sentenceOf != null)
			{
				if (boundaries == null)
					boundaries = boundaries(searched);
				if (!sentenceOf.matcher(sentence(searched, boundaries, offset)).find())
					continue;
			}
			int line = lineOf(text, offset);
			if (line == lastLine)
				continue;
			lastLine = line;
			String context = text.substring(Math.max(0, offset - 40), Math.min(text.length(), offset + 60)).
				replaceAll("\\s+", " ").strip();
			Allowed match = null;
			for (Allowed candidate : allowed)
			{
				if (path.endsWith(candidate.path()) && (candidate.text() == null || lineText(text, offset).
					contains(candidate.text())))
				{
					match = candidate;
					break;
				}
			}
			if (match == null)
				findings.add(path + ":" + line + ": " + context);
			else if (!used.contains(match))
				used.add(match);
		}
	}

	/**
	 * Returns the offsets at which a sentence of a text ends.
	 *
	 * @param text the text
	 * @return the offsets of the ends, in ascending order
	 */
	private static List<Integer> boundaries(String text)
	{
		List<Integer> boundaries = new ArrayList<>();
		Matcher matcher = SENTENCE_END.matcher(text);
		while (matcher.find())
			boundaries.add(matcher.end());
		return boundaries;
	}

	/**
	 * Returns the sentence that holds an offset.
	 *
	 * @param text       the text
	 * @param boundaries the offsets at which the text's sentences end
	 * @param offset     the offset
	 * @return the sentence
	 */
	private static String sentence(String text, List<Integer> boundaries, int offset)
	{
		int start = 0;
		int end = text.length();
		for (int boundary : boundaries)
		{
			if (boundary <= offset)
				start = boundary;
			else
			{
				end = boundary;
				break;
			}
		}
		return text.substring(start, end);
	}

	/**
	 * Returns the text of a Java file that is not code: its comments and the contents of its literals.
	 *
	 * @param text the file's text
	 * @return text of the same length, with each code character replaced by a space and each line break kept
	 */
	private static String prose(String text)
	{
		String code = JavaSource.parse(text).code();
		StringBuilder prose = new StringBuilder(text.length());
		for (int i = 0; i < text.length(); ++i)
		{
			char c = text.charAt(i);
			if (c == code.charAt(i) && c != '\n')
				prose.append(' ');
			else
				prose.append(c);
		}
		return prose.toString();
	}

	/**
	 * Returns the number of the line that holds an offset.
	 *
	 * @param text   the text
	 * @param offset the offset
	 * @return the line number, which starts at 1
	 */
	private static int lineOf(String text, int offset)
	{
		int line = 1;
		for (int i = text.indexOf('\n'); i != -1 && i < offset; i = text.indexOf('\n', i + 1))
			++line;
		return line;
	}

	/**
	 * Returns the line that holds an offset.
	 *
	 * @param text   the text
	 * @param offset the offset
	 * @return the line, without its line break
	 */
	private static String lineText(String text, int offset)
	{
		int start = text.lastIndexOf('\n', offset) + 1;
		int end = text.indexOf('\n', offset);
		if (end == -1)
			end = text.length();
		return text.substring(start, end);
	}

	/**
	 * Returns the text files under the {@code src} folders of the client.
	 *
	 * @return the files
	 * @throws UncheckedIOException if the client folder cannot be read
	 */
	private static List<Path> sourceFiles()
	{
		List<Path> files = new ArrayList<>();
		try
		{
			Files.walkFileTree(CLIENT, new SimpleFileVisitor<>()
			{
				@Override
				public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
				{
					Path name = directory.getFileName();
					if (name != null && SKIPPED_FOLDERS.contains(name.toString()))
						return FileVisitResult.SKIP_SUBTREE;
					return FileVisitResult.CONTINUE;
				}

				@Override
				public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
				{
					String path = "/" + CLIENT.relativize(file).toString().replace('\\', '/');
					String name = file.getFileName().toString();
					if (path.contains("/src/") && TEXT_EXTENSIONS.stream().anyMatch(name::endsWith))
						files.add(file);
					return FileVisitResult.CONTINUE;
				}
			});
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
		files.sort(null);
		return files;
	}

	/**
	 * Reads a text file.
	 *
	 * @param file the file
	 * @return the file's text, or {@code null} if it is not UTF-8 text
	 * @throws UncheckedIOException if the file cannot be read
	 */
	private static String read(Path file)
	{
		try
		{
			return Files.readString(file, UTF_8);
		}
		catch (CharacterCodingException _)
		{
			return null;
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Concatenates two lists.
	 *
	 * @param first  the first list
	 * @param second the second list
	 * @return the entries of both
	 */
	private static List<Allowed> concat(List<Allowed> first, List<Allowed> second)
	{
		List<Allowed> all = new ArrayList<>(first);
		all.addAll(second);
		return all;
	}

	/**
	 * A use of an old word that stays.
	 *
	 * @param path   the end of the path of the files that hold the use, below the client folder
	 * @param text   text that the line of the use contains, or {@code null} for every use in the files
	 * @param reason what the word means there
	 */
	private record Allowed(String path, String text, String reason)
	{
	}
}
