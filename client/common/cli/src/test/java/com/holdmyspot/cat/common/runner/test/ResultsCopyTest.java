package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.StandardOpenOption.APPEND;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.runner.CopyProgress;
import com.holdmyspot.cat.common.runner.NestedSession;
import com.holdmyspot.cat.common.runner.NestedSessionManager;
import com.holdmyspot.cat.common.runner.ResultsCopy;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.UserPrincipal;
import java.time.Clock;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the turn-evidence and final results copy boundaries.
 */
public final class ResultsCopyTest
{
	/**
	 * Verifies that normal results exclude the runner's private recovery snapshot and its staging directory.
	 *
	 * @throws IOException if fixture files cannot be created or copied
	 */
	@Test
	public void excludesPrivateTrialSnapshot() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("kept-private-copy-"));
			Path source = Files.createDirectory(root.resolve("source"));
			Path target = root.resolve("target");
			Files.writeString(Files.createDirectory(source.resolve("project")).resolve("file"), "results");
			Files.writeString(Files.createDirectory(source.resolve("retained-turn")).resolve("snapshot.json"), "{}");
			Files.createDirectory(source.resolve(".retained-turn-in-progress"));

			ResultsCopy.Result copied = ResultsCopy.copy(source, target);

			requireThat(copied.incomplete(), "incomplete").isEmpty();
			requireThat(Files.readString(target.resolve("project/file")), "project").isEqualTo("results");
			requireThat(Files.exists(target.resolve("retained-turn")), "retainedSnapshot").isFalse();
			requireThat(Files.exists(target.resolve(".retained-turn-in-progress")), "retainedStaging").isFalse();
		}
	}

	/**
	 * Creates the test fixture.
	 */
	public ResultsCopyTest()
	{
	}

	/**
	 * Verifies that final copies leave private slots with the runner and publish the requested sessions' evidence.
	 *
	 * @throws IOException if fixture files cannot be created or copied
	 */
	@Test
	public void resultsExcludePrivateSlots() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "private-slots-copy-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("runtime"),
				Clock.systemUTC(), Yielding.fileReplacer()).withFixedSlotId("s-1");
			NestedSession session = manager.create("harness");
			Path source = session.directory();
			Path project = source.resolve("project");
			Files.writeString(Files.createDirectories(project.resolve("slots")).resolve("marker"), "project file");
			Files.writeString(Files.createDirectories(source.resolve("slots/allowed/1")).resolve("marker"), "grant");
			Files.writeString(Files.createDirectories(source.resolve("slots/d1/codex/s-1/home")).resolve("login"),
				"private file");
			Path response = Files.createDirectories(source.resolve("responses/request-id"));
			Files.writeString(response.resolve("response.json"), "response");
			Files.writeString(Files.createDirectories(response.resolve("results-copy/artifacts")).resolve("receipt.json"),
				"requested session evidence");
			manager.markCompleted(session);

			Path brokerCopy = root.resolve("broker-copy");
			Path requesterCopy = root.resolve("requester-copy");
			requireThat(ResultsCopy.copy(source, brokerCopy).incomplete(), "brokerCopy").isEmpty();
			requireThat(ResultsCopy.copy(source, requesterCopy, "kept-1", project).incomplete(), "requesterCopy").
				isEmpty();
			for (Path copy : List.of(brokerCopy, requesterCopy))
			{
				requireThat(Files.exists(copy.resolve("slots")), "privateSlots").isFalse();
				requireThat(Files.readString(copy.resolve("project/slots/marker")), "projectFile").isEqualTo("project file");
				requireThat(Files.readString(copy.resolve("responses/request-id/response.json")), "response").
					isEqualTo("response");
				Path receipt = copy.resolve("responses/request-id/results-copy/artifacts/receipt.json");
				requireThat(Files.readString(receipt), "receipt").isEqualTo("requested session evidence");
			}
			Path privateSlots = source.resolve("slots");
			if (PortableFiles.hasModes(privateSlots))
			{
				Set<java.nio.file.attribute.PosixFilePermission> permissions =
					Files.getPosixFilePermissions(privateSlots);
				try
				{
					denyReading(privateSlots);
					ResultsCopy.Result protectedCopy = ResultsCopy.copy(source, root.resolve("protected-copy"));
					requireThat(protectedCopy.incomplete(), "protectedCopy").isEmpty();
				}
				finally
				{
					Files.setPosixFilePermissions(privateSlots, permissions);
				}
			}
		}
	}

	/**
	 * Verifies that turn copies replace only project and transcript evidence while an unrelated transcript stays open.
	 *
	 * @throws IOException if fixture files cannot be created or copied
	 */
	@Test
	public void copiesOnlyTurnEvidenceAndProjects() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("kept-turn-copy-"));
			Path source = Files.createDirectories(root.resolve("source"));
			Path target = Files.createDirectories(root.resolve("target"));
			Files.writeString(Files.createDirectories(source.resolve("project")).resolve("marker"), "project-one");
			Files.writeString(Files.createDirectories(source.resolve("initial-project")).resolve("marker"), "initial-one");
			Files.writeString(Files.createDirectories(source.resolve("home")).resolve("login"), "secret");
			Path sourceTranscripts = Files.createDirectories(source.resolve("artifacts/session-transcripts/subagents"));
			Files.writeString(sourceTranscripts.getParent().resolve("rollout-root.jsonl"), "root-one\n");
			Files.writeString(sourceTranscripts.resolve("rollout-child.jsonl"), "child-one\n");
				Files.writeString(Files.createDirectories(source.resolve("artifacts")).
					resolve("transcript.jsonl"), "source-cat-transcript\n");
			Files.writeString(source.resolve("artifacts/receipt.json"), "receipt");
			Files.writeString(Files.createDirectories(target.resolve("project")).resolve("stale"), "stale");
			Files.writeString(Files.createDirectories(target.resolve("initial-project")).resolve("stale"), "stale");
				Files.writeString(Files.createDirectories(target.resolve("artifacts/session-transcripts")).
					resolve("stale.jsonl"), "stale");
			Files.writeString(target.resolve("artifacts/transcript.jsonl"), "open-cat-transcript");
			Files.writeString(target.resolve("artifacts/unrelated.json"), "unrelated");
			Files.writeString(Files.createDirectories(target.resolve("home")).resolve("login"), "target-secret");
			try (var openTranscript = Files.newBufferedWriter(target.resolve("artifacts/transcript.jsonl"), APPEND))
			{
				ResultsCopy.copyTurn(source, target);
				openTranscript.write("-still-open");
				openTranscript.flush();

				requireThat(Files.readString(target.resolve("project/marker")), "project").isEqualTo("project-one");
				requireThat(Files.readString(target.resolve("initial-project/marker")), "initialProject").
					isEqualTo("initial-one");
				requireThat(Files.readString(target.resolve("artifacts/session-transcripts/rollout-root.jsonl")),
					"rootTranscript").isEqualTo("root-one\n");
				requireThat(Files.readString(target.resolve("artifacts/session-transcripts/subagents/rollout-child.jsonl")),
					"childTranscript").isEqualTo("child-one\n");
				requireThat(Files.exists(target.resolve("project/stale")), "staleProject").isFalse();
				requireThat(Files.exists(target.resolve("artifacts/session-transcripts/stale.jsonl")), "staleTranscript").
					isFalse();
				requireThat(Files.readString(target.resolve("artifacts/transcript.jsonl")), "catTranscript").
					isEqualTo("open-cat-transcript-still-open");
				requireThat(Files.readString(target.resolve("artifacts/unrelated.json")), "unrelatedArtifact").
				isEqualTo("unrelated");
				requireThat(Files.readString(target.resolve("home/login")), "targetHome").isEqualTo("target-secret");

				Files.delete(sourceTranscripts.resolve("rollout-child.jsonl"));
				Files.writeString(sourceTranscripts.getParent().resolve("rollout-root.jsonl"), "root-two\n");
				ResultsCopy.copyTurn(source, target);
				requireThat(Files.readString(target.resolve("artifacts/session-transcripts/rollout-root.jsonl")),
					"refreshedRoot").isEqualTo("root-two\n");
				requireThat(Files.exists(target.resolve("artifacts/session-transcripts/subagents/rollout-child.jsonl")),
					"removedChild").isFalse();
			}
		}
	}

	/**
	 * Verifies that the served turn carries the selected directory's link text and replaces it on the next turn.
	 *
	 * @throws IOException if fixture or copy I/O fails
	 */
	@Test
	public void forwardsSelectedTurnLinkDeclarations() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("turn-link-declarations-"));
			Path source = Files.createDirectory(root.resolve("source"));
			Path draft = Files.createDirectories(source.resolve("project/draft/workspace"));
			Files.writeString(draft.resolve("report.md"), "ready");
			Path latest = draft.resolve("latest");
			Files.createSymbolicLink(latest, Path.of("report.md"));
			Files.createSymbolicLink(source.resolve("project/other"), Path.of("draft"));
			Path published = root.resolve("published");
			Path forwarded = root.resolve("forwarded");
			Path declaration = Path.of("project-link-declarations/draft/workspace/latest");

			ResultsCopy.copyTurn(source, published, Path.of("draft"));
			ResultsCopy.copyTurn(published, forwarded);
			requireThat(Files.readString(forwarded.resolve(declaration)), "targetText").isEqualTo("report.md");
			requireThat(Files.exists(forwarded.resolve("project-link-declarations/other")), "unrelatedRecord").
				isFalse();
			requireThat(Files.isSymbolicLink(forwarded.resolve("project/draft/workspace/latest")), "liveLink").
				isFalse();

			Files.delete(latest);
			ResultsCopy.copyTurn(source, published, Path.of("draft"));
			ResultsCopy.copyTurn(published, forwarded);
			requireThat(Files.exists(forwarded.resolve(declaration)), "staleDeclaration").isFalse();
		}
	}

	/**
	 * Verifies that cleanup removes only turn copies and permits the subsequent full results copy.
	 *
	 * @throws IOException if fixture files cannot be created or copied
	 */
	@Test
	public void deletesOnlyTurnCopies() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("kept-turn-delete-"));
			Path source = Files.createDirectories(root.resolve("source"));
			Path target = Files.createDirectories(root.resolve("target"));
			Files.writeString(Files.createDirectories(source.resolve("project")).resolve("marker"), "final-project");
			Files.writeString(Files.createDirectories(source.resolve("initial-project")).resolve("marker"),
				"final-initial");
			Files.writeString(Files.createDirectories(source.resolve("artifacts")).resolve("result.jsonl"), "result\n");
			Files.writeString(Files.createDirectories(target.resolve("project")).resolve("marker"), "turn-project");
			Files.writeString(Files.createDirectories(target.resolve("initial-project")).resolve("marker"),
				"turn-initial");
				Files.writeString(Files.createDirectories(target.resolve("artifacts/session-transcripts")).
					resolve("rollout.jsonl"), "turn-transcript");
			Files.writeString(target.resolve("artifacts/transcript.jsonl"), "cat-open");
			Files.writeString(target.resolve("artifacts/unrelated.json"), "unrelated");
			try (var openTranscript = Files.newBufferedWriter(target.resolve("artifacts/transcript.jsonl"), APPEND))
			{
				ResultsCopy.deleteTurnCopies(target);
				openTranscript.write("-continued");
				openTranscript.flush();

				requireThat(Files.exists(target.resolve("project")), "projectRemoved").isFalse();
				requireThat(Files.exists(target.resolve("initial-project")), "initialRemoved").isFalse();
				requireThat(Files.exists(target.resolve("artifacts/session-transcripts")), "transcriptsRemoved").
					isFalse();
				requireThat(Files.isDirectory(target.resolve("artifacts")), "artifactsKept").isTrue();
				requireThat(Files.readString(target.resolve("artifacts/transcript.jsonl")), "catTranscript").
					isEqualTo("cat-open-continued");
				requireThat(Files.readString(target.resolve("artifacts/unrelated.json")), "unrelatedArtifact").
				isEqualTo("unrelated");

				// The full copy that follows in a requester's results folder keeps the session's ID and takes a folder that
				// already exists
				ResultsCopy.Result result = ResultsCopy.copy(source, target, "kept-1", root.resolve("requested"));
				requireThat(result.incomplete(), "fullCopy").isEmpty();
				requireThat(Files.readString(target.resolve("project/marker")), "finalProject").
					isEqualTo("final-project");
				requireThat(Files.readString(target.resolve("artifacts/result.jsonl")), "finalArtifact").
					isEqualTo("result\n");
			}
		}
	}

	/**
	 * Supplies the folders of a turn copy that the next copy of a turn replaces.
	 *
	 * @return each folder relative to the turn copy
	 */
	@DataProvider
	public Object[][] replacedTurnFolders()
	{
		return new Object[][]
		{
			{"project"},
			{"initial-project"},
			{"artifacts/session-transcripts"},
			{"project-link-declarations"}
		};
	}

	/**
	 * Verifies that a requester's copy of a turn removes a link that lies in place of a folder that it replaces, leaves
	 * what the link leads to as it is, and copies into a folder of its own.
	 *
	 * @param linked the replaced folder, relative to the requester's copy
	 * @throws IOException if fixture files cannot be created or copied
	 */
	@Test(dataProvider = "replacedTurnFolders")
	public void copiesTurnOverLinkedFolder(String linked) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("linked-turn-folder-"));
			Path source = Files.createDirectory(root.resolve("source"));
			Files.writeString(Files.createDirectories(source.resolve(linked)).resolve("marker"), "turn");
			Path other = Files.createDirectory(root.resolve("other"));
			Files.writeString(other.resolve("kept"), "kept");
			Path target = Files.createDirectory(root.resolve("target"));
			Path link = target.resolve(linked);
			Files.createDirectories(link.getParent());
			Files.createSymbolicLink(link, other);

			List<String> skipped = ResultsCopy.copyTurn(source, target);

			requireThat(skipped, "skipped").isEmpty();
			requireThat(Files.isSymbolicLink(link), "isLink").isFalse();
			requireThat(Files.readString(link.resolve("marker")), "marker").isEqualTo("turn");
			requireThat(regularFiles(other), "otherFiles").isEqualTo(List.of("kept"));
		}
	}

	/**
	 * Verifies that the removal of a requester's turn copies removes a link that lies in place of one of them and leaves
	 * what the link leads to as it is.
	 *
	 * @param linked the replaced folder, relative to the requester's copy
	 * @throws IOException if fixture files cannot be created or removed
	 */
	@Test(dataProvider = "replacedTurnFolders")
	public void deletesLinkInPlaceOfTurnCopy(String linked) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("linked-turn-delete-"));
			Path other = Files.createDirectory(root.resolve("other"));
			Files.writeString(other.resolve("kept"), "kept");
			Path target = Files.createDirectory(root.resolve("target"));
			Path link = target.resolve(linked);
			Files.createDirectories(link.getParent());
			Files.createSymbolicLink(link, other);

			ResultsCopy.deleteTurnCopies(target);

			requireThat(Files.exists(link, LinkOption.NOFOLLOW_LINKS), "linkExists").isFalse();
			requireThat(regularFiles(other), "otherFiles").isEqualTo(List.of("kept"));
		}
	}

	/**
	 * Supplies the folders of a turn copy that a copy of a turn writes into without replacing them.
	 *
	 * @return each folder relative to the turn copy, empty for the turn copy itself
	 */
	@DataProvider
	public Object[][] turnCopyParents()
	{
		return new Object[][]{{""}, {"artifacts"}};
	}

	/**
	 * Verifies that neither a requester's copy of a turn nor the removal of its turn copies goes through a link in place
	 * of the requester's copy or of a folder that holds a copy of a turn, and that both fail naming the link.
	 *
	 * @param linked the linked folder, relative to the requester's copy
	 * @throws IOException if fixture files cannot be created or read
	 */
	@Test(dataProvider = "turnCopyParents")
	public void refusesLinkedTurnCopyParent(String linked) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("linked-turn-parent-"));
			Path source = Files.createDirectory(root.resolve("source"));
			Files.writeString(Files.createDirectories(source.resolve("project")).resolve("marker"), "turn");
			Path other = Files.createDirectory(root.resolve("other"));
			Files.writeString(Files.createDirectory(other.resolve("project")).resolve("kept"), "kept");
			Files.writeString(Files.createDirectory(other.resolve("session-transcripts")).resolve("kept"), "kept");
			Path link = root.resolve("target").resolve(linked);
			Files.createDirectories(link.getParent());
			Files.createSymbolicLink(link, other);
			Path target = root.resolve("target");

			SessionRefusedException copy = expectThrows(SessionRefusedException.class,
				() -> ResultsCopy.copyTurn(source, target));
			SessionRefusedException removal = expectThrows(SessionRefusedException.class,
				() -> ResultsCopy.deleteTurnCopies(target));

			requireThat(copy.getMessage(), "copy").contains(link.toString());
			requireThat(removal.getMessage(), "removal").contains(link.toString());
			requireThat(regularFiles(other), "otherFiles").
				isEqualTo(List.of("project/kept", "session-transcripts/kept"));
		}
	}

	/**
	 * Lists the regular files below a folder.
	 *
	 * @param folder the folder
	 * @return each file's path relative to the folder, separated by {@code /}, in order
	 * @throws IOException if the folder cannot be read
	 */
	private static List<String> regularFiles(Path folder) throws IOException
	{
		try (Stream<Path> paths = Files.walk(folder))
		{
			return paths.filter(Files::isRegularFile).
				map(path -> folder.relativize(path).toString().replace('\\', '/')).sorted().toList();
		}
	}

	/**
	 * Verifies that a file of a session folder that cannot be read does not end the copy: the rest of the nested session,
	 * its project included, is copied, and the result names every file that could not be copied with the failure that
	 * stopped it.
	 *
	 * @throws IOException if fixture files cannot be created, protected or copied
	 */
	@Test
	public void unreadableFilesLeaveTheRestCopied() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("kept-unreadable-"));
			Path source = Files.createDirectories(root.resolve("source"));
			Path target = root.resolve("target");
			Files.writeString(Files.createDirectories(source.resolve("project")).resolve("marker"), "kept project");
			Files.writeString(Files.createDirectories(source.resolve("artifacts")).resolve("turn-1.events"), "events");
			Path evidence = Files.createDirectories(source.resolve("responses/request-1/inputs/read_only_evidence/1"));
			Path firstUnreadable = Files.writeString(evidence.resolve("bridge-transcript.jsonl"), "transcript");
			Path secondUnreadable = Files.writeString(source.resolve("artifacts/receipt.json"), "receipt");
			denyReading(firstUnreadable);
			denyReading(secondUnreadable);

			ResultsCopy.Result result = ResultsCopy.copy(source, target);

			requireThat(Files.readString(target.resolve("project/marker")), "project").isEqualTo("kept project");
			requireThat(Files.readString(target.resolve("artifacts/turn-1.events")), "events").isEqualTo("events");
			Optional<String> incomplete = result.incomplete();
			requireThat(incomplete, "incomplete").isPresent();
			requireThat(incomplete.get(), "incomplete").
				contains(target.resolve("responses/request-1/inputs/read_only_evidence/1/bridge-transcript.jsonl").
					toString()).
				contains(target.resolve("artifacts/receipt.json").toString()).
				contains("AccessDeniedException").
				contains("The results copy at " + target + " is incomplete.");
		}
	}

	/**
	 * Verifies that pruning skips a results copy whose manifest could not be published and recognizes the copy once
	 * a rewritten manifest names the kept session. An invalid source manifest makes the first publication fail after
	 * the payload has been copied, so pruning sees the real unpublished state without depending on thread scheduling.
	 *
	 * @throws IOException if fixture files cannot be created or copied
	 */
	@Test
	public void copyNeverShowsAnotherIdentity() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "kept-results-"));
			NestedSessionManager slots = new NestedSessionManager(jvm.fileLocks(), root.resolve("slots"),
				Clock.systemUTC(), Yielding.fileReplacer()).withFixedSlotId("s-1");
			NestedSession child = slots.create("harness");
			Path project = Files.createDirectories(child.directory().resolve("project"));
			Files.writeString(project.resolve("file"), "content");
			slots.markCompleted(child);
			Path sourceManifest = NestedSessionManager.manifestFile(child.directory());
			String manifest = Files.readString(sourceManifest);
			Files.writeString(sourceManifest, "{");

			Path kept = root.resolve("kept");
			Path keptHarness = kept.resolve("harness");
			Path unpublished = keptHarness.resolve("unpublished");
			NestedSessionManager results = new NestedSessionManager(jvm.fileLocks(), kept, Clock.systemUTC(),
				Yielding.fileReplacer());

			IOException failure = expectThrows(IOException.class, () ->
				ResultsCopy.copy(child.directory(), unpublished, "unpublished", project));
			requireThat(failure.getMessage(), "failure").contains("Session manifest is malformed");
			requireThat(Files.readString(unpublished.resolve("project/file")), "unpublishedPayload").isEqualTo("content");
			Path unpublishedHome = Files.createDirectory(unpublished.resolve("home"));
			results.pruneTerminalRuntimes("harness");
			requireThat(Files.exists(NestedSessionManager.manifestFile(unpublished)), "unpublishedManifest").isFalse();
			requireThat(Files.isDirectory(unpublishedHome), "unpublishedRuntime").isTrue();

			Files.writeString(sourceManifest, manifest);
			String keptId = "kept-1";
			Path published = keptHarness.resolve(keptId);
			ResultsCopy.Result copied = ResultsCopy.copy(child.directory(), published, keptId, project);
			requireThat(copied.incomplete(), "incomplete").isEmpty();
			Path publishedHome = Files.createDirectory(published.resolve("home"));
			results.pruneTerminalRuntimes("harness");
			requireThat(Files.exists(publishedHome), "publishedRuntime").isFalse();
			requireThat(Files.isDirectory(unpublishedHome), "unpublishedRuntimeAfterSuccess").isTrue();
			requireThat(Files.readString(published.resolve("project/file")), "publishedPayload").isEqualTo("content");
		}
	}

	/**
	 * Verifies that a move of a session folder on one file system renames what a copy would copy, keeping each file
	 * itself rather than a copy of it, and writes no progress, while the isolated home, the links, the private slots and
	 * the private snapshot stay in the session folder, which also keeps its manifest.
	 *
	 * @throws IOException if fixture files cannot be created or moved
	 */
	// Requirement: R-I121
	@Test
	public void moveRenamesWhatACopyWouldCopy() throws IOException
	{
		try (TestJvmScope jvm = new TestJvmScope(); TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "moved-results-"));
			NestedSessionManager manager = new NestedSessionManager(jvm.fileLocks(), root.resolve("runtime"),
				Clock.systemUTC(), Yielding.fileReplacer()).withFixedSlotId("s-1");
			NestedSession session = manager.create("harness");
			Path source = session.directory();
			Path projectFile = Files.writeString(Files.createDirectories(source.resolve("project")).resolve("file"),
				"results");
			Path many = Files.createDirectories(source.resolve("artifacts/many"));
			for (int i = 0; i < 3; ++i)
				Files.writeString(many.resolve("file-" + i), "content " + i);
			Files.writeString(Files.createDirectories(source.resolve("home")).resolve("login"), "private login");
			Files.writeString(Files.createDirectories(source.resolve("slots/d1/codex/s-1/home")).resolve("login"),
				"private file");
			Files.writeString(Files.createDirectories(source.resolve("retained-turn")).resolve("snapshot.json"), "{}");
			Optional<Path> link = symbolicLink(source.resolve("project/link"), Path.of("file"));
			manager.markCompleted(session);
			Object projectFileKey = Files.readAttributes(projectFile, BasicFileAttributes.class).fileKey();
			Path target = root.resolve("moved");
			List<Path> renamed = new ArrayList<>();
			ResultsCopy.Mover mover = (from, to) ->
			{
				ResultsCopy.Mover.rename().move(from, to);
				renamed.add(source.relativize(from));
			};
			List<String> records = new ArrayList<>();
			CopyProgress progress = new CopyProgress(JsonMapper.builder().build(), CopyProgress.SERVER, tickingClock(),
				records::add);

			ResultsCopy.Result moved = ResultsCopy.move(source, target, mover, progress);

			requireThat(moved.incomplete(), "incomplete").isEmpty();
			requireThat(progress.finish(), "summary").isEmpty();
			requireThat(records, "records").isEmpty();
			requireThat(renamed, "renamed").contains(Path.of("artifacts"));
			requireThat(Files.readString(target.resolve("project/file")), "projectFile").isEqualTo("results");
			if (projectFileKey != null)
			{
				requireThat(Files.readAttributes(target.resolve("project/file"), BasicFileAttributes.class).fileKey(),
					"movedFileKey").isEqualTo(projectFileKey);
			}
			requireThat(Files.exists(projectFile), "projectFileInSource").isFalse();
			requireThat(Files.exists(source.resolve("artifacts")), "artifactsInSource").isFalse();
			for (int i = 0; i < 3; ++i)
			{
				requireThat(Files.readString(target.resolve("artifacts/many/file-" + i)), "movedArtifact").
					isEqualTo("content " + i);
			}
			requireThat(Files.readString(source.resolve("home/login")), "home").isEqualTo("private login");
			requireThat(Files.exists(target.resolve("home")), "movedHome").isFalse();
			requireThat(Files.isRegularFile(source.resolve("slots/d1/codex/s-1/home/login")), "privateSlots").isTrue();
			requireThat(Files.exists(target.resolve("slots")), "movedPrivateSlots").isFalse();
			requireThat(Files.isRegularFile(source.resolve("retained-turn/snapshot.json")), "privateSnapshot").isTrue();
			requireThat(Files.exists(target.resolve("retained-turn")), "movedPrivateSnapshot").isFalse();
			if (link.isPresent())
			{
				requireThat(Files.isSymbolicLink(link.get()), "link").isTrue();
				requireThat(Files.exists(target.resolve("project/link"), LinkOption.NOFOLLOW_LINKS), "movedLink").isFalse();
			}
			Path manifest = NestedSessionManager.manifestFile(source);
			requireThat(Files.readString(NestedSessionManager.manifestFile(target)), "copiedManifest").
				isEqualTo(Files.readString(manifest));
		}
	}

	/**
	 * Verifies that a move whose renames fail, as a rename between two file systems does, copies what it cannot rename,
	 * leaves it in the session folder, and reports the progress of that copy alone, while what it can rename still moves,
	 * so that the results are whole.
	 *
	 * @throws IOException if fixture files cannot be created, moved or copied
	 */
	// Requirement: R-I121
	@Test
	public void moveCopiesWhatCannotBeRenamed() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("moved-across-"));
			Path source = Files.createDirectory(root.resolve("source"));
			Path projectFile = Files.writeString(Files.createDirectories(source.resolve("project")).resolve("file"),
				"results");
			Path many = Files.createDirectories(source.resolve("artifacts/many"));
			for (int i = 0; i < 3; ++i)
				Files.writeString(many.resolve("file-" + i), "content " + i);
			Path target = root.resolve("moved");
			// The artifacts lie on another file system, so they cannot be renamed into the copy
			ResultsCopy.Mover mover = (from, to) ->
			{
				if (source.relativize(from).startsWith("artifacts"))
					throw new AtomicMoveNotSupportedException(from.toString(), to.toString(), "Invalid cross-device link");
				ResultsCopy.Mover.rename().move(from, to);
			};
			JsonMapper json = JsonMapper.builder().build();
			List<String> records = new ArrayList<>();
			CopyProgress progress = new CopyProgress(json, CopyProgress.SERVER, tickingClock(), records::add);

			ResultsCopy.Result moved = ResultsCopy.move(source, target, mover, progress);

			requireThat(moved.incomplete(), "incomplete").isEmpty();
			Optional<CopyProgress.Summary> summary = progress.finish();
			requireThat(summary, "summary").isPresent();
			requireThat(summary.get().files(), "copiedFiles").isEqualTo(3L);
			requireThat(records, "records").isNotEmpty();
			for (String record : records)
			{
				JsonNode parsed = json.readTree(record);
				requireThat(parsed.path("type").asString(), "type").isEqualTo(CopyProgress.RECORD_TYPE);
				requireThat(parsed.path("copier").asString(), "copier").isEqualTo(CopyProgress.SERVER);
			}
			requireThat(Files.exists(projectFile), "projectFileInSource").isFalse();
			requireThat(Files.readString(target.resolve("project/file")), "projectFile").isEqualTo("results");
			for (int i = 0; i < 3; ++i)
			{
				requireThat(Files.readString(target.resolve("artifacts/many/file-" + i)), "copiedArtifact").
					isEqualTo("content " + i);
				requireThat(Files.readString(many.resolve("file-" + i)), "artifactInSource").isEqualTo("content " + i);
			}
		}
	}

	/**
	 * Supplies each way of putting results into a folder, with what can lie where one of its folders goes.
	 *
	 * @return {@code true} if the results are moved rather than copied, and {@code true} if a link to another folder
	 *   lies there rather than a folder
	 */
	@DataProvider
	public Object[][] plantedResultsFolders()
	{
		return new Object[][]
		{
			{false, false},
			{false, true},
			{true, false},
			{true, true}
		};
	}

	/**
	 * Verifies that a copy or move into a new results folder writes nothing into a folder that it did not create: a link
	 * or folder that already lies where it would create one stays empty and is named as not copied.
	 *
	 * @param moves  {@code true} if the results are moved, {@code false} if they are copied
	 * @param linked {@code true} if a link to another folder lies there, {@code false} if a folder lies there
	 * @throws IOException if fixture files cannot be created or read
	 */
	@Test(dataProvider = "plantedResultsFolders")
	public void writesIntoNoPlantedFolder(boolean moves, boolean linked) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("planted-results-"));
			Path source = Files.createDirectory(root.resolve("source"));
			Files.writeString(Files.createDirectories(source.resolve("project/sub")).resolve("file"), "results");
			Path target = Files.createDirectory(root.resolve("target"));
			Path planted = target.resolve("project");
			if (linked)
				Files.createSymbolicLink(planted, Files.createDirectory(root.resolve("other")));
			else
				Files.createDirectory(planted);

			CopyProgress progress = new CopyProgress(JsonMapper.builder().build(), CopyProgress.SERVER, tickingClock(),
				_ ->
				{
				});

			ResultsCopy.Result result;
			if (moves)
				result = ResultsCopy.move(source, target, ResultsCopy.Mover.rename(), progress);
			else
				result = ResultsCopy.copy(source, target, progress);

			requireThat(result.incomplete().orElse(""), "incomplete").contains(planted.toString());
			try (Stream<Path> written = Files.list(planted))
			{
				requireThat(written.toList(), "written").isEmpty();
			}
		}
	}

	/**
	 * Returns a clock that moves ten seconds forward each time it is read, so that a copy of a few files lasts long
	 * enough to report its progress.
	 *
	 * @return the clock
	 */
	private static InstantSource tickingClock()
	{
		AtomicReference<Instant> now = new AtomicReference<>(Instant.EPOCH);
		return () -> now.getAndUpdate(time -> time.plusSeconds(10));
	}

	/**
	 * Creates a symbolic link where the file system supports one.
	 *
	 * @param link   the link
	 * @param target the path that the link names
	 * @return the link, or empty if the file system or the user cannot create it
	 * @throws IOException if the link cannot be created for another reason
	 */
	private static Optional<Path> symbolicLink(Path link, Path target) throws IOException
	{
		try
		{
			return Optional.of(Files.createSymbolicLink(link, target));
		}
		catch (UnsupportedOperationException | FileSystemException _)
		{
			return Optional.empty();
		}
	}

	/**
	 * Takes away the permission to read a file. A file system without POSIX permissions gets an access-control entry
	 * that denies the current user the reading instead. Either way, the file can still be deleted.
	 *
	 * @param file a file
	 * @throws IOException if the file's permissions cannot be changed
	 */
	private static void denyReading(Path file) throws IOException
	{
		if (PortableFiles.hasModes(file))
		{
			Files.setPosixFilePermissions(file, Set.of());
			return;
		}
		// The test created the file, so its owner is the user that runs the test
		UserPrincipal user = Files.getOwner(file);
		AclFileAttributeView view = Files.getFileAttributeView(file, AclFileAttributeView.class);
		List<AclEntry> entries = new ArrayList<>(view.getAcl());
		entries.addFirst(AclEntry.newBuilder().
			setType(AclEntryType.DENY).
			setPrincipal(user).
			setPermissions(AclEntryPermission.READ_DATA).
			build());
		view.setAcl(entries);
	}
}
