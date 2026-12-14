package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.testng.annotations.Test;

/**
 * Tests the structure of the eager rule-routing index: each direct route ends with a comment marker that names why the
 * route is always read, and no other paragraph carries a marker.
 * <p>
 * A direct route is a paragraph of the index's Guidance section, before its first subsection, that names a rule file.
 * Its marker is the paragraph's last line, {@code <!-- eager: reason -->}.
 */
public final class EagerRouteReasonTest
{
	/**
	 * The reasons that justify a route in the eager index.
	 */
	private static final List<String> REASONS = List.of("reply", "conversation-state", "literal-command",
		"backward-design");
	/**
	 * Matches a line that is a marker, capturing its reason.
	 */
	private static final Pattern MARKER_LINE = Pattern.compile("<!-- eager: (.*?) -->");
	/**
	 * Matches a marker anywhere in a text.
	 */
	private static final Pattern MARKER_ANYWHERE = Pattern.compile("<!--\\s*eager:");
	/**
	 * Matches the start of the first subsection of the Guidance section.
	 */
	private static final Pattern SUBSECTION = Pattern.compile("^### ", Pattern.MULTILINE);
	/**
	 * The heading that starts the Guidance section.
	 */
	private static final String GUIDANCE = "## Guidance";

	/**
	 * Verifies that each direct route of the committed eager index ends with a marker that names a listed reason, and
	 * that no other paragraph carries a marker.
	 *
	 * @throws IOException        if the bundled rules cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void everyDirectRouteNamesAReason() throws IOException, URISyntaxException
	{
		// Requirement: R-I170
		requireReasons(RuleRoutingText.load().eagerText);
	}

	/**
	 * Verifies that a marker whose reason is not listed is rejected.
	 */
	@Test(expectedExceptions = IllegalArgumentException.class,
		expectedExceptionsMessageRegExp = "(?s).*because-i-said-so.*")
	public void unknownReasonIsRejected()
	{
		// Requirement: R-I170
		String text = """
			## Guidance

			When a task needs it, lazy load `../include/common/example.md`.
			<!-- eager: because-i-said-so -->
			""";
		requireReasons(text);
	}

	/**
	 * Requires that every direct route of an eager index ends with a marker that names a listed reason, and that no
	 * other paragraph carries a marker.
	 *
	 * @param text the text of the eager index
	 * @throws NullPointerException     if {@code text} is null
	 * @throws IllegalArgumentException if a direct route has no marker, a marker is not the last line of its
	 *                                  paragraph, a marker's reason is not listed, or a paragraph that is not a direct
	 *                                  route carries a marker
	 */
	private static void requireReasons(String text)
	{
		requireThat(text, "text").isNotNull();
		List<String> problems = new ArrayList<>();
		for (String paragraph : directRouteParagraphs(text))
		{
			List<String> lines = paragraph.lines().toList();
			Matcher ending = MARKER_LINE.matcher(lines.getLast());
			boolean hasMarker = ending.matches();
			String body = paragraph;
			if (hasMarker)
				body = String.join("\n", lines.subList(0, lines.size() - 1));
			String label = "The paragraph that starts \"" + lines.getFirst() + "\"";
			if (MARKER_ANYWHERE.matcher(body).find())
				problems.add(label + " holds a marker that is not its last line");
			boolean namesRule = RuleRoutingText.TARGET.matcher(body).find();
			if (namesRule && !hasMarker)
				problems.add(label + " names a rule file and has no marker");
			else if (!namesRule && hasMarker)
				problems.add(label + " names no rule file and has a marker");
			else if (hasMarker && !REASONS.contains(ending.group(1)))
				problems.add(label + " names the reason \"" + ending.group(1) + "\", which is not one of " + REASONS);
		}
		requireThat(problems, "problems").isEmpty();
	}

	/**
	 * Returns the paragraphs of the Guidance section that precede its first subsection.
	 *
	 * @param text the text of the eager index
	 * @return the paragraphs, each stripped
	 * @throws IllegalArgumentException if {@code text} has no Guidance section
	 */
	private static List<String> directRouteParagraphs(String text)
	{
		int start = text.indexOf(GUIDANCE);
		requireThat(start, "start").isNotNegative();
		String section = text.substring(start + GUIDANCE.length());
		Matcher subsection = SUBSECTION.matcher(section);
		if (subsection.find())
			section = section.substring(0, subsection.start());
		List<String> result = new ArrayList<>();
		for (String paragraph : section.split("\\n\\s*\\n"))
		{
			String stripped = paragraph.strip();
			if (!stripped.isEmpty())
				result.add(stripped);
		}
		return result;
	}
}
