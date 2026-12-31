package com.holdmyspot.cat.common.runner.policy.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.SlotSessionFolder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests {@link SlotSessionFolder}.
 */
public final class SlotSessionFolderTest
{
	private static final String HARNESS = "harness-a";
	private static final String SLOT_ID = "s-1";
	/**
	 * The session's folder, relative to the folder of the slots.
	 */
	private static final String SESSION = "d1/harness-a/s-1";
	/**
	 * The folders inside the session's folder that the tests have CAT read through.
	 */
	private static final List<Path> FOLDERS_READ_THROUGH = List.of(Path.of("artifacts"),
		Path.of("artifacts/session-transcripts"));

	/**
	 * Creates the test.
	 */
	public SlotSessionFolderTest()
	{
	}

	/**
	 * Supplies each folder that a copy out of a slot's nested session reads through, and what a link in its place leads
	 * to.
	 *
	 * @return the folder, relative to the folder of the slots, or empty for that folder itself, and whether the link
	 *   leads to nothing
	 */
	@DataProvider
	public Object[][] plantedLinks()
	{
		List<Object[]> cases = new ArrayList<>();
		for (String folder : List.of("", "d1", "d1/harness-a", SESSION, SESSION + "/artifacts",
			SESSION + "/artifacts/session-transcripts"))
		{
			cases.add(new Object[]{folder, false});
			cases.add(new Object[]{folder, true});
		}
		return cases.toArray(Object[][]::new);
	}

	/**
	 * Verifies that nothing is copied through a link in place of a folder that the copy reads through.
	 *
	 * @param replaced the folder that a link replaces, relative to the folder of the slots, or empty for that folder
	 *                 itself
	 * @param dangling indicates whether the link leads to nothing
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "plantedLinks")
	public void refusesCopyThroughLink(String replaced, boolean dangling) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("slot-link-"));
			Path slots = createSession(root.resolve("slots"));
			Path otherSlots = createSession(root.resolve("other-slots"));
			Path target = otherSlots.resolve(replaced);
			if (dangling)
				target = root.resolve("absent");
			Path link = slots.resolve(replaced);
			Files.move(link, root.resolve("aside"));
			Files.createSymbolicLink(link, target);
			AtomicBoolean copied = new AtomicBoolean();

			SessionRefusedException refusal = expectThrows(SessionRefusedException.class, () ->
				sessionFolder(slots).copy(_ ->
				{
					copied.set(true);
					return Files.createDirectory(root.resolve("copy"));
				}));

			requireThat(refusal.getMessage(), "message").contains("CAT follows no link").contains(link.toString());
			requireThat(copied.get(), "copied").isFalse();
		}
	}

	/**
	 * Verifies that a copy from a folder that stays in its place is returned.
	 *
	 * @throws IOException if the fixture cannot be created or the copy cannot be made
	 */
	@Test
	public void keepsCopyOfUnchangedSession() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("slot-copy-"));
			Path slots = createSession(root.resolve("slots"));
			Path destination = root.resolve("copy");

			Path copied = sessionFolder(slots).copy(session ->
			{
				Files.createDirectory(destination);
				Files.copy(session.resolve("evidence"), destination.resolve("evidence"));
				return destination;
			});

			requireThat(Files.readString(copied.resolve("evidence")), "evidence").isEqualTo(slots.toString());
		}
	}

	/**
	 * What happens to a folder on the way to a slot's nested session while a copy is made.
	 */
	private enum Change
	{
		/**
		 * A link to another session's folder takes the folder's place.
		 */
		REPLACED_BY_LINK,
		/**
		 * Another session's folder takes the folder's place.
		 */
		REPLACED_BY_FOLDER,
		/**
		 * The folder is moved away.
		 */
		REMOVED
	}

	/**
	 * Supplies the changes to a folder on the way to a slot's nested session.
	 *
	 * @return the changed folder, relative to the folder of the slots, and the change
	 */
	@DataProvider
	public Object[][] changes()
	{
		List<Object[]> cases = new ArrayList<>();
		for (String folder : List.of("d1/harness-a", SESSION))
		{
			for (Change change : Change.values())
				cases.add(new Object[]{folder, change});
		}
		return cases.toArray(Object[][]::new);
	}

	/**
	 * Verifies that a copy is removed when the folder that it was made from is no longer in its place once the copy is
	 * complete.
	 *
	 * @param changed the folder that changes during the copy, relative to the folder of the slots
	 * @param change  the change
	 * @throws IOException if the fixture cannot be created
	 */
	@Test(dataProvider = "changes")
	public void removesCopyOfChangedSession(String changed, Change change) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("slot-swap-"));
			Path slots = createSession(root.resolve("slots"));
			Path otherSlots = createSession(root.resolve("other-slots"));
			Path copy = root.resolve("copy");

			expectThrows(IOException.class, () -> sessionFolder(slots).copy(_ ->
			{
				Files.writeString(Files.createDirectory(copy).resolve("evidence"), "evidence");
				Path folder = slots.resolve(changed);
				Files.move(folder, root.resolve("aside"));
				if (change == Change.REPLACED_BY_LINK)
					Files.createSymbolicLink(folder, otherSlots.resolve(changed));
				else if (change == Change.REPLACED_BY_FOLDER)
					Files.move(otherSlots.resolve(changed), folder);
				return copy;
			}));

			requireThat(Files.exists(copy, LinkOption.NOFOLLOW_LINKS), "copyExists").isFalse();
		}
	}

	/**
	 * Creates the folder of a nested session in the first slot of a folder of slots, which holds a file that names that
	 * folder of slots.
	 *
	 * @param slots the folder of slots, which does not exist yet
	 * @return {@code slots}
	 * @throws IOException if the folders cannot be created
	 */
	private Path createSession(Path slots) throws IOException
	{
		Path session = slots.resolve(SESSION);
		for (Path folder : FOLDERS_READ_THROUGH)
			Files.createDirectories(session.resolve(folder));
		Files.writeString(session.resolve("evidence"), slots.toString());
		return slots;
	}

	/**
	 * Returns the folder of the nested session of a folder of slots' first slot.
	 *
	 * @param slots the folder of slots
	 * @return the folder
	 */
	private SlotSessionFolder sessionFolder(Path slots)
	{
		return new SlotSessionFolder(slots.resolve("d1"), HARNESS, SLOT_ID, FOLDERS_READ_THROUGH);
	}
}
