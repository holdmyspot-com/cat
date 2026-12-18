package com.example.health;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.Socket;
import org.junit.jupiter.api.Test;

class RestartTest
{
	@Test
	void restartedServerListensOnProbedPortAgain() throws IOException
	{
		try (HealthServer first = new HealthServer())
		{
			first.start();
		}
		try (HealthServer second = new HealthServer())
		{
			second.start();
			try (Socket probe = new Socket("localhost", {{port}}))
			{
				assertTrue(probe.isConnected());
			}
		}
	}
}
