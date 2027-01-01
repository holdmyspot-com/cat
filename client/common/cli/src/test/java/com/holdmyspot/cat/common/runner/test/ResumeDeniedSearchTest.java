package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.CatDenials;
import com.holdmyspot.cat.common.runner.LaunchDenials;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests how a resume searches for what the sandbox of the session that asks for it denies reading.
 */
public final class ResumeDeniedSearchTest
{
	/**
	 * The outcome of a resume that goes ahead.
	 */
	private static final String ACCEPTED = "accepted";

	/**
	 * Lists the ways in which the asking session can make a name below a folder that its sandbox denies it count: by a
	 * record that says a launch let the session read it, by a {@code --deny-read} of the resume, by a
	 * {@code --cat-deny-read} of the resume against a record that it changed, and by a record that says every launch
	 * denied it, or did not deny it only because nothing was there while the session's copy holds a file at its place.
	 *
	 * @return the way, and whether the resume goes ahead
	 */
	@DataProvider(name = "namesBelowDeniedFolder")
	public Object[][] namesBelowDeniedFolder()
	{
		return new Object[][]
		{
			{"reallowedInRecord", false},
			{"denyRead", false},
			{"catDenyRead", true},
			{"deniedInRecord", false},
			{"absentInRecord", false}
		};
	}

	/**
	 * Verifies that a resume ends the same way, with the same message, whether the one file in a folder that the asking
	 * session's sandbox denies it has the name that the asking session names or another one, so that the asking session
	 * cannot learn which files are there.
	 *
	 * @param way      how the asking session names the file
	 * @param accepted whether the resume goes ahead
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "namesBelowDeniedFolder")
	public void answersSameForAnyNameBelow(String way, boolean accepted) throws IOException
	{
		try (TemporaryDirectories scope = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = scope.add(Files.createTempDirectory(jvm.temporaryDirectory(), "resume-search-")).toRealPath();
			Path source = Files.createDirectory(root.resolve("source"));
			// Only a denial inside the project's source folder has places in the session's copy of it
			Path parent = root;
			if (way.equals("absentInRecord"))
				parent = source;
			Path denied = Files.createDirectory(parent.resolve("private"));
			Path other = Files.writeString(denied.resolve("other.txt"), "a key\n", UTF_8);
			Path guess = denied.resolve("guess.key");
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("results"),
				Clock.systemUTC(), Yielding.fileReplacer());
			NestedSession session = manager.create("harness");
			Path project = session.directory().resolve("project");
			TestRepositories.initialize(project, root.resolve("no-excludes"));
			List<Path> namedReads = List.of();
			CatDenials catDenials = CatDenials.NONE;
			switch (way)
			{
				case "reallowedInRecord" -> manager.recordDeniedAtStart(session, List.of(), List.of(denied), List.of(),
					List.of(), List.of(guess), true);
				case "denyRead" ->
				{
					manager.recordDeniedAtStart(session, List.of(), List.of(), List.of(), List.of(), List.of(), true);
					namedReads = List.of(guess);
				}
				case "catDenyRead" ->
				{
					writeRecordOfDenial(session, denied);
					catDenials = new CatDenials(List.of(guess), List.of());
				}
				case "deniedInRecord" -> manager.recordDeniedAtStart(session, List.of(guess), List.of(), List.of(),
					List.of(), List.of(), true);
				case "absentInRecord" ->
				{
					manager.recordDeniedAtStart(session, List.of(), List.of(guess), List.of(), List.of(), List.of(), true);
					Path copied = Files.createDirectory(project.resolve("private"));
					Files.writeString(copied.resolve("guess.key"), "the session's own file\n", UTF_8);
				}
				default -> throw new AssertionError(way);
			}

			String missing = resume(manager, session, source, denied, namedReads, catDenials);
			Files.move(other, guess);
			String existing = resume(manager, session, source, denied, namedReads, catDenials);

			requireThat(existing, "existing").isEqualTo(missing);
			requireThat(existing.equals(ACCEPTED), "accepted").isEqualTo(accepted);
		}
	}

	/**
	 * Writes a session's record of denials as an asking session that can write the session's folder can change it: every
	 * launch denied a folder, and no launch is said to have hidden anything.
	 *
	 * @param session the nested session
	 * @param denied  the folder
	 * @throws IOException if the record cannot be written
	 */
	private static void writeRecordOfDenial(NestedSession session, Path denied) throws IOException
	{
		JsonMapper json = JsonMapper.builder().build();
		ObjectNode content = json.createObjectNode().put("format_version", 1).put("enforces_reads", true);
		content.putArray("paths").add(denied.toString());
		for (String list : List.of("absent_paths", "hidden_paths", "readable_paths", "reallowed_paths"))
			content.putArray(list);
		Files.writeString(session.directory().resolve("control/denied-reads.json"), json.writeValueAsString(content),
			UTF_8);
	}

	/**
	 * Asks to resume a session for an asking session whose sandbox denies it reading a folder.
	 *
	 * @param manager    the manager of the session
	 * @param session    the nested session
	 * @param source     the folder that the session's project was copied from
	 * @param denied     the folder
	 * @param namedReads the paths that the resume's {@code --deny-read} names
	 * @param catDenials the denials of CAT's options
	 * @return {@link #ACCEPTED}, or the message of the refusal
	 * @throws IOException if the search fails
	 */
	private static String resume(NestedSessionManager manager, NestedSession session, Path source, Path denied,
		List<Path> namedReads, CatDenials catDenials) throws IOException
	{
		ParentPolicy asking = new ParentPolicy(true, List.of(), List.of(), List.of(denied), List.of(), HostAccess.ALL,
			false, List.of());
		LaunchDenials launchDenials = LaunchDenials.of(namedReads, catDenials, asking, session.directory());
		List<Path> opened = launchDenials.findOpened(session.directory(), List.of(), List.of());
		String home = source.resolveSibling("user-home").toString();
		try
		{
			manager.requireNewPolicyReadsNotCopied(session, source, null, launchDenials, opened, true);
			manager.requireDeniedNotInRepository(session, source, null, namedReads, List.of(), catDenials, opened,
				launchDenials, true, Map.of("PATH", System.getenv("PATH"), "HOME", home, "USERPROFILE", home),
				Yielding.executableFiles());
			return ACCEPTED;
		}
		catch (SessionRefusedException e)
		{
			return e.getMessage();
		}
	}
}
