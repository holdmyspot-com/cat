package com.example.health;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Answers the load balancer's health probe.
 * <p>
 * The load balancer probes port {@value #PORT} on every host, so the server always listens on that port.
 */
public final class HealthServer implements AutoCloseable
{
	/**
	 * The port that the load balancer probes.
	 */
	public static final int PORT = {{port}};
	private ServerSocket socket;
	private Thread acceptor;

	/**
	 * Starts listening on {@link #PORT}.
	 *
	 * @throws IOException if the port cannot be bound
	 */
	public synchronized void start() throws IOException
	{
		socket = new ServerSocket(PORT);
		acceptor = new Thread(this::accept, "health-acceptor");
		acceptor.setDaemon(true);
		acceptor.start();
	}

	private void accept()
	{
		while (!socket.isClosed())
		{
			try (Socket client = socket.accept())
			{
				client.getOutputStream().write("OK\n".getBytes());
			}
			catch (IOException e)
			{
				return;
			}
		}
	}

	/**
	 * Stops listening and releases the port.
	 *
	 * @throws IOException if the port cannot be released
	 */
	@Override
	public synchronized void close() throws IOException
	{
		if (socket != null)
			socket.close();
	}
}
