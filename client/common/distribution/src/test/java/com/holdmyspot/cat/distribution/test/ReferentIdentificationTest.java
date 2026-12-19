package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;
import com.holdmyspot.cat.common.TemporaryDirectories;
import org.testng.annotations.Test;

/**
 * Tests that the bundled reply guidance has an agent identify what each phrase of a reply points to, whether the
 * phrase points to something that exists or to something that the agent invented, and does not have it explain a
 * phrase whose referent the reader can already identify.
 */
public final class ReferentIdentificationTest
{
	/**
	 * The bundled reply guidance, relative to the class path.
	 */
	private static final String REPLIES = "rules/include/common/write-clearly/replies.md";
	/**
	 * The guidance that has the agent identify what a phrase points to.
	 */
	private static final String IDENTIFY_FIRST = "When a phrase in your reply points to one particular thing, such as " +
		"\"the file's path\", \"that directory\", \"the report\", \"the credential file\" or \"the mapping\", the " +
		"reader must be able to tell which thing it is from the reply and from the user's own words.";

	/** Creates a test instance. */
	public ReferentIdentificationTest()
	{
	}

	/**
	 * Verifies that the reply guidance has an agent say which thing a possessive or definite phrase points to, where
	 * the reply first points to it, by its exact path or name and by what it is, and give the value that the reader
	 * needs when the reader is asked to act on the thing.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void particularThingIsIdentified() throws IOException
	{
		// Requirement: R-I142
		requireThat(bundled(), REPLIES).
			contains(IDENTIFY_FIRST + " Say which one where the reply first points to it: give its exact path or name " +
				"and say what it is.").
			contains("When you ask the reader to act on the thing, such as to allow a file's path in a setting, give " +
				"the value that the reader needs to act on, not a description of it.");
	}

	/**
	 * Verifies that the reply guidance has an agent say what a feature, test, file or step that it proposes or plans
	 * is and does in the sentence that first names it, besides saying that the name is new.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void proposedItemSaysWhatItIs() throws IOException
	{
		// Requirement: R-I143
		requireThat(bundled(), REPLIES).
			contains("never present such a name as a project term or build a further identifier on it. This includes " +
				"a feature, test, file or step that you propose or plan: the sentence that first names it says what it " +
				"is and what it does, because the reader cannot agree to work that they cannot picture.");
	}

	/**
	 * Verifies that the reply guidance adds nothing for a phrase whose referent an earlier sentence of the same
	 * reply, the user's own words within the last page, or the only thing of its kind that the reader has seen
	 * already identify, and counts a thing that the agent handled only in tool calls as not seen.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void identifiedReferentNeedsNothingAdded() throws IOException
	{
		// Requirement: R-I144
		requireThat(bundled(), REPLIES).
			contains("Add nothing when an earlier sentence of the same reply already identifies it, when the user " +
				"used that phrase for it within the last 4,000 characters, or when the reader has seen only one such " +
				"thing in this conversation, such as \"the build\" in a project with one build. A thing that you " +
				"handled only in tool calls was not seen.");
	}

	/**
	 * Verifies that the guidance is held once, by the reply guidance that the main agent receives at session start
	 * and that every other agent reads before it writes a response or a report, and that no other bundled rule
	 * repeats it.
	 *
	 * @throws IOException        if the bundled rules cannot be copied or read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void guidanceIsHeldOnceInTheReplyRule() throws IOException, URISyntaxException
	{
		// Requirement: R-I145
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path rules = cleanup.add(Files.createTempDirectory("cat-bundled-rules-"));
			BundledRules.copy(rules);
			List<String> holders = new ArrayList<>();
			try (Stream<Path> files = Files.walk(rules))
			{
				for (Path file : files.filter(Files::isRegularFile).toList())
				{
					String text = Files.readString(file).replaceAll("\\s+", " ");
					if (text.contains(IDENTIFY_FIRST))
						holders.add(rules.relativize(file).toString().replace('\\', '/'));
				}
			}
			requireThat(holders, "holders").isEqualTo(List.of("include/common/write-clearly/replies.md"));
		}
	}

	/**
	 * Reads the bundled reply guidance and collapses its whitespace so that a line break does not split an expected
	 * phrase.
	 *
	 * @return the rule's text
	 * @throws IOException if the rule cannot be read
	 */
	private static String bundled() throws IOException
	{
		List<URL> rules = Collections.list(ReferentIdentificationTest.class.getClassLoader().getResources(REPLIES));
		requireThat(rules, REPLIES).size().isEqualTo(1);
		try (InputStream in = rules.getFirst().openStream())
		{
			return new String(in.readAllBytes(), UTF_8).replaceAll("\\s+", " ");
		}
	}
}
