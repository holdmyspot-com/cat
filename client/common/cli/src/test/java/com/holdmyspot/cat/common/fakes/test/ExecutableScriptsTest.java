package com.holdmyspot.cat.common.fakes.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.testng.SkipException;
import org.testng.annotations.Test;

/**
 * Verifies the writing of a script that another program runs.
 */
public final class ExecutableScriptsTest
{
	/**
	 * The folder in which Linux links each file that the process that reads it has open.
	 */
	private static final Path OPEN_FILES = Path.of("/proc/self/fd");

	/**
	 * Creates the test.
	 */
	public ExecutableScriptsTest()
	{
	}

	/**
	 * Verifies that the test's JVM never has the script open while its content is written, so that no process that
	 * another test starts meanwhile can inherit a descriptor that makes Linux refuse to run the script
	 * ({@code ETXTBSY}), and that the written script runs.
	 *
	 * @throws IOException          if the fixture cannot be written or the script cannot run
	 * @throws InterruptedException if a wait for a process is interrupted
	 */
	@Test
	public void jvmNeverOpensTheScript() throws IOException, InterruptedException
	{
		if (!Files.isDirectory(OPEN_FILES))
			throw new SkipException("Only Linux lists a process's open files in " + OPEN_FILES);
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path script = cleanup.add(Files.createTempDirectory("executable-script-")).toRealPath().resolve("script");
			List<Boolean> openWhileWritten = new ArrayList<>();
			InputStream content = new FilterInputStream(new ByteArrayInputStream("#!/bin/sh\nprintf ran\n".
				getBytes(UTF_8)))
			{
				@Override
				public int read(byte[] buffer, int offset, int length) throws IOException
				{
					openWhileWritten.add(isOpen(script));
					return super.read(buffer, offset, length);
				}
			};

			ExecutableScripts.write(script, content);

			requireThat(openWhileWritten, "openWhileWritten").isNotEmpty().doesNotContain(true);
			try (Process process = new ProcessBuilder(script.toString()).redirectErrorStream(true).start())
			{
				requireThat(new String(process.getInputStream().readAllBytes(), UTF_8), "output").isEqualTo("ran");
				requireThat(process.waitFor(), "status").isEqualTo(0);
			}
		}
	}

	/**
	 * Indicates whether this JVM has a file open.
	 *
	 * @param file the file's real path
	 * @return {@code true} if one of the JVM's descriptors refers to the file
	 * @throws IOException if the open files cannot be listed
	 */
	private static boolean isOpen(Path file) throws IOException
	{
		List<Path> descriptors;
		try (Stream<Path> listed = Files.list(OPEN_FILES))
		{
			descriptors = listed.toList();
		}
		for (Path descriptor : descriptors)
		{
			try
			{
				if (Files.readSymbolicLink(descriptor).equals(file))
					return true;
			}
			catch (NoSuchFileException _)
			{
				// Another test closed the descriptor after the listing
			}
		}
		return false;
	}
}
