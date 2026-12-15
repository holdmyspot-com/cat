package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.testng.annotations.Test;

/**
 * Tests that the design, the plan and the prompt resources name the optimizer's claim about a candidate prompt
 * {@code prompt certification} and the evaluator trials that validate an evaluator tier
 * {@code assertion certification}, and never {@code certification} alone.
 * <p>
 * The scan covers {@code design.md} and {@code plan.md} in the repository root, the Markdown and JSON schema
 * resources that the build packages ({@code src/main/resources}), and the project rules. The plan's item that
 * records the rename names the words that it replaced, so the scan skips that item: it begins at the heading that
 * holds both new terms and ends at the next item.
 */
public final class CertificationTermsTest
{
	/**
	 * Matches the noun in prose and in the identifiers, JSON properties and file names that carry it.
	 */
	private static final Pattern NOUN = Pattern.compile("certifications?", Pattern.CASE_INSENSITIVE);
	/**
	 * Matches a status label of the optimizer's claim written without its qualifier: {@code not certified},
	 * {@code uncertified}, or {@code certified} quoted as a label value.
	 */
	private static final Pattern STATUS = Pattern.compile(
		"(?<![A-Za-z])(?:not[ _-]certified|uncertified|[`\"*]certified[`\"*])(?![A-Za-z])", Pattern.CASE_INSENSITIVE);
	/**
	 * The text that may follow {@code certified} when the word describes an evaluator and not a candidate prompt: a
	 * certified evaluator is an evaluator whose tier passed assertion certification.
	 */
	private static final Pattern EVALUATOR_SENSE = Pattern.compile(
		"^[ _-]?(?:evaluators?|agents?|settings?)(?![A-Za-z])", Pattern.CASE_INSENSITIVE);
	/**
	 * The names that keep the bare noun: the report's reason code for a campaign without a record, the words of the
	 * user that the design quotes verbatim, and the folders and files of the evidence that the plan records under the
	 * names that they were saved with.
	 */
	private static final List<String> ALLOWED = List.of("no_campaign_or_certification_record",
		"development and certification like", "incorporate the certification round", "testing aspect of certification",
		"Pin certification to", "*certification* alone", "`certification` alone", "keeps *certified* in this sense",
		"/certification-index-", "certification-evidence-IZMpai");
	/**
	 * The words that precede a qualified noun or status word.
	 */
	private static final Pattern QUALIFIER = Pattern.compile("(?:prompt|assertion)[ _-]?$",
		Pattern.CASE_INSENSITIVE);
	/**
	 * The words that precede a status word that already carries the qualifier.
	 */
	private static final Pattern STATUS_QUALIFIER = Pattern.compile("prompt[ _-]?(?:not[ _-]?|un)?$",
		Pattern.CASE_INSENSITIVE);
	/**
	 * The heading of a plan item that records a rename and therefore names the replaced words: the item that renames
	 * the certification terms, the item that renames the evaluator trial terms, whose reason code
	 * {@code stale_certification} it replaces, and the item that retires {@code certified tier}.
	 */
	private static final Pattern RENAME_ITEM = Pattern.compile(
		"^###.*(?:prompt certification.*assertion certification|made-up trial.*evaluator trial|" +
			"certified evaluator.*certified tier).*");

	/**
	 * Creates a test instance.
	 */
	public CertificationTermsTest()
	{
	}

	/**
	 * Verifies that no scanned file uses {@code certification} without {@code prompt} or {@code assertion} before it,
	 * and no status label of a candidate prompt ({@code certified}, {@code not certified}) lacks {@code prompt}.
	 *
	 * @throws IOException if a scanned file cannot be read
	 */
	@Test
	public void scannedTextQualifiesCertification() throws IOException
	{
		Path project = clientDirectory().getParent();
		List<String> violations = new ArrayList<>();
		for (Path file : scannedFiles(project))
			violations.addAll(violations(project, file));
		requireThat(violations, "violations").isEmpty();
	}

	/**
	 * Verifies that the scan reports each old form and accepts each new one.
	 */
	@Test
	public void scanRecognizesOldAndNewForms()
	{
		requireThat(violations("The certification of a candidate").size(), "bareNoun").isEqualTo(1);
		requireThat(violations("assertion certification trial").size(), "assertionNoun").isEqualTo(0);
		requireThat(violations("Each prompt certification attempt").size(), "promptNoun").isEqualTo(0);
		requireThat(violations("promptCertificationScope and PromptCertificationAttempt").size(), "camelCase").
			isEqualTo(0);
		requireThat(violations("a certificationIndex field").size(), "bareIdentifier").isEqualTo(1);
		requireThat(violations("prompt_certification_index and prompt-certifications.json").size(), "separators").
			isEqualTo(0);
		requireThat(violations("The candidate is certified").size(), "adjective").isEqualTo(0);
		requireThat(violations("The label `certified` of a delivery").size(), "bareLabel").isEqualTo(1);
		requireThat(violations("The label `prompt certified` of a delivery").size(), "promptLabel").isEqualTo(0);
		requireThat(violations("The candidate is prompt certified").size(), "promptStatus").isEqualTo(0);
		requireThat(violations("It is prompt not certified: inconclusive").size(), "promptNotStatus").isEqualTo(0);
		requireThat(violations("The candidate is not certified").size(), "bareNotStatus").isEqualTo(1);
		requireThat(violations("An uncertified delivery").size(), "bareUncertified").isEqualTo(1);
		requireThat(violations("The certified evaluator and its setting").size(), "evaluatorSense").
			isEqualTo(0);
		requireThat(violations("PROMPT_CERTIFIED and IMPROVED_PROMPT_NOT_CERTIFIED").size(), "constants").isEqualTo(0);
		requireThat(violations("NOT_CERTIFIED").size(), "bareConstant").isEqualTo(1);
		requireThat(violations("The verb certify and certifies a prompt").size(), "verb").isEqualTo(0);
	}

	/**
	 * Returns the files that the scan covers.
	 *
	 * @param project the repository root
	 * @return the files
	 * @throws IOException if a directory cannot be listed
	 */
	private static List<Path> scannedFiles(Path project) throws IOException
	{
		List<Path> files = new ArrayList<>();
		files.add(project.resolve("design.md"));
		files.add(project.resolve("plan.md"));
		Files.walkFileTree(project.resolve("client"), new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
			{
				// The build output holds no source, and it is most of the files under the client folder
				if (directory.getFileName().toString().equals("target"))
					return FileVisitResult.SKIP_SUBTREE;
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path path, BasicFileAttributes attributes)
			{
				String relative = project.relativize(path).toString().replace('\\', '/');
				if (relative.contains("/src/main/resources/") &&
					(relative.endsWith(".md") || relative.endsWith(".schema.json")))
				{
					files.add(path);
				}
				return FileVisitResult.CONTINUE;
			}
		});
		Path rules = project.resolve(".cat/rules");
		if (Files.isDirectory(rules))
		{
			try (Stream<Path> tree = Files.walk(rules))
			{
				tree.filter(Files::isRegularFile).filter(path -> path.toString().endsWith(".md")).forEach(files::add);
			}
		}
		return files;
	}

	/**
	 * Returns the violations of one file.
	 *
	 * @param project the repository root
	 * @param file    the file
	 * @return one message for each violation
	 * @throws IOException if the file cannot be read
	 */
	private static List<String> violations(Path project, Path file) throws IOException
	{
		List<String> messages = new ArrayList<>();
		boolean inRenameItem = false;
		int number = 0;
		for (String line : Files.readAllLines(file))
		{
			++number;
			if (line.startsWith("### "))
				inRenameItem = RENAME_ITEM.matcher(line.toLowerCase(Locale.ROOT)).matches();
			if (inRenameItem)
				continue;
			for (String message : violations(line))
				messages.add(project.relativize(file) + ":" + number + ": " + message);
		}
		return messages;
	}

	/**
	 * Returns the violations of one line.
	 *
	 * @param text the line
	 * @return one message for each violation
	 */
	private static List<String> violations(String text)
	{
		List<String> messages = new ArrayList<>();
		if (!TextSearch.containsIgnoreCase(text, "certif"))
			return messages;
		String line = text;
		for (String allowed : ALLOWED)
			line = line.replace(allowed, " ".repeat(allowed.length()));
		Matcher noun = NOUN.matcher(line);
		while (noun.find())
		{
			String before = camelBoundariesToSpaces(line.substring(Math.max(0, noun.start() - 12), noun.start()));
			if (!QUALIFIER.matcher(before).find())
				messages.add(context(line, noun.start(), noun.end()));
		}
		Matcher status = STATUS.matcher(line);
		while (status.find())
		{
			String before = camelBoundariesToSpaces(line.substring(Math.max(0, status.start() - 16), status.start()));
			String after = line.substring(status.end());
			if (STATUS_QUALIFIER.matcher(before).find() || EVALUATOR_SENSE.matcher(after).find())
				continue;
			messages.add(context(line, status.start(), status.end()));
		}
		return messages;
	}

	/**
	 * Separates the words of a camel-case or constant identifier with spaces, so that {@code Prompt} directly before
	 * the matched word is seen as a word of its own.
	 *
	 * @param text the text that precedes a match
	 * @return the text with a space at each lower-to-upper boundary
	 */
	private static String camelBoundariesToSpaces(String text)
	{
		return text.replaceAll("([a-z])([A-Z])", "$1 $2");
	}

	/**
	 * Returns a message that quotes the text around a match.
	 *
	 * @param line  the line
	 * @param start the start of the match
	 * @param end   the end of the match
	 * @return the message
	 */
	private static String context(String line, int start, int end)
	{
		return "'" + line.substring(Math.max(0, start - 30), Math.min(line.length(), end + 30)).strip() + "'";
	}

	/**
	 * Returns the {@code client} directory that the build passes in.
	 *
	 * @return the directory
	 */
	private static Path clientDirectory()
	{
		String value = System.getProperty("cat.client.directory");
		requireThat(value, "cat.client.directory").isNotNull();
		return Path.of(value).toAbsolutePath().normalize();
	}
}
