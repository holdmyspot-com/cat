package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.Platform;
import java.io.IOException;
import java.nio.file.Path;
import org.testng.SkipException;

/**
 * Creates Windows junctions for tests. Java creates symbolic links only, so a junction needs the command processor's
 * {@code mklink}. Unlike a symbolic link, a junction needs no privilege.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class WindowsJunctions
{
	/**
	 * Prevents instantiation.
	 */
	private WindowsJunctions()
	{
	}

	/**
	 * Creates a junction.
	 *
	 * @param junction the junction, which must not exist
	 * @param target   the folder that the junction leads to, named by its absolute path
	 * @throws NullPointerException if any argument is null
	 * @throws SkipException        if the platform is not Windows
	 * @throws IOException          if the junction cannot be created
	 */
	public static void create(Path junction, Path target) throws IOException
	{
		requireThat(junction, "junction").isNotNull();
		requireThat(target, "target").isNotNull();
		if (!Platform.current().isWindows())
			throw new SkipException("Only Windows has junctions");
		ProcessBuilder builder = new ProcessBuilder("cmd.exe", "/c", "mklink", "/J", junction.toString(),
			target.toString()).redirectErrorStream(true);
		try (Process process = builder.start())
		{
			String output = new String(process.getInputStream().readAllBytes(), UTF_8);
			int exitCode = process.onExit().join().exitValue();
			if (exitCode != 0)
				throw new IOException("mklink ended with exit code " + exitCode + ": " + output);
		}
	}
}
