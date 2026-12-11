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
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.testng.annotations.Test;

/**
 * Tests that the design, the plan, the prompt resources and the code name a trial record that the contract author
 * writes to test an evaluator an {@code evaluator trial}, one whose expected verdict is wrong a
 * {@code faulty evaluator-trial}, the check that each set of evaluator trials depends on the assertion's wording the
 * {@code wording sensitivity check}, the reasons for an xhigh-tier setting by what happened, and the tier of a
 * certified evaluator {@code the tier of the certified evaluator}, never a {@code certified tier}.
 * <p>
 * The scan covers {@code design.md} and {@code plan.md} in the repository root, the Markdown and JSON schema
 * resources that the build packages ({@code src/main/resources}), the project rules, and, for the phrases that only
 * the evaluator sense uses, the Java sources. A line that says it records an earlier name is skipped, and so are the
 * plan items that record a rename, which name the words that they replaced: an item whose heading holds an old
 * phrase, and the item that renames the certification terms.
 */
public final class EvaluatorTrialTermsTest
{
	/**
	 * The phrases of the evaluator sense that no scanned text uses any more, each with the words that replace it.
	 */
	private static final Pattern EVALUATOR_SENSE = Pattern.compile(
		"made[- _]?up[- _]?trial|void(?:ed)?[ _-]?trials?(?![A-Za-z(])|altered[- _]?assertion[- _]?check|" +
			"alteredcheck|altered_check|refinement_exhausted|validation_failed|void_trial_cap|stale_certification|" +
			"VoidTrial|VOID_TRIAL|faulty evaluator trial|certified[ _-]?tiers?",
		Pattern.CASE_INSENSITIVE);
	/**
	 * The word {@code voided} alone, which a text of the evaluator sense replaces by {@code faulty}.
	 */
	private static final Pattern VOIDED = Pattern.compile("(?<![A-Za-z])voided(?![A-Za-z])", Pattern.CASE_INSENSITIVE);
	/**
	 * The words that mark a line whose {@code voided} does not mean a faulty evaluator-trial: a problem type case of a
	 * tier measurement that all three tiers answered wrongly with the same answer, and a long evaluation that a new
	 * release makes void.
	 */
	private static final List<String> OTHER_VOIDED = List.of("problem type case", "{{voided}}", "voided mid-round");
	/**
	 * The words that start an old name, in lower case: a file that holds none of them holds no old name.
	 */
	private static final List<String> OLD_NAME_WORDS = List.of("made-up", "made up", "made_up", "madeup", "void trial",
		"void-trial", "void_trial", "voidtrial", "voided", "altered assertion", "altered-assertion", "altered_assertion",
		"alteredassertion", "alteredcheck", "altered_check", "refinement_exhausted", "validation_failed",
		"stale_certification", "faulty evaluator trial", "certified tier", "certified-tier", "certified_tier",
		"certifiedtier");
	/**
	 * The Java files that name an earlier name because they read or convert it.
	 */
	private static final Set<String> EARLIER_NAME_READERS = Set.of("EarlierEvaluatorReasons.java",
		"ProposalSchema.java", "SelectionFile.java", "SessionUsageRecordJson.java", "EnumNames.java",
		"EarlierEvaluatorSelectionNamesTest.java", "EarlierEvaluatorTrialRoleNamesTest.java",
		"CertificationTermsTest.java", "EvaluatorTrialTermsTest.java");
	/**
	 * The heading of the plan item that renames the certification terms, whose text says which words {@code certified}
	 * stays in, including the phrase that a later item replaced.
	 */
	private static final Pattern CERTIFICATION_RENAME_ITEM = Pattern.compile(
		"^###.*prompt certification.*assertion certification.*", Pattern.CASE_INSENSITIVE);
	/**
	 * Marks a line that records an earlier name on purpose.
	 */
	private static final Pattern RECORDS_EARLIER = Pattern.compile("earlier (?:name|version|spelling)",
		Pattern.CASE_INSENSITIVE);

	/**
	 * Creates a test instance.
	 */
	public EvaluatorTrialTermsTest()
	{
	}

	/**
	 * Verifies that no scanned text uses an old name of an evaluator trial, of a faulty one, of the wording sensitivity
	 * check or of a reason.
	 *
	 * @throws IOException if a scanned file cannot be read
	 */
	@Test
	public void scannedTextUsesTheEvaluatorTrialNames() throws IOException
	{
		Path project = clientDirectory().getParent();
		List<String> violations = new ArrayList<>();
		for (Path file : scannedFiles(project))
			violations.addAll(violations(project, file, true));
		requireThat(violations, "violations").isEmpty();
	}

	/**
	 * Verifies that no Java source uses an old name of the evaluator sense outside the classes that read an earlier
	 * name.
	 *
	 * @throws IOException if a source file cannot be read
	 */
	@Test
	public void javaSourceUsesTheEvaluatorTrialNames() throws IOException
	{
		Path project = clientDirectory().getParent();
		List<String> violations = new ArrayList<>();
		for (Path file : filesUnder(project.resolve("client"), ".java"))
		{
			if (!EARLIER_NAME_READERS.contains(file.getFileName().toString()))
				violations.addAll(violations(project, file, false));
		}
		requireThat(violations, "violations").isEmpty();
	}

	/**
	 * Verifies that no packaged resource file has an old name.
	 *
	 * @throws IOException if a directory cannot be listed
	 */
	@Test
	public void resourceFilesHaveNoOldName() throws IOException
	{
		Path project = clientDirectory().getParent();
		List<String> names = new ArrayList<>();
		for (Path file : filesUnder(project.resolve("client"), ""))
		{
			if (project.relativize(file).toString().replace('\\', '/').contains("/src/main/resources/") &&
				file.getFileName().toString().toLowerCase(Locale.ROOT).contains("made-up"))
			{
				names.add(project.relativize(file).toString());
			}
		}
		requireThat(names, "names").isEmpty();
	}

	/**
	 * Verifies that the scan reports each old form and accepts each new one.
	 */
	@Test
	public void scanRecognizesOldAndNewForms()
	{
		requireThat(violations("A made-up trial", true).size(), "madeUp").isEqualTo(1);
		requireThat(violations("The made-up trials author", true).size(), "madeUpAuthor").isEqualTo(1);
		requireThat(violations("An evaluator trial", true).size(), "evaluatorTrial").isEqualTo(0);
		requireThat(violations("A void trial is replaced", true).size(), "voidTrial").isEqualTo(1);
		requireThat(violations("A voided trial", true).size(), "voidedTrial").isEqualTo(1);
		requireThat(violations("A trial that is voided", true).size(), "voidedAlone").isEqualTo(1);
		requireThat(violations("A faulty evaluator-trial", true).size(), "faulty").isEqualTo(0);
		requireThat(violations("A faulty evaluator trial", true).size(), "faultyUnhyphenated").isEqualTo(1);
		requireThat(violations("The altered-assertion check", true).size(), "alteredAssertion").isEqualTo(1);
		requireThat(violations("The AlteredAssertionCheckResult", false).size(), "alteredIdentifier").isEqualTo(1);
		requireThat(violations("Write altered assertion texts", true).size(), "alteredTexts").isEqualTo(0);
		requireThat(violations("The wording sensitivity check with an altered text", true).size(), "wording").
			isEqualTo(0);
		requireThat(violations("The reason `refinement_exhausted`", true).size(), "refinement").isEqualTo(1);
		requireThat(violations("The reason `no_cheaper_tier_passed`", true).size(), "noCheaper").isEqualTo(0);
		requireThat(violations("validation_failed and void_trial_cap and altered_check_failed", true).size(),
			"reasons").isEqualTo(3);
		requireThat(violations("The report code stale_certification", true).size(), "stale").isEqualTo(1);
		requireThat(violations("Earlier versions stored `validation_failed`", true).size(), "earlier").isEqualTo(0);
		requireThat(violations("the voided problem type cases stay in the record", true).size(), "problemTypeCase").
			isEqualTo(0);
		requireThat(violations("The certified tier of an assertion", true).size(), "certifiedTier").isEqualTo(1);
		requireThat(violations("The certified-tier verdicts", true).size(), "certifiedHyphenTier").isEqualTo(1);
		requireThat(violations("The tier of the certified evaluator", true).size(), "tierOfEvaluator").isEqualTo(0);
		requireThat(violations("The certified evaluator's tier", true).size(), "evaluatorsTier").isEqualTo(0);
		requireThat(violations("pilotChecksCertifiedTierTwice", false).size(), "certifiedTierIdentifier").isEqualTo(1);
		requireThat(mayHoldOldName("The certified tier of an assertion"), "certifiedTierName").isTrue();
		requireThat(violations("Each MadeUpTrial", false).size(), "identifier").isEqualTo(1);
		requireThat(violations("A long run is not voided mid-round", false).size(), "javaVoided").isEqualTo(0);
		requireThat(mayHoldOldName("Each MadeUpTrial"), "oldName").isTrue();
		requireThat(mayHoldOldName("AlteredAssertionCheckResult"), "oldCheck").isTrue();
		requireThat(mayHoldOldName("An EvaluatorTrial that is faulty"), "newName").isFalse();
	}

	/**
	 * Returns the regular files under a directory whose names end with a suffix, without entering a build output
	 * directory.
	 *
	 * @param root   the directory
	 * @param suffix the end of the file name, or an empty string for every file
	 * @return the files
	 * @throws IOException if a directory cannot be listed
	 */
	private static List<Path> filesUnder(Path root, String suffix) throws IOException
	{
		List<Path> files = new ArrayList<>();
		Files.walkFileTree(root, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
			{
				if (directory.getFileName().toString().equals("target"))
					return FileVisitResult.SKIP_SUBTREE;
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
			{
				if (file.toString().endsWith(suffix))
					files.add(file);
				return FileVisitResult.CONTINUE;
			}
		});
		return files;
	}

	/**
	 * Returns the files that the scan of text covers.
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
		for (Path file : filesUnder(project.resolve("client"), ""))
		{
			String name = file.toString();
			if (project.relativize(file).toString().replace('\\', '/').contains("/src/main/resources/") &&
				(name.endsWith(".md") || name.endsWith(".schema.json")))
			{
				files.add(file);
			}
		}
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
	 * Returns {@code false} if a source cannot hold an old name, which a search for plain text finds faster than the
	 * pattern of the scan does.
	 *
	 * @param content the content of the file
	 * @return {@code false} if the file holds none of the words that start an old name
	 */
	private static boolean mayHoldOldName(String content)
	{
		String lower = content.toLowerCase(Locale.ROOT);
		for (String word : OLD_NAME_WORDS)
		{
			if (lower.contains(word))
				return true;
		}
		return false;
	}

	/**
	 * Returns the violations of one file.
	 *
	 * @param project the repository root
	 * @param file    the file
	 * @param text    {@code true} if the file is text, whose {@code voided} is scanned, and {@code false} if it is a Java
	 *                source
	 * @return one message for each violation
	 * @throws IOException if the file cannot be read
	 */
	private static List<String> violations(Path project, Path file, boolean text) throws IOException
	{
		List<String> messages = new ArrayList<>();
		String content = Files.readString(file);
		if (!text && !mayHoldOldName(content))
			return messages;
		boolean inRenameItem = false;
		int number = 0;
		for (String line : content.lines().toList())
		{
			++number;
			if (line.startsWith("### "))
				inRenameItem = EVALUATOR_SENSE.matcher(line).find() || CERTIFICATION_RENAME_ITEM.matcher(line).matches();
			if (inRenameItem)
				continue;
			for (String message : violations(line, text))
				messages.add(project.relativize(file) + ":" + number + ": " + message);
		}
		return messages;
	}

	/**
	 * Returns the violations of one line.
	 *
	 * @param line the line
	 * @param text {@code true} if the line is text, whose {@code voided} is scanned
	 * @return one message for each violation
	 */
	private static List<String> violations(String line, boolean text)
	{
		List<String> messages = new ArrayList<>();
		if (RECORDS_EARLIER.matcher(line).find())
			return messages;
		String checked = line;
		Matcher matcher = EVALUATOR_SENSE.matcher(checked);
		StringBuilder rest = new StringBuilder(checked);
		while (matcher.find())
		{
			messages.add(context(checked, matcher.start(), matcher.end()));
			rest.replace(matcher.start(), matcher.end(), " ".repeat(matcher.end() - matcher.start()));
		}
		if (text && OTHER_VOIDED.stream().noneMatch(line::contains))
		{
			Matcher voided = VOIDED.matcher(rest);
			while (voided.find())
				messages.add(context(checked, voided.start(), voided.end()));
		}
		return messages;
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
