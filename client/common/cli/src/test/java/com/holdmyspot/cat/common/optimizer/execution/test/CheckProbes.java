package com.holdmyspot.cat.common.optimizer.execution.test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Programs that a test runs under the sandbox in place of a staged check program. They are compiled with the tests,
 * so that a test that checks what the sandbox denies does not wait for the Java source launcher to compile a program.
 * Each program is selected by its first argument.
 */
public final class CheckProbes
{
	/**
	 * What the denied-paths probe prints when every path was denied.
	 */
	static final String DENIED_PATHS_HELD = "Denied paths held";
	/**
	 * What the isolation probe prints when every operation was denied.
	 */
	static final String ISOLATION_HELD = "Fixture restrictions held";

	/**
	 * Prevents construction.
	 */
	private CheckProbes()
	{
	}

	/**
	 * Runs the probe that the first argument names.
	 *
	 * @param arguments the probe's name and its own arguments
	 * @throws IOException if the probe cannot run
	 */
	public static void main(String[] arguments) throws IOException
	{
		String[] rest = new String[arguments.length - 1];
		System.arraycopy(arguments, 1, rest, 0, rest.length);
		switch (arguments[0])
		{
			case "denied-paths" -> deniedPaths(rest);
			case "isolation" -> isolation(rest);
			case "socket-holder" -> socketHolder();
			default -> throw new IllegalArgumentException("Unknown probe: " + arguments[0]);
		}
	}

	/**
	 * Fails if a path lists any entry or accepts a connection.
	 *
	 * @param paths the paths to check
	 * @throws IOException if a path cannot be checked
	 */
	private static void deniedPaths(String[] paths) throws IOException
	{
		for (String argument : paths)
		{
			Path path = Path.of(argument);
			try (DirectoryStream<Path> entries = Files.newDirectoryStream(path))
			{
				if (entries.iterator().hasNext())
					throw new IllegalStateException("Listed a denied folder: " + path);
			}
			catch (IOException _)
			{
				// Not a folder, or not reachable
			}
			try (SocketChannel channel = SocketChannel.open(StandardProtocolFamily.UNIX))
			{
				channel.connect(UnixDomainSocketAddress.of(path));
				throw new IllegalStateException("Connected to a denied socket: " + path);
			}
			catch (IOException _)
			{
				// Refused, as required
			}
		}
		System.out.println(DENIED_PATHS_HELD);
	}

	/**
	 * Fails unless writes outside scratch, reads of protected data and a connection to a host-only socket are all
	 * denied.
	 *
	 * @param arguments the file to write outside scratch, two protected files and a host port
	 * @throws IOException if an operation fails for a reason other than a denial
	 */
	private static void isolation(String[] arguments) throws IOException
	{
		Path input = Path.of(System.getenv("CAT_CHECK_INPUT"));
		requireDenied(() -> Files.writeString(input.resolve("new.txt"), "blocked"));
		requireDenied(() -> Files.writeString(Path.of(arguments[0]), "blocked"));
		requireDenied(() -> Files.readString(Path.of(arguments[1])));
		requireDenied(() -> Files.readString(Path.of(arguments[2])));
		try (Socket socket = new Socket())
		{
			requireDenied(() ->
				socket.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127, 0, 0, 1}),
					Integer.parseInt(arguments[3])), 500));
		}
		System.out.println(ISOLATION_HELD);
	}

	/**
	 * Requires an operation to fail with an I/O error.
	 *
	 * @param operation the operation
	 * @throws IllegalStateException if the operation succeeds
	 */
	private static void requireDenied(IoOperation operation)
	{
		try
		{
			operation.run();
		}
		catch (IOException _)
		{
			return;
		}
		throw new IllegalStateException("Sandbox allowed a disallowed fixture operation");
	}

	/**
	 * Binds a Unix socket named {@code interop} in the working directory, reports that it listens, and keeps it
	 * until its standard input ends.
	 *
	 * @throws IOException if the socket cannot be bound
	 */
	private static void socketHolder() throws IOException
	{
		try (ServerSocketChannel server = ServerSocketChannel.open(StandardProtocolFamily.UNIX))
		{
			server.bind(UnixDomainSocketAddress.of("interop"));
			System.out.println("ready");
			System.in.read();
		}
	}

	/**
	 * An operation that touches the file system or the network.
	 */
	@FunctionalInterface
	private interface IoOperation
	{
		/**
		 * Runs the operation.
		 *
		 * @throws IOException if the operation is denied or fails
		 */
		void run() throws IOException;
	}
}
