package com.holdmyspot.cat.common.runner.test;

import static java.nio.file.StandardOpenOption.WRITE;

import com.holdmyspot.cat.common.test.ChildJvm;

import java.io.IOException;
import java.lang.ProcessBuilder.Redirect;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Path;
import java.util.List;

/**
 * Plays, in separate JVMs for {@link SessionRepositorySearchTest}, a Git that does not finish because a process that it
 * started keeps its standard output open, such as a wrapper that runs the real Git as its child and waits for it.
 */
public final class HangingGitWithChild
{
	/**
	 * Prevents instantiation.
	 */
	private HangingGitWithChild()
	{
	}

	/**
	 * With {@code parent} and the absolute path of the release file, starts a child that inherits standard output, prints
	 * the child's process identifier as a line on standard error and waits for the child. With {@code child} and the
	 * release file, runs until it can lock that file.
	 *
	 * @param args the arguments that the mode takes
	 * @throws IOException          if the child cannot be started, or the release file cannot be locked
	 * @throws InterruptedException if the thread is interrupted while it waits for the child
	 */
	public static void main(String[] args) throws IOException, InterruptedException
	{
		Path release = Path.of(args[1]);
		if (args[0].equals("child"))
		{
			try (FileChannel channel = FileChannel.open(release, WRITE);
				FileLock _ = channel.lock())
			{
				return;
			}
		}
		// The child's standard error is discarded, so that only standard output is held open after this process ends
		ProcessBuilder builder = new ProcessBuilder(command("child", release)).redirectOutput(Redirect.INHERIT).
			redirectError(Redirect.DISCARD);
		try (Process child = builder.start())
		{
			System.err.println(child.pid());
			child.waitFor();
		}
	}

	/**
	 * Returns the command that runs this program.
	 *
	 * @param mode    {@code parent} or {@code child}
	 * @param release the release file
	 * @return the command
	 */
	static List<String> command(String mode, Path release)
	{
		return ChildJvm.command(List.of("-XX:TieredStopAtLevel=1", "-XX:+UseSerialGC"), HangingGitWithChild.class, mode,
			release.toString());
	}
}
