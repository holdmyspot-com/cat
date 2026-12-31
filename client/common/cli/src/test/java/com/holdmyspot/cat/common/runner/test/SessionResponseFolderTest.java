package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.RequestServer;
import com.holdmyspot.cat.common.runner.ResultsCopy;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.stream.Stream;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests where {@link SessionRequestAccess} puts a nested session's responses folder, what it refuses there, and what
 * the runner's other accesses to that folder leave alone.
 */
public final class SessionResponseFolderTest
{
	/**
	 * Creates the test fixture.
	 */
	public SessionResponseFolderTest()
	{
	}

	/**
	 * A nested session's responses folder lies one folder below the nested session's folder, so that a sandbox can let
	 * the session write the folder between them while it denies everything else around it.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	// Requirement: R-I323
	@Test
	public void responsesLieBelowResponseArea() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			NestedSession nestedSession = nestedSession(cleanup);
			SessionRequestAccess access = allow(nestedSession);

			Path responses = nestedSession.directory().resolve("response-area/responses");
			requireThat(access.responses(), "responses").isEqualTo(responses);
			requireThat(SessionRequestAccess.responsesDirectory(nestedSession), "responsesDirectory").
				isEqualTo(responses);
			requireThat(responses, "responses").isDirectory();
			requireThat(Files.exists(nestedSession.directory().resolve("responses")), "besideRequests").isFalse();
		}
	}

	/**
	 * A nested session whose responses folder lies beside its requests folder keeps its responses when it is resumed,
	 * in the folder's new place, and a path that a response holds into the old place stays as written.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	// Requirement: R-I323
	@Test
	public void allowingMovesOldResponses() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			NestedSession nestedSession = nestedSession(cleanup);
			Path earlier = Files.createDirectories(nestedSession.directory().resolve("responses/first"));
			// A response names its files by absolute path, escaped here for JSON on Windows
			String response = """
				{"transcript": "%s"}
				""".formatted(earlier.resolve("transcript.jsonl").toString().replace("\\", "\\\\"));
			Files.writeString(earlier.resolve("response.json"), response, UTF_8);

			allow(nestedSession);
			SessionRequestAccess resumed = allow(nestedSession);

			Path moved = resumed.responses().resolve("first/response.json");
			requireThat(Files.readString(moved, UTF_8), "response").isEqualTo(response);
			requireThat(Files.exists(nestedSession.directory().resolve("responses")), "besideRequests").isFalse();
		}
	}

	/**
	 * Returns the places of a nested session's folder at which the session could have put something else.
	 *
	 * @return each place with whether a link or a file lies there
	 */
	@DataProvider
	public Object[][] plantedEntries()
	{
		return new Object[][]
		{
			{"response-area", true},
			{"response-area", false},
			{"response-area/responses", true},
			{"response-area/responses", false},
			{"responses", true}
		};
	}

	/**
	 * A link or a file that lies where a folder of the responses belongs refuses the nested session by name, and nothing
	 * is created where the link leads.
	 *
	 * @param place the path in the nested session's folder
	 * @param link  {@code true} if a link lies there and {@code false} if a file does
	 * @throws IOException if the fixture cannot be created
	 */
	// Requirement: R-I323
	@Test(dataProvider = "plantedEntries")
	public void allowingRefusesPlantedEntry(String place, boolean link) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			NestedSession nestedSession = nestedSession(cleanup);
			Path outside = cleanup.add(Files.createTempDirectory("outside-"));
			Path planted = nestedSession.directory().resolve(place);
			Files.createDirectories(planted.getParent());
			if (link)
				Files.createSymbolicLink(planted, outside);
			else
				Files.writeString(planted, "planted", UTF_8);

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> allow(nestedSession));

			requireThat(refusal.getMessage(), "message").contains(planted.toString());
			try (Stream<Path> entries = Files.list(outside))
			{
				requireThat(entries.toList(), "outsideEntries").isEmpty();
			}
		}
	}

	/**
	 * A nested session that holds a responses folder in both places is refused, so that no response is lost.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	// Requirement: R-I323
	@Test
	public void allowingRefusesBothFolders() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			NestedSession nestedSession = nestedSession(cleanup);
			Path earlier = Files.createDirectories(nestedSession.directory().resolve("responses"));
			Files.createDirectories(nestedSession.directory().resolve("response-area/responses"));

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class,
				() -> allow(nestedSession));

			requireThat(refusal.getMessage(), "message").contains(earlier.toString());
		}
	}

	/**
	 * A command that knows only a nested session's requests folder reads what the runner states in the responses
	 * folder below the response area.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	// Requirement: R-I323
	@Test
	public void requestsFolderLeadsToResponses() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			SessionRequestAccess access = allow(nestedSession(cleanup));
			Files.writeString(access.responses().resolve(SessionRequestAccess.LIMITS_FILE), """
				{"format_version": 1, "requests_allowed": 0, "requests_used": 0, "runner_version": "1.2+build"}
				""", UTF_8);

			requireThat(SessionRequestAccess.runnerVersion(access.requests()), "runnerVersion").
				isEqualTo(Optional.of("1.2+build"));
		}
	}

	/**
	 * The request server leaves the folder that holds the responses out of the trees that a request carries.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	// Requirement: R-I323
	@Test
	public void requestsLeaveOutResponseArea() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			NestedSession nestedSession = nestedSession(cleanup);
			Path responses = allow(nestedSession).responses();

			requireThat(RequestServer.ownEntries(nestedSession.directory()), "ownEntries").
				contains(responses.getParent());
		}
	}

	/**
	 * A results copy of a nested session holds its responses and leaves out a link that the session planted in the folder
	 * that holds them.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	// Requirement: R-I323
	@Test
	public void resultsCopyHoldsResponses() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			NestedSession nestedSession = nestedSession(cleanup);
			Path responses = allow(nestedSession).responses();
			Path response = Files.createDirectories(responses.resolve("first")).resolve("response.json");
			Files.writeString(response, "{}", UTF_8);
			Path link = plantLink(cleanup, responses.resolveSibling("planted"));
			Path copy = cleanup.add(Files.createTempDirectory("copy-")).resolve("session");

			ResultsCopy.copy(nestedSession.directory(), copy);

			requireThat(copy.resolve(nestedSession.directory().relativize(response)), "copiedResponse").isRegularFile();
			requireThat(Files.exists(copy.resolve(nestedSession.directory().relativize(link)), NOFOLLOW_LINKS),
				"copiedLink").isFalse();
		}
	}

	/**
	 * Deleting a nested session removes a link that the session planted in the folder that holds its responses, and
	 * nothing of what the link leads to.
	 *
	 * @throws IOException if the fixture cannot be created
	 */
	// Requirement: R-I323
	@Test
	public void deletionFollowsNoPlantedLink() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			NestedSession nestedSession = nestedSession(cleanup);
			Path responses = allow(nestedSession).responses();
			Path link = plantLink(cleanup, responses.resolveSibling("planted"));
			Path kept = link.toRealPath().resolve("kept");

			NestedSessionManager.deleteSessionFolder(nestedSession.directory());

			requireThat(Files.exists(link, NOFOLLOW_LINKS), "linkRemains").isFalse();
			requireThat(kept, "kept").isRegularFile();
		}
	}

	/**
	 * Creates the folder of a nested session.
	 *
	 * @param cleanup removes the folder
	 * @return the nested session
	 * @throws IOException if the folder cannot be created
	 */
	private static NestedSession nestedSession(TemporaryDirectories cleanup) throws IOException
	{
		Path directory = cleanup.add(Files.createTempDirectory("session-responses-"));
		return new NestedSession("codex", "11111111-1111-1111-1111-111111111111", directory.toRealPath());
	}

	/**
	 * Puts a link to a new folder that holds one file at a path.
	 *
	 * @param cleanup removes the folder
	 * @param link    the path of the link
	 * @return the link
	 * @throws IOException if the folder or the link cannot be created
	 */
	private static Path plantLink(TemporaryDirectories cleanup, Path link) throws IOException
	{
		Path outside = cleanup.add(Files.createTempDirectory("outside-"));
		Files.writeString(outside.resolve("kept"), "kept", UTF_8);
		return Files.createSymbolicLink(link, outside);
	}

	/**
	 * Gives a nested session's harness session its access.
	 *
	 * @param nestedSession the nested session
	 * @return the access
	 * @throws IOException if the access cannot be given
	 */
	private static SessionRequestAccess allow(NestedSession nestedSession) throws IOException
	{
		return SessionRequestAccess.allowing(nestedSession, nestedSession.directory(), 0, Platform.current(),
			SessionRequestAccess.Shell.POSIX).orElseThrow();
	}
}
