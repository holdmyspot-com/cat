package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.testng.Assert.expectThrows;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.SecretFile;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Tests {@link SecretFile}.
 */
public final class SecretFileTest
{
	/**
	 * A file that the decision names in its reason.
	 */
	private static final Path FILE = Path.of("/home/alice/.claude/.credentials.json");
	/**
	 * The owner of a Windows file in these tests.
	 */
	private static final String OWNER = "DESKTOP\\alice";

	/**
	 * Creates the test.
	 */
	public SecretFileTest()
	{
	}

	/**
	 * Verifies that a regular file whose mode grants its owner access and grants group and other nothing holds a secret
	 * safely, whether the owner may write it or only read it.
	 */
	@Test
	public void acceptsOwnerOnlyModes()
	{
		// Requirement: R-I14
		for (String mode : List.of("rw-------", "r--------"))
		{
			Optional<String> problem = SecretFile.problem(FILE, posix(mode));
			requireThat(problem, mode).isEmpty();
		}
	}

	/**
	 * Verifies that a mode that grants group or other any access is refused, and that the reason names the file and
	 * each permission bit that must be cleared.
	 */
	@Test
	public void refusesGroupAndOtherBits()
	{
		// Requirement: R-I14
		Map<String, String> bits = Map.of("rw-r-----", "group read", "rw--w----", "group write",
			"rw---x---", "group execute", "rw----r--", "other read", "rw-----w-", "other write", "rw------x",
			"other execute");
		for (Map.Entry<String, String> entry : bits.entrySet())
		{
			Optional<String> problem = SecretFile.problem(FILE, posix(entry.getKey()));
			requireThat(problem, entry.getKey()).isPresent();
			requireThat(problem.get(), entry.getKey()).contains(FILE.toString()).contains(entry.getValue());
		}
		Optional<String> both = SecretFile.problem(FILE, posix("rw-r--r--"));
		requireThat(both, "both").isPresent();
		requireThat(both.get(), "both").contains("group read").contains("other read");
	}

	/**
	 * Verifies that a Windows access list that grants access to its owner, {@code SYSTEM} and the Administrators group
	 * alone holds a secret safely, and that one that also grants it to {@code Users} or {@code Everyone} is refused,
	 * naming the file and the group.
	 */
	@Test
	public void decidesFromWindowsAccessList()
	{
		// Requirement: R-I14
		List<String> ownerOnly = List.of(OWNER, "NT AUTHORITY\\SYSTEM", "BUILTIN\\Administrators");
		requireThat(SecretFile.problem(FILE, acl(ownerOnly)), "ownerOnly").isEmpty();

		for (String group : List.of("BUILTIN\\Users", "Everyone"))
		{
			List<String> wider = List.of(OWNER, "NT AUTHORITY\\SYSTEM", "BUILTIN\\Administrators", group);
			Optional<String> problem = SecretFile.problem(FILE, acl(wider));
			requireThat(problem, group).isPresent();
			requireThat(problem.get(), group).contains(FILE.toString()).contains(group);
		}
	}

	/**
	 * Verifies that the refusal of a file that a command names, because a Windows access list grants others access to
	 * it, says how others can keep that access without leaving a secret readable: the command names a private copy of a
	 * file that holds a secret, and a script may wrap the command only for a file that holds no secret, and is passed
	 * each file that holds one. A file that only its owner, {@code SYSTEM} and the Administrators group may use is not
	 * refused, whereas neither a refused permission mode nor a refused login file gets the suggestion.
	 */
	@Test
	public void suggestsWayOutForCommandFile()
	{
		// Requirement: R-I14
		List<String> ownerOnly = List.of(OWNER, "NT AUTHORITY\\SYSTEM", "BUILTIN\\Administrators");
		requireThat(SecretFile.commandFileProblem(FILE, acl(ownerOnly)), "ownerOnly").isEmpty();

		SecretFile.Attributes shared = acl(List.of(OWNER, "BUILTIN\\Users"));
		requireThat(SecretFile.commandFileProblem(FILE, shared).orElse(""), "shared").contains("BUILTIN\\Users").
			contains("holds a secret, name a private copy of it directly in the command").
			contains("If the file holds no secret, such as a public system file, you may instead wrap the command in a " +
				"script, and pass the script each file that holds a secret as an argument.");

		requireThat(SecretFile.problem(FILE, shared).orElse(""), "loginFile").contains("BUILTIN\\Users").
			doesNotContain("script");
		requireThat(SecretFile.commandFileProblem(FILE, posix("rw-r--r--")).orElse(""), "posixMode").
			contains("other read").doesNotContain("script");
	}

	/**
	 * Verifies that the refusal of a file that a command names does not claim that the file holds a secret, which CAT
	 * cannot tell, since a command also names public files, whereas the refusal of a login file says that it holds one.
	 */
	@Test
	public void claimsNoSecretInCommandFile()
	{
		// Requirement: R-I14
		List<SecretFile.Attributes> shared = List.of(posix("rw-r--r--"), acl(List.of(OWNER, "BUILTIN\\Users")));
		for (SecretFile.Attributes attributes : shared)
		{
			requireThat(SecretFile.commandFileProblem(FILE, attributes).orElse(""), "commandFile").
				startsWith(FILE + ", which a command names, may hold a secret, but its ");
			requireThat(SecretFile.problem(FILE, attributes).orElse(""), "loginFile").
				startsWith(FILE + " holds a secret, but its ");
		}
	}

	/**
	 * Verifies that a file that lets its owner only write it, which the test's process therefore cannot read, is
	 * accepted from its metadata alone: the check never opens the file. The file's mode, or on Windows its access list,
	 * grants its owner write access without read access.
	 *
	 * @throws IOException if the test's file cannot be created
	 */
	@Test
	public void acceptsUnreadableFileWithoutOpeningIt() throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("secret-file-"));
			Path key = directory.resolve("key");
			SecretFile.create(key, "sk-ant-api03-fixture".getBytes(UTF_8));
			makeWriteOnly(key);
			try
			{
				Optional<String> problem = SecretFile.problem(key, SecretFile.read(key));
				requireThat(problem, "problem").isEmpty();
			}
			finally
			{
				makeOwnerOnly(key);
			}
		}
	}

	/**
	 * Verifies that a symbolic link to a file that holds a secret safely is refused, because the link's target can be
	 * replaced by whoever may write the link's folder, and that the reason names the link.
	 *
	 * @throws IOException if the test's files cannot be created
	 */
	@Test
	public void refusesSymbolicLink() throws IOException
	{
		// Requirement: R-I14
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("secret-file-"));
			Path key = directory.resolve("key");
			SecretFile.create(key, "sk-ant-api03-fixture".getBytes(UTF_8));
			requireThat(SecretFile.problem(key, SecretFile.read(key)), "targetProblem").isEmpty();
			Path link = Files.createSymbolicLink(directory.resolve("link"), key);

			Optional<String> problem = SecretFile.problem(link, SecretFile.read(link));

			requireThat(problem, "problem").isPresent();
			requireThat(problem.get(), "problem").contains(link.toString()).contains("symbolic link");
		}
	}

	/**
	 * Verifies that {@link SecretFile#problemAllowingOtherOwners(Path)} refuses a symbolic link to a file that holds a
	 * secret safely.
	 *
	 * @throws IOException if the test's files cannot be created
	 */
	@Test
	public void refusesLinkWhenOtherOwnersPass() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("secret-file-"));
			Path key = directory.resolve("key");
			SecretFile.create(key, "sk-ant-api03-fixture".getBytes(UTF_8));
			Path link = Files.createSymbolicLink(directory.resolve("link"), key);

			Optional<String> problem = SecretFile.problemAllowingOtherOwners(link);

			requireThat(problem, "problem").isPresent();
			requireThat(problem.get(), "problem").contains(link + " is a symbolic link");
		}
	}

	/**
	 * Verifies that {@link SecretFile#problemAllowingOtherOwners(Path)} refuses a file that the user who runs the test
	 * owns and whose group and other users may read it.
	 *
	 * @throws IOException if the test's files cannot be created
	 */
	@Test
	public void refusesSharedFileThatRunningUserOwns() throws IOException
	{
		if (!hasPosixPermissions())
			throw new SkipException("Only a file system with POSIX permissions excuses a file because of its owner");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path key = cleanup.add(Files.createTempDirectory("secret-file-")).resolve("key");
			SecretFile.create(key, "sk-ant-api03-fixture".getBytes(UTF_8));
			Files.setPosixFilePermissions(key, PosixFilePermissions.fromString("rw-r--r--"));

			Optional<String> problem = SecretFile.problemAllowingOtherOwners(key);

			requireThat(problem, "problem").isPresent();
			requireThat(problem.get(), "problem").contains(key.toString()).contains("group read").
				contains("other read");
		}
	}

	/**
	 * Verifies that {@link SecretFile#problemAllowingOtherOwners(Path)} accepts the system's {@code /etc/passwd}, which
	 * another user owns and every user may read.
	 *
	 * @throws IOException if a file's metadata cannot be read
	 */
	@Test
	public void acceptsSharedFileThatAnotherUserOwns() throws IOException
	{
		if (!hasPosixPermissions())
			throw new SkipException("Only a file system with POSIX permissions excuses a file because of its owner");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("secret-file-"));
			Path systemFile = Path.of("/etc/passwd");
			if (Files.getOwner(systemFile).equals(Files.getOwner(directory)))
				throw new SkipException("The user who runs this test owns " + systemFile);

			requireThat(SecretFile.problemAllowingOtherOwners(systemFile), "problem").isEmpty();
		}
	}

	/**
	 * Verifies that {@link SecretFile#isPublicFileOfAnotherUser(UserPrincipal, UserPrincipal, Set, List)} finds a file
	 * public only when another user owns it, every user may read it, and every user may enter each folder above it.
	 */
	@Test
	public void decidesWhichFilesArePublic()
	{
		UserPrincipal alice = () -> "alice";
		UserPrincipal root = () -> "root";
		Set<PosixFilePermission> everyoneReads = PosixFilePermissions.fromString("rw-r--r--");
		Set<PosixFilePermission> groupReads = PosixFilePermissions.fromString("rw-r-----");
		Set<PosixFilePermission> everyoneEnters = PosixFilePermissions.fromString("rwxr-xr-x");
		Set<PosixFilePermission> groupEnters = PosixFilePermissions.fromString("rwxr-x---");
		List<Set<PosixFilePermission>> open = List.of(everyoneEnters, everyoneEnters);

		requireThat(SecretFile.isPublicFileOfAnotherUser(root, alice, everyoneReads, open), "public").isTrue();
		requireThat(SecretFile.isPublicFileOfAnotherUser(alice, alice, everyoneReads, open), "ownFile").isFalse();
		requireThat(SecretFile.isPublicFileOfAnotherUser(root, alice, groupReads, open), "unreadable").isFalse();
		requireThat(SecretFile.isPublicFileOfAnotherUser(root, alice, everyoneReads,
			List.of(everyoneEnters, groupEnters)), "closedFolder").isFalse();
	}

	/**
	 * Verifies that {@link SecretFile#isPublicFileOfAnotherUser(Path)} finds the system's {@code /etc/passwd} public, and
	 * finds no public file at a path that does not exist.
	 *
	 * @throws IOException if a file's metadata cannot be read
	 */
	@Test
	public void findsSystemPublicFile() throws IOException
	{
		if (!hasPosixPermissions())
			throw new SkipException("Only a file system with POSIX permissions excuses a file because of its owner");
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("secret-file-"));
			Path systemFile = Path.of("/etc/passwd");
			if (Files.getOwner(systemFile).equals(Files.getOwner(directory)))
				throw new SkipException("The user who runs this test owns " + systemFile);

			requireThat(SecretFile.isPublicFileOfAnotherUser(systemFile), "systemFile").isTrue();
			requireThat(SecretFile.isPublicFileOfAnotherUser(directory.resolve("absent")), "absent").isFalse();
		}
	}

	/**
	 * Returns the metadata of a regular file with POSIX permissions.
	 *
	 * @param mode the permissions, as {@code ls} writes them without the file type
	 * @return the metadata
	 */
	private static SecretFile.Attributes posix(String mode)
	{
		Set<PosixFilePermission> permissions = PosixFilePermissions.fromString(mode);
		return new SecretFile.Attributes(false, true, permissions, null, null);
	}

	/**
	 * Returns the metadata of a regular file on a file system with access lists.
	 *
	 * @param grantees the users and groups to which the access list allows any access
	 * @return the metadata
	 */
	private static SecretFile.Attributes acl(List<String> grantees)
	{
		return new SecretFile.Attributes(false, true, null, OWNER, grantees);
	}

	/**
	 * Returns whether the default file system reports POSIX permissions, as opposed to access lists.
	 *
	 * @return {@code true} if it reports POSIX permissions
	 */
	private static boolean hasPosixPermissions()
	{
		return FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
	}

	/**
	 * Lets the owner of a file write it but not read it: its mode on a file system with POSIX permissions, otherwise its
	 * access list. The owner keeps the right to read and change the access list, so that the file can be restored.
	 *
	 * @param file the file
	 * @throws IOException    if the file's access cannot be changed
	 * @throws AssertionError if the file's mode still grants its owner read access after it was changed
	 * @throws SkipException  if the file's mode grants its owner no read access but the process can read the file anyway,
	 *                        as a process that bypasses file permissions can
	 */
	private static void makeWriteOnly(Path file) throws IOException
	{
		if (hasPosixPermissions())
		{
			Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("-w-------"));
			// A mode that still grants read access means that this setup step failed. Do not report it as a skip.
			Set<PosixFilePermission> actual = Files.getPosixFilePermissions(file);
			if (actual.contains(PosixFilePermission.OWNER_READ))
			{
				throw new AssertionError("Removing the owner's read permission from " + file + " did not take effect: its " +
					"permissions are " + PosixFilePermissions.toString(actual));
			}
			try
			{
				Files.readAllBytes(file);
			}
			catch (IOException _)
			{
				return;
			}
			throw new SkipException("The process can read " + file + " although its permissions (" +
				PosixFilePermissions.toString(actual) + ") grant its owner no read access. The process bypasses file " +
				"permissions, as a process with elevated privileges does. The process created the file, so its effective " +
				"user is " + creator(file) + ".");
		}
		AclFileAttributeView view = Files.getFileAttributeView(file, AclFileAttributeView.class);
		Set<AclEntryPermission> permissions = EnumSet.complementOf(EnumSet.of(AclEntryPermission.READ_DATA));
		view.setAcl(List.of(ownerEntry(view, permissions)));
		// The fixture is only a write-only file if the process is really kept from reading it
		expectThrows(IOException.class, () -> Files.readAllBytes(file));
	}

	/**
	 * Returns the user that created a file, which is the effective user of the process that created it.
	 *
	 * @param file the file
	 * @return the user's ID where the file system reports one, otherwise the user's name
	 * @throws IOException if the file's owner cannot be read
	 */
	private static String creator(Path file) throws IOException
	{
		if (FileSystems.getDefault().supportedFileAttributeViews().contains("unix"))
			return "ID " + Files.getAttribute(file, "unix:uid");
		return Files.getOwner(file).getName();
	}

	/**
	 * Lets the owner of a file read and write it and keeps every other user from using it.
	 *
	 * @param file the file
	 * @throws IOException if the file's access cannot be changed
	 */
	private static void makeOwnerOnly(Path file) throws IOException
	{
		if (hasPosixPermissions())
		{
			Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
			return;
		}
		AclFileAttributeView view = Files.getFileAttributeView(file, AclFileAttributeView.class);
		view.setAcl(List.of(ownerEntry(view, EnumSet.allOf(AclEntryPermission.class))));
	}

	/**
	 * Returns the access list entry that allows a file's owner some access.
	 *
	 * @param view        the file's access list
	 * @param permissions the access that the entry allows
	 * @return the entry
	 * @throws IOException if the owner cannot be read
	 */
	private static AclEntry ownerEntry(AclFileAttributeView view, Set<AclEntryPermission> permissions)
		throws IOException
	{
		return AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(view.getOwner()).
			setPermissions(permissions).build();
	}
}
