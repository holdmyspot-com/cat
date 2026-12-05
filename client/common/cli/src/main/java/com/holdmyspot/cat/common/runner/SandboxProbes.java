package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.runner.launcher.CommandProbe;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Optional;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The sandbox probe that shows whether a sandbox confines the command that sends a request to a session's request
 * server. Before it sends the request, the command creates a file named by the request in a folder that the session's
 * sandbox keeps its commands from writing, holding a random value that the request also carries. The server reads and
 * deletes that one file when it takes the request: a file that holds the value shows that no sandbox confined the
 * command, and a missing one that a sandbox did. A request that carries no value, or one of another form, counts as
 * one whose file is missing.
 * <p>
 * The request and the file come from the session's commands, so the server treats both as untrusted: it reads only
 * the file that the request's own name names, never follows a link, and counts only a regular file that holds exactly
 * the request's value.
 */
public final class SandboxProbes
{
	/**
	 * The request field that carries the probe's value.
	 */
	public static final String FIELD = "sandbox_probe";
	/**
	 * The number of random bytes in a probe's value.
	 */
	private static final int VALUE_BYTES = 32;
	/**
	 * The form of a probe's value: {@link #VALUE_BYTES} random bytes in lowercase hexadecimal.
	 */
	private static final Pattern VALUE = Pattern.compile("[0-9a-f]{" + VALUE_BYTES * 2 + "}");
	/**
	 * The form of a request's name, which names its probe file.
	 */
	private static final Pattern NAME = Pattern.compile("[A-Za-z0-9-]{1,128}");
	private static final SecureRandom RANDOM = new SecureRandom();

	/**
	 * Prevents construction.
	 */
	private SandboxProbes()
	{
	}

	/**
	 * Returns the probe folder in which a session's request server takes the probes of the session's commands. The
	 * commands create their files in the folder that the marker of the session's CAT session directory records, so the
	 * server takes the folder from the same marker. The marker lies in the project, which those commands may be able to
	 * write, so the server trusts it only where it names, after links, the configuration folder that the server finds
	 * itself, and then uses that folder's real path, which no link that a command changes later can redirect. Where it
	 * does not, the server uses the folder in its own configuration folder, in which a command that followed the marker
	 * created no file, so that its request counts as one whose file is missing.
	 *
	 * @param session       the session's CAT session directory
	 * @param configuration the absolute configuration folder of the session's harness, as the server finds it
	 * @param json          the JSON mapper that reads the marker
	 * @return the folder
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code configuration} is not absolute
	 */
	public static Path folder(SessionDirectory session, Path configuration, JsonMapper json)
	{
		requireThat(session, "session").isNotNull();
		requireThat(configuration, "configuration").isNotNull().isAbsolute();
		requireThat(json, "json").isNotNull();
		Path own = SessionDirectory.sandboxProbes(configuration, session.sessionId());
		Optional<SessionDirectory.Owner> owner = SessionDirectory.owner(session.directory(), json);
		if (owner.isEmpty())
			return own;
		try
		{
			Path real = configuration.toRealPath();
			if (!owner.get().configurationDirectory().toRealPath().equals(real))
				return own;
			return SessionDirectory.sandboxProbes(real, session.sessionId());
		}
		catch (IOException _)
		{
			// A folder that does not exist names no folder that the server finds
			return own;
		}
	}

	/**
	 * Deletes everything that a session's probe folder holds, without following a link, and creates the folder empty,
	 * so that no file that a command created before the server started can pass for a request's.
	 *
	 * @param folder the session's probe folder
	 * @throws NullPointerException if {@code folder} is null
	 * @throws IOException          if the folder cannot be deleted or created
	 */
	public static void recreate(Path folder) throws IOException
	{
		requireThat(folder, "folder").isNotNull();
		TemporaryDirectories.deleteRecursively(folder);
		Files.createDirectories(folder);
	}

	/**
	 * Returns the probe value that a request carries. A value that is not one that a command creates counts as none,
	 * since a request that a command sends from inside a sandbox may carry any value.
	 *
	 * @param manifest the request's manifest
	 * @return the value, or empty if the request carries none or one of another form
	 * @throws NullPointerException if {@code manifest} is null
	 */
	public static Optional<String> value(JsonNode manifest)
	{
		requireThat(manifest, "manifest").isNotNull();
		JsonNode value = manifest.path(FIELD);
		if (!value.isString() || !VALUE.matcher(value.stringValue()).matches())
			return Optional.empty();
		return Optional.of(value.stringValue());
	}

	/**
	 * Takes the probe of the command that sent a request: reads the file that the request's name names in the
	 * session's probe folder, compares it with the request's value and deletes it. A request without a value, or whose
	 * name cannot name a probe file, counts as one whose command could not create its file, so that a command that
	 * leaves the value out gets what a command that a sandbox confines gets.
	 *
	 * @param folder the session's probe folder
	 * @param name   the request's name, which names its probe file
	 * @param value  the probe value that the request carries, or empty if it carries none
	 * @return the outcome
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static CommandProbe take(Path folder, String name, Optional<String> value)
	{
		requireThat(folder, "folder").isNotNull();
		requireThat(name, "name").isNotNull();
		requireThat(value, "value").isNotNull();
		if (!NAME.matcher(name).matches())
			return new CommandProbe(folder, false);
		Path file = folder.resolve(name);
		boolean written = false;
		try
		{
			BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class,
				LinkOption.NOFOLLOW_LINKS);
			if (value.isPresent() && attributes.isRegularFile())
				written = holds(file, value.get());
		}
		catch (IOException _)
		{
			// A missing or unreadable file is a probe whose write was denied
		}
		discard(file);
		return new CommandProbe(folder, written);
	}

	/**
	 * Deletes the probe file of a request that the server takes no probe from, such as one whose archive it cannot
	 * read.
	 *
	 * @param folder the session's probe folder
	 * @param name   the request's name, which names its probe file
	 * @throws NullPointerException if any of the arguments are null
	 */
	public static void discard(Path folder, String name)
	{
		requireThat(folder, "folder").isNotNull();
		requireThat(name, "name").isNotNull();
		if (NAME.matcher(name).matches())
			discard(folder.resolve(name));
	}

	/**
	 * Deletes a probe file, or a link or folder in its place, without following a link. A file that cannot be deleted
	 * goes with the probe folder when the next server recreates it.
	 *
	 * @param file the file
	 */
	private static void discard(Path file)
	{
		try
		{
			TemporaryDirectories.deleteRecursively(file);
		}
		catch (IOException _)
		{
			// The next server start or session sweep removes it
		}
	}

	/**
	 * Indicates whether a probe file holds exactly a value. The file is read without following a link, and no further
	 * than one byte past the value's length.
	 *
	 * @param file  the file
	 * @param value the value
	 * @return {@code true} if the file holds the value and nothing else
	 * @throws IOException if the file cannot be read
	 */
	private static boolean holds(Path file, String value) throws IOException
	{
		byte[] expected = value.getBytes(StandardCharsets.US_ASCII);
		ByteBuffer content = ByteBuffer.allocate(expected.length + 1);
		try (SeekableByteChannel channel = Files.newByteChannel(file, StandardOpenOption.READ,
			LinkOption.NOFOLLOW_LINKS))
		{
			while (content.hasRemaining() && channel.read(content) >= 0)
			{
				// Reads until the buffer is full or the file ends
			}
		}
		byte[] actual = new byte[content.position()];
		content.flip().get(actual);
		return MessageDigest.isEqual(actual, expected);
	}

	/**
	 * Runs the probe of a command that sends a request to its session's request server, before the command publishes
	 * the request: creates the request's probe file, exclusively, in the session's probe folder and puts the value that
	 * the file holds into the request. A sandbox that confines the command denies the write, and the request carries
	 * the value all the same. A request whose session directory has no readable marker carries no value, and neither
	 * does a prompt optimizer's request in a harness that runs the optimizer outside its sandbox.
	 *
	 * @param manifest  the request's manifest
	 * @param requests  the directory into which the command publishes the request, in the session's CAT session
	 *                  directory
	 * @param name      the request's name
	 * @param optimizer {@code true} if the session's prompt optimizer sends the request
	 * @param json      the JSON mapper that reads the session directory's marker
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code name} cannot name a probe file
	 */
	public static void stamp(ObjectNode manifest, Path requests, String name, boolean optimizer, JsonMapper json)
	{
		requireThat(manifest, "manifest").isNotNull();
		requireThat(requests, "requests").isNotNull();
		requireThat(name, "name").matches(NAME);
		requireThat(json, "json").isNotNull();
		Path session = requests.toAbsolutePath().normalize().getParent();
		if (session == null)
			return;
		Optional<SessionDirectory.Owner> owner = SessionDirectory.owner(session, json);
		if (owner.isEmpty())
			return;
		if (optimizer && !Harness.fromCommandName(owner.get().harness()).map(Harness::optimizerInSandbox).
			orElse(true))
		{
			return;
		}
		byte[] random = new byte[VALUE_BYTES];
		RANDOM.nextBytes(random);
		String value = HexFormat.of().formatHex(random);
		try (OutputStream file = Files.newOutputStream(owner.get().sandboxProbes().resolve(name),
			StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS))
		{
			file.write(value.getBytes(StandardCharsets.US_ASCII));
		}
		catch (IOException | SecurityException _)
		{
			// The sandbox that confines the command denied the write, or hid the folder, which the server creates when it
			// starts
		}
		manifest.put(FIELD, value);
	}
}
