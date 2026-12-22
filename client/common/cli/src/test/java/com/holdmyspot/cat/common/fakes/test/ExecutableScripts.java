package com.holdmyspot.cat.common.fakes.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.ExecutableFiles;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

/**
 * Writes the shell scripts that a test has another program run, on Linux and macOS.
 * <p>
 * A process that any thread of the JVM starts while the JVM has a file open for writing inherits the open file until it
 * runs its own program, and Linux refuses to run the file until then ({@code ETXTBSY}, which a shell reports with exit
 * status 126). The JVM can retry a start of its own, as {@link ExecutableFiles} does, but not one that another program
 * makes. The script is therefore written by a separate process, and the JVM never opens it.
 */
public final class ExecutableScripts
{
	/**
	 * Writes an executable script.
	 *
	 * @param script the file to write
	 * @param text   the script's text
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the script cannot be written
	 * @throws InterruptedException if the wait for the script to be written is interrupted
	 */
	public static void write(Path script, String text) throws IOException, InterruptedException
	{
		requireThat(text, "text").isNotNull();
		write(script, new ByteArrayInputStream(text.getBytes(UTF_8)));
	}

	/**
	 * Writes an executable script.
	 *
	 * @param script  the file to write
	 * @param content the script's content, which is read to its end
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the script cannot be written
	 * @throws InterruptedException if the wait for the script to be written is interrupted
	 */
	public static void write(Path script, InputStream content) throws IOException, InterruptedException
	{
		requireThat(script, "script").isNotNull();
		requireThat(content, "content").isNotNull();
		Process writer = new ProcessBuilder("sh", "-c", "cat > \"$1\"", "sh", script.toString()).
			redirectErrorStream(true).start();
		try (writer)
		{
			try (OutputStream input = writer.getOutputStream())
			{
				content.transferTo(input);
			}
			String printed = new String(writer.getInputStream().readAllBytes(), UTF_8);
			int status = writer.waitFor();
			if (status != 0)
				throw new IOException("Cannot write " + script + ", status " + status + ": " + printed);
		}
		// Changing the mode does not open the file
		Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"));
	}

	/**
	 * Prevents construction.
	 */
	private ExecutableScripts()
	{
	}
}
