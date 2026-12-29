package com.holdmyspot.cat.common.optimizer.cli.test;

import static java.nio.file.StandardOpenOption.APPEND;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.WRITE;

import com.holdmyspot.cat.common.test.ChildJvm;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Plays, in a separate JVM for {@link HookCheckTest}, a hook that exits at once and leaves behind a process that keeps
 * one of the hook's outputs open without writing to it. It stands for a hook that starts a background process on
 * Windows, which has no POSIX shell to write one.
 */
public final class OutputHolderHook
{
	/**
	 * Prevents instantiation.
	 */
	private OutputHolderHook()
	{
	}

	/**
	 * With {@code start}, the output to keep open ({@code output} or {@code error}), the absolute path of the release
	 * file and that of the identifier file, starts the process that keeps the output open, appends that process's
	 * identifier as a line to the identifier file, which it creates if missing, and exits. With {@code hold} and the
	 * release file, runs until it can lock that file.
	 *
	 * @param args the arguments that the mode takes
	 * @throws IOException if the process cannot be started, or a file cannot be written or locked
	 */
	public static void main(String[] args) throws IOException
	{
		if (args[0].equals("hold"))
		{
			try (FileChannel channel = FileChannel.open(Path.of(args[1]), WRITE);
				FileLock _ = channel.lock())
			{
				return;
			}
		}
		ProcessBuilder builder = new ProcessBuilder(ChildJvm.command(List.of("-XX:TieredStopAtLevel=1",
			"-XX:+UseSerialGC"), OutputHolderHook.class, "hold", args[2])).
			redirectOutput(ProcessBuilder.Redirect.DISCARD).
			redirectError(ProcessBuilder.Redirect.DISCARD);
		if (args[1].equals("output"))
			builder.redirectOutput(ProcessBuilder.Redirect.INHERIT);
		else
			builder.redirectError(ProcessBuilder.Redirect.INHERIT);
		// The process outlives this one, so nothing here waits for it or closes it
		Files.writeString(Path.of(args[3]), builder.start().pid() + "\n", CREATE, APPEND);
	}
}
