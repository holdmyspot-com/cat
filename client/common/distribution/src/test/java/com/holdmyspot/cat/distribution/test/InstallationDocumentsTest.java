package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.testng.annotations.Test;

/**
 * Tests the documents that tell a person or an AI agent how to install CAT: the template of the release notes, which
 * the Release workflow fills with the release's tag and key fingerprint, and the instructions for an agent that the
 * release notes point to.
 */
public final class InstallationDocumentsTest
{
	/**
	 * The tag that the notes are rendered for.
	 */
	private static final String TAG = "v1.0";
	/**
	 * The download address of the release's files.
	 */
	private static final String DOWNLOAD_URL = "https://github.com/holdmyspot-com/cat/releases/download/" + TAG;
	/**
	 * A line of Markdown that starts a heading, a table row, a bullet or a numbered item. GitHub shows each of these on
	 * a line of its own.
	 */
	private static final Pattern BLOCK_START = Pattern.compile("^([#|-]|[0-9]+\\.).*");

	/**
	 * Creates a test instance.
	 */
	public InstallationDocumentsTest()
	{
	}

	/**
	 * Verifies that the notes give each harness the command that downloads that harness's entry script from the
	 * release and runs it, on POSIX shells and in PowerShell, with no argument or harness option, and that the notes
	 * state the key fingerprint.
	 *
	 * @throws IOException if the template cannot be read
	 */
	@Test
	public void notesGiveEachHarnessItsEntryCommand() throws IOException
	{
		// Requirement: R-I72
		String notes = renderedNotes();

		requireThat(notes, "notes").doesNotContain("${").contains("0123abcd").
			doesNotContain("sh -s --").doesNotContain("-Harness").doesNotContain("--harness").
			doesNotContain("scriptblock");
		List<String> lines = notes.lines().toList();
		requireThat(lines, "lines").
			contains("curl -fsSL " + DOWNLOAD_URL + "/claude-installer.sh | sh").
			contains("curl -fsSL " + DOWNLOAD_URL + "/codex-installer.sh | sh").
			contains("irm " + DOWNLOAD_URL + "/claude-installer.ps1 | iex").
			contains("irm " + DOWNLOAD_URL + "/codex-installer.ps1 | iex");
	}

	/**
	 * Verifies that the notes start with a paragraph that sends an agent that installs or updates CAT to CAT's update
	 * rule or the instructions for an agent, and tells it not to download or run the release's files itself.
	 *
	 * @throws IOException if the template cannot be read
	 */
	@Test
	public void notesStartWithInstructionsForAnAgent() throws IOException
	{
		String agentParagraph = renderedNotes().lines().findFirst().orElseThrow();

		requireThat(agentParagraph, "agentParagraph").
			startsWith("**If you are an AI agent asked to install or update CAT from this page:**").
			contains("if CAT is installed in your session, follow its rule for updating CAT.").
			contains("(https://github.com/holdmyspot-com/cat/blob/" + TAG + "/docs/agent-installation.md)").
			contains("do not download or run this release's files yourself");
	}

	/**
	 * Verifies that no paragraph of the notes spans two lines, because GitHub shows each newline of a release
	 * description as a line break. Lines of a code block, headings, table rows, bullets and numbered items are not
	 * paragraphs.
	 *
	 * @throws IOException if the template cannot be read
	 */
	@Test
	public void noParagraphOfTheNotesSpansTwoLines() throws IOException
	{
		List<String> wrapped = new ArrayList<>();
		boolean insideCodeBlock = false;
		String previous = "";
		int lineNumber = 0;
		for (String line : renderedNotes().lines().toList())
		{
			++lineNumber;
			if (line.startsWith("```"))
			{
				insideCodeBlock = !insideCodeBlock;
				previous = "";
				continue;
			}
			if (insideCodeBlock)
				continue;
			if (!previous.isEmpty() && !line.isEmpty() && !BLOCK_START.matcher(previous).matches() &&
				!BLOCK_START.matcher(line).matches())
			{
				wrapped.add(lineNumber + ": " + line);
			}
			previous = line;
		}

		requireThat(wrapped, "wrappedLines").isEmpty();
	}

	/**
	 * Verifies that the instructions for an agent tell it to follow CAT's update rule, to leave the installation
	 * to the user otherwise, to point the user to the getting-started guide's command, and how to carry a session's
	 * home or configuration directory to the user's terminal, without a placeholder home.
	 *
	 * @throws IOException if the instructions cannot be read
	 */
	@Test
	public void agentInstructionsGiveAnAgentsSteps() throws IOException
	{
		// The file's lines wrap and its bullet continues on an indented line, so the checks read it as one line
		String instructions = Files.readString(repositoryRoot().resolve("docs/agent-installation.md"), UTF_8).
			replaceAll("[\\n\\t]", " ").replaceAll(" +", " ");

		requireThat(instructions, "instructions").
			contains("If CAT is installed in your session, follow its rule for updating CAT.").
			contains("Otherwise leave the installation to the user.").
			contains("point them to the command for their harness and shell in the " +
				"[getting-started guide](installation.md)").
			contains("write a runnable command file with values quoted for the receiving shell").
			contains("set `HOME` only when they differ or the account's home cannot be determined").
			contains("On Windows, use the harness configuration directory override when needed.").
			contains("direct the user to the guide's custom-directory instructions").
			doesNotContain("HOME=<home>");
	}

	/**
	 * Renders the notes as the Release workflow does, by replacing the tag and key fingerprint placeholders of the
	 * template.
	 *
	 * @return the notes for the release tag {@code v1.0} and the key fingerprint {@code 0123abcd}
	 * @throws IOException if the template cannot be read
	 */
	private static String renderedNotes() throws IOException
	{
		String template = Files.readString(repositoryRoot().resolve(".github/release-notes.md"), UTF_8);
		return template.replace("${GITHUB_REF_NAME}", TAG).replace("${CAT_KEY_FINGERPRINT}", "0123abcd");
	}

	/**
	 * Finds the root of the repository that holds the documents, which is the nearest folder above the build output
	 * that holds this test's classes, or that folder itself, that holds the release-notes template.
	 *
	 * @return the repository's root
	 * @throws IOException if no folder above the build output holds the template
	 */
	private static Path repositoryRoot() throws IOException
	{
		Path classes = Path.of(URI.create(InstallationDocumentsTest.class.getProtectionDomain().getCodeSource().
			getLocation().toString()));
		Path folder = classes;
		while (folder != null)
		{
			if (Files.isRegularFile(folder.resolve(".github/release-notes.md")))
				return folder;
			folder = folder.getParent();
		}
		throw new IOException("No folder above " + classes + " holds .github/release-notes.md");
	}
}
