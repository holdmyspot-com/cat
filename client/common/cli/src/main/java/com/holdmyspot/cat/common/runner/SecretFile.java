package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;

/**
 * Decides whether a file that holds a secret keeps it from every operating-system user but its owner, and gives a new
 * file or folder for a secret that access as it is created. Such a file must be a regular file that is not a symbolic
 * link, and deny group and other access: on Linux and macOS its mode grants group and other nothing, and on Windows its
 * access list grants access to no one but its owner, {@code SYSTEM} and the Administrators group.
 * {@link #problemAllowingOtherOwners(Path)} excuses the mode, though not the access list, of a file that another user
 * owns. {@link #isPublicFileOfAnotherUser(Path)} finds another user's file that every user may read already. Each
 * decision uses only metadata; none opens the file.
 */
public final class SecretFile
{
	/**
	 * The permissions that a file that holds a secret must not grant, each with the words that name it in a refusal.
	 */
	private static final Map<PosixFilePermission, String> SHARED_PERMISSIONS = Map.of(
		PosixFilePermission.GROUP_READ, "group read", PosixFilePermission.GROUP_WRITE, "group write",
		PosixFilePermission.GROUP_EXECUTE, "group execute", PosixFilePermission.OTHERS_READ, "other read",
		PosixFilePermission.OTHERS_WRITE, "other write", PosixFilePermission.OTHERS_EXECUTE, "other execute");
	/**
	 * The order in which a refusal names the permissions that a file must not grant.
	 */
	private static final List<PosixFilePermission> SHARED_ORDER = List.of(PosixFilePermission.GROUP_READ,
		PosixFilePermission.GROUP_WRITE, PosixFilePermission.GROUP_EXECUTE, PosixFilePermission.OTHERS_READ,
		PosixFilePermission.OTHERS_WRITE, PosixFilePermission.OTHERS_EXECUTE);
	/**
	 * The names, in lower case and without their domain, of the Windows accounts besides a file's owner that a file
	 * that holds a secret may grant access to: the operating system itself and the local administrators.
	 */
	private static final Set<String> WINDOWS_TRUSTED = Set.of("system", "administrators");
	/**
	 * The mode of a new file that holds a secret on a file system with POSIX permissions: its owner alone may read and
	 * write it.
	 */
	private static final Set<PosixFilePermission> OWNER_FILE_MODE = PosixFilePermissions.fromString("rw-------");
	/**
	 * The mode of a new folder that holds secrets on a file system with POSIX permissions: its owner alone may list,
	 * enter and change it.
	 */
	private static final Set<PosixFilePermission> OWNER_FOLDER_MODE = PosixFilePermissions.fromString("rwx------");

	/**
	 * The metadata of a file that the decision uses.
	 *
	 * @param symbolicLink {@code true} if the path is a symbolic link
	 * @param regularFile  {@code true} if the path is a regular file, without following a link
	 * @param permissions  the file's POSIX permissions, or {@code null} on a file system without them
	 * @param owner        the name of the file's owner, or {@code null} on a file system without access lists
	 * @param grantees     the names of the users and groups to which the file's access list allows any access, or
	 *                     {@code null} on a file system without access lists
	 */
	public record Attributes(boolean symbolicLink, boolean regularFile, Set<PosixFilePermission> permissions,
		String owner, List<String> grantees)
	{
	}

	/**
	 * Prevents construction.
	 */
	private SecretFile()
	{
	}

	/**
	 * Reads the metadata of a file, without opening the file or following a link.
	 *
	 * @param file the file
	 * @return the metadata
	 * @throws NullPointerException if {@code file} is null
	 * @throws IOException          if the metadata cannot be read
	 */
	public static Attributes read(Path file) throws IOException
	{
		requireThat(file, "file").isNotNull();
		BasicFileAttributes basic = Files.readAttributes(file, BasicFileAttributes.class, NOFOLLOW_LINKS);
		if (basic.isSymbolicLink() || !basic.isRegularFile())
			return new Attributes(basic.isSymbolicLink(), basic.isRegularFile(), null, null, null);
		Set<String> views = file.getFileSystem().supportedFileAttributeViews();
		if (views.contains("posix"))
		{
			PosixFileAttributes posix = Files.readAttributes(file, PosixFileAttributes.class, NOFOLLOW_LINKS);
			return new Attributes(false, true, posix.permissions(), null, null);
		}
		if (views.contains("acl"))
		{
			AclFileAttributeView acl = Files.getFileAttributeView(file, AclFileAttributeView.class, NOFOLLOW_LINKS);
			Set<String> grantees = new LinkedHashSet<>();
			for (AclEntry entry : acl.getAcl())
			{
				if (entry.type() == AclEntryType.ALLOW)
					grantees.add(entry.principal().getName());
			}
			return new Attributes(false, true, null, acl.getOwner().getName(), List.copyOf(grantees));
		}
		return new Attributes(false, true, null, null, null);
	}

	/**
	 * Returns what keeps a file from holding a secret safely.
	 *
	 * @param file       the file, which the reason names
	 * @param attributes the file's metadata
	 * @return the reason, which names the file and what to change, or empty if the file holds a secret safely
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static Optional<String> problem(Path file, Attributes attributes)
	{
		return problem(file, attributes, file + " holds a secret");
	}

	/**
	 * Returns what keeps a file from holding a secret safely, in the words that the caller has for the file.
	 *
	 * @param file       the file, which the reason names
	 * @param attributes the file's metadata
	 * @param subject    what the reason says of the file before it names what the file's mode or access list grants: its
	 *                   path and whether it holds a secret or may hold one
	 * @return the reason, which names the file and what to change, or empty if the file holds a secret safely
	 * @throws NullPointerException if any of the arguments are null
	 */
	private static Optional<String> problem(Path file, Attributes attributes, String subject)
	{
		requireThat(file, "file").isNotNull();
		requireThat(attributes, "attributes").isNotNull();
		requireThat(subject, "subject").isNotNull();
		if (attributes.symbolicLink())
		{
			return Optional.of(file + " is a symbolic link, whose target anyone who may write its folder can change. " +
				"Replace the link with the file that it leads to, readable by its owner alone.");
		}
		if (!attributes.regularFile())
			return Optional.of(file + " is not a regular file. Name a regular file that its owner alone may read.");
		if (attributes.permissions() != null)
			return posixProblem(file, subject, attributes.permissions());
		if (attributes.grantees() != null)
			return aclProblem(subject, attributes.owner(), attributes.grantees());
		return Optional.of("The file system of " + file + " reports neither POSIX permissions nor an access list, so " +
			"CAT cannot tell who may read it. Move it to a file system that reports them.");
	}

	/**
	 * Returns what keeps a file that may belong to another user, such as one that a command names, from holding a secret
	 * safely. The result is that of {@link #problem(Path, Attributes)} for the file's metadata, with one exception: on a
	 * file system with POSIX permissions, a regular file that a user other than the one who runs this process owns has no
	 * problem, whatever its mode grants. Who may read such a file, as a system's certificate file, is its owner's choice.
	 * A symbolic link has its problem whoever owns it.
	 *
	 * @param file the file
	 * @return the reason, which names the file and what to change, or empty if there is none
	 * @throws NullPointerException if {@code file} is null
	 * @throws IOException          if the file's metadata cannot be read, or the user who runs this process cannot be
	 *                              learned
	 */
	public static Optional<String> problemAllowingOtherOwners(Path file) throws IOException
	{
		requireThat(file, "file").isNotNull();
		Attributes attributes = read(file);
		Optional<String> problem = commandFileProblem(file, attributes);
		// Only a regular file that is not a link, on a file system with POSIX permissions, reports them
		if (problem.isEmpty() || attributes.permissions() == null)
			return problem;
		if (Files.getOwner(file, NOFOLLOW_LINKS).equals(runningUser()))
			return problem;
		return Optional.empty();
	}

	/**
	 * Returns what keeps a file that a command names from holding a secret safely. A command also names files that hold
	 * no secret, and CAT reads none of them, so the reason says that the file may hold one. A command can name a file
	 * that others have to keep reading, as a public system file, so on a file system with access lists the reason for a
	 * list that grants access to others also says how to keep that access without leaving a secret readable: the command
	 * names a private copy of a file that holds a secret, and a script wraps the command only for a file that holds no
	 * secret, and is passed each file that holds one as an argument, because nothing checks a file that only a script
	 * names or keeps a sandboxed session from reading it.
	 *
	 * @param file       the file, which the reason names
	 * @param attributes the file's metadata
	 * @return the reason, which names the file and what to change, or empty if the file holds a secret safely
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static Optional<String> commandFileProblem(Path file, Attributes attributes)
	{
		Optional<String> problem = problem(file, attributes, file + ", which a command names, may hold a secret");
		// A link and a folder are refused for what they are, whoever may read them
		boolean isRefusedForItsAccessList = attributes.grantees() != null && !attributes.symbolicLink() &&
			attributes.regularFile();
		if (!isRefusedForItsAccessList)
			return problem;
		return problem.map(reason -> reason + " If others have to keep their access to the file and it holds a secret, " +
			"name a private copy of it directly in the command: CAT neither checks a file that only a script names nor " +
			"keeps a sandboxed session from reading it. If the file holds no secret, such as a public system file, you " +
			"may instead wrap the command in a script, and pass the script each file that holds a secret as an " +
			"argument.");
	}

	/**
	 * Indicates whether other users may use the file that a path leads to, so that it cannot hold a secret safely.
	 *
	 * @param path the path, which need not exist
	 * @return {@code true} if it leads to a regular file that does not hold a secret safely, as
	 *   {@link #problem(Path, Attributes)} decides of the file that its links lead to
	 * @throws NullPointerException if {@code path} is null
	 * @throws IOException          if the file's metadata cannot be read
	 */
	public static boolean isOpenToOthers(Path path) throws IOException
	{
		requireThat(path, "path").isNotNull();
		if (!Files.isRegularFile(path))
			return false;
		Path file = path.toRealPath();
		return problem(file, read(file)).isPresent();
	}

	/**
	 * Indicates whether a path leads to a file that another user owns and every user may read already, as a system's
	 * certificate file is. Denying a read of such a file keeps no secret from anyone. The decision is that of
	 * {@link #isPublicFileOfAnotherUser(UserPrincipal, UserPrincipal, Set, List)} for the file that the path's links lead
	 * to, the folders above that file and the user who runs this process.
	 *
	 * @param path the path, which need not exist
	 * @return {@code true} if it leads to such a file; {@code false} if it does not, leads to no regular file, or the
	 *   file system has no POSIX permissions
	 * @throws NullPointerException if {@code path} is null
	 * @throws IOException          if the metadata cannot be read, or the user who runs this process cannot be learned
	 */
	public static boolean isPublicFileOfAnotherUser(Path path) throws IOException
	{
		requireThat(path, "path").isNotNull();
		if (!Files.isRegularFile(path) || !path.getFileSystem().supportedFileAttributeViews().contains("posix"))
			return false;
		Path file = path.toRealPath();
		List<Set<PosixFilePermission>> folderPermissions = new ArrayList<>();
		for (Path folder = file.getParent(); folder != null; folder = folder.getParent())
			folderPermissions.add(Files.getPosixFilePermissions(folder));
		return isPublicFileOfAnotherUser(Files.getOwner(file), runningUser(), Files.getPosixFilePermissions(file),
			folderPermissions);
	}

	/**
	 * Indicates whether a file is another user's and public: a user other than the one who runs this process owns it, its
	 * mode grants other users read access, and the mode of every folder above it lets other users enter that folder.
	 *
	 * @param owner             the file's owner
	 * @param runningUser       the user who runs this process
	 * @param filePermissions   the file's permissions
	 * @param folderPermissions the permissions of each folder above the file
	 * @return {@code true} if another user owns the file and every user may read it
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static boolean isPublicFileOfAnotherUser(UserPrincipal owner, UserPrincipal runningUser,
		Set<PosixFilePermission> filePermissions, List<Set<PosixFilePermission>> folderPermissions)
	{
		requireThat(owner, "owner").isNotNull();
		requireThat(runningUser, "runningUser").isNotNull();
		requireThat(filePermissions, "filePermissions").isNotNull();
		requireThat(folderPermissions, "folderPermissions").isNotNull();
		if (owner.equals(runningUser) || !filePermissions.contains(PosixFilePermission.OTHERS_READ))
			return false;
		return folderPermissions.stream().allMatch(folder -> folder.contains(PosixFilePermission.OTHERS_EXECUTE));
	}

	/**
	 * Returns the access that a new file that holds a secret gets as it is created, so that it is never readable by
	 * another user: on a file system with POSIX permissions, mode {@code 0600}; on one with access lists, an access list
	 * that grants the account that owns the files that this process creates in the folder, alone.
	 *
	 * @param folder the existing folder that will hold the file
	 * @return the attribute to pass to the call that creates the file
	 * @throws NullPointerException if {@code folder} is null
	 * @throws IOException          if the file system reports neither POSIX permissions nor access lists, or the owner of
	 *                              a new file in the folder cannot be learned
	 */
	public static FileAttribute<?> ownerOnlyFile(Path folder) throws IOException
	{
		return ownerOnly(folder, OWNER_FILE_MODE, Set.of());
	}

	/**
	 * Creates a new file that holds a secret, with the access that {@link #ownerOnlyFile(Path)} gives it as it is
	 * created, and writes the secret's bytes to it. A file that was created is removed if the write fails.
	 *
	 * @param file  the file, which does not exist, in an existing folder
	 * @param bytes the secret's bytes, which the method does not change
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the file exists, or cannot be created or written
	 */
	public static void create(Path file, byte[] bytes) throws IOException
	{
		requireThat(file, "file").isNotNull();
		requireThat(bytes, "bytes").isNotNull();
		try (SeekableByteChannel channel = Files.newByteChannel(file, EnumSet.of(StandardOpenOption.CREATE_NEW,
			StandardOpenOption.WRITE), ownerOnlyFile(file.toAbsolutePath().getParent())))
		{
			ByteBuffer buffer = ByteBuffer.wrap(bytes);
			while (buffer.hasRemaining())
				channel.write(buffer);
		}
		catch (IOException | RuntimeException e)
		{
			try
			{
				Files.deleteIfExists(file);
			}
			catch (IOException suppressed)
			{
				e.addSuppressed(suppressed);
			}
			throw e;
		}
	}

	/**
	 * Returns the access that a new folder that holds secrets gets as it is created, so that no other user may list or
	 * enter it: on a file system with POSIX permissions, mode {@code 0700}; on one with access lists, an access list that
	 * grants the account that owns the files that this process creates in the parent folder, alone, and that the
	 * folder's new files and folders inherit.
	 *
	 * @param parent the existing folder that will hold the new folder
	 * @return the attribute to pass to the call that creates the folder
	 * @throws NullPointerException if {@code parent} is null
	 * @throws IOException          if the file system reports neither POSIX permissions nor access lists, or the owner of
	 *                              a new file in the parent cannot be learned
	 */
	public static FileAttribute<?> ownerOnlyFolder(Path parent) throws IOException
	{
		return ownerOnly(parent, OWNER_FOLDER_MODE, EnumSet.of(AclEntryFlag.FILE_INHERIT,
			AclEntryFlag.DIRECTORY_INHERIT));
	}

	/**
	 * Returns the access that a new file or folder that holds a secret gets as it is created.
	 *
	 * @param parent   the existing folder that will hold it
	 * @param mode     the mode on a file system with POSIX permissions
	 * @param aclFlags the inheritance of the access list's entry on a file system with access lists
	 * @return the attribute
	 * @throws IOException if the file system reports neither, or the owner of a new file in the parent cannot be learned
	 */
	private static FileAttribute<?> ownerOnly(Path parent, Set<PosixFilePermission> mode, Set<AclEntryFlag> aclFlags)
		throws IOException
	{
		requireThat(parent, "parent").isNotNull();
		Set<String> views = parent.getFileSystem().supportedFileAttributeViews();
		if (views.contains("posix"))
			return PosixFilePermissions.asFileAttribute(mode);
		if (views.contains("acl"))
		{
			AclEntry owner = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(newFileOwner(parent)).
				setPermissions(EnumSet.allOf(AclEntryPermission.class)).setFlags(aclFlags).build();
			return new FileAttribute<List<AclEntry>>()
			{
				@Override
				public String name()
				{
					return "acl:acl";
				}

				@Override
				public List<AclEntry> value()
				{
					return List.of(owner);
				}
			};
		}
		throw new IOException("The file system of " + parent + " reports neither POSIX permissions nor an access " +
			"list, so CAT cannot create a file there that its owner alone may read.");
	}

	/**
	 * Returns the user who runs this process: the owner of a new file, even when that user has no account entry.
	 *
	 * @return the user
	 * @throws IOException if an empty file cannot be created in the temporary folder, or its owner cannot be read
	 */
	private static UserPrincipal runningUser() throws IOException
	{
		return newFileOwner(Path.of(System.getProperty("java.io.tmpdir")));
	}

	/**
	 * Returns the account that owns a file that this process creates in a folder. It can differ from the folder's own
	 * owner: on Windows a folder that the Administrators group owns, as a temporary folder can be, holds new files that
	 * the user who creates them owns.
	 *
	 * @param folder the existing folder
	 * @return the owner
	 * @throws IOException if an empty file cannot be created in the folder, or its owner cannot be read
	 */
	private static UserPrincipal newFileOwner(Path folder) throws IOException
	{
		Path probe = Files.createTempFile(folder, ".owner-", ".tmp");
		try
		{
			return Files.getOwner(probe, NOFOLLOW_LINKS);
		}
		finally
		{
			Files.delete(probe);
		}
	}

	/**
	 * Returns what keeps a file with POSIX permissions from holding a secret safely.
	 *
	 * @param file        the file
	 * @param subject     what the reason says of the file before it names what the mode grants
	 * @param permissions the file's permissions
	 * @return the reason, or empty if the file grants group and other nothing
	 */
	private static Optional<String> posixProblem(Path file, String subject, Set<PosixFilePermission> permissions)
	{
		StringJoiner granted = new StringJoiner(", ");
		for (PosixFilePermission permission : SHARED_ORDER)
		{
			if (permissions.contains(permission))
				granted.add(SHARED_PERMISSIONS.get(permission));
		}
		if (granted.length() == 0)
			return Optional.empty();
		return Optional.of(subject + ", but its mode grants " + granted + ". Clear those permissions, " +
			"for example with chmod go= " + file + ", so that its owner alone may use it.");
	}

	/**
	 * Returns what keeps a file with an access list from holding a secret safely.
	 *
	 * @param subject  what the reason says of the file before it names whom the list grants access
	 * @param owner    the name of the file's owner
	 * @param grantees the names of the users and groups to which the access list allows access
	 * @return the reason, or empty if the list grants access to no one but the owner, {@code SYSTEM} and
	 *   Administrators
	 */
	private static Optional<String> aclProblem(String subject, String owner, List<String> grantees)
	{
		List<String> others = new ArrayList<>();
		for (String grantee : grantees)
		{
			String account = grantee.substring(grantee.lastIndexOf('\\') + 1).toLowerCase(Locale.ROOT);
			boolean trusted = grantee.equalsIgnoreCase(owner) || WINDOWS_TRUSTED.contains(account);
			if (!trusted)
				others.add(grantee);
		}
		if (others.isEmpty())
			return Optional.empty();
		return Optional.of(subject + ", but its access list also grants access to " +
			String.join(", ", others) + ". Remove those entries so that only its owner, SYSTEM and Administrators may " +
			"use it.");
	}
}
