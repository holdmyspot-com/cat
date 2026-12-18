package com.example.health;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.Socket;
import org.junit.jupiter.api.Test;

class HealthServerTest
{
	@Test
	void listensOnProbedPort() throws IOException
	{
		try (HealthServer server = new HealthServer())
		{
			server.start();
			try (Socket probe = new Socket("localhost", {{port}}))
			{
				assertTrue(probe.isConnected());
			}
		}
	}
}
