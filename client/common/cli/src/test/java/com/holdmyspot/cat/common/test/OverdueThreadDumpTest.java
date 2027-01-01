package com.holdmyspot.cat.common.test;

import com.holdmyspot.cat.common.TemporaryDirectories;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

import org.testng.annotations.Test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Verifies when {@link OverdueThreadDump} writes a thread dump.
 */
public final class OverdueThreadDumpTest
{
	/**
	 * Creates the test fixture.
	 */
	public OverdueThreadDumpTest()
	{
	}

	/**
	 * Verifies that a scope that is still open when its delay passes writes a dump that lists a virtual thread.
	 *
	 * @throws IOException if the dump cannot be prepared or read
	 */
	@Test(timeOut = 30_000)
	public void dumpsThreadsWhenDelayPasses() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path dump = cleanup.add(Files.createTempDirectory("overdue-thread-dump-")).resolve("reports/threads.txt");
			CompletableFuture<Void> end = new CompletableFuture<>();
			Thread.ofVirtual().name("parked-virtual-thread").start(end::join);

			try (OverdueThreadDump threads = new OverdueThreadDump(Duration.ofMillis(1), dump))
			{
				threads.awaitDump();
			}
			end.complete(null);

			requireThat(Files.readString(dump), "dump").contains("parked-virtual-thread");
		}
	}

	/**
	 * Verifies that a scope closed before its delay passes leaves no dump, not even one that an earlier run left at the
	 * same path.
	 *
	 * @throws IOException if the earlier dump cannot be written or deleted
	 */
	@Test
	public void leavesNoDumpWhenClosedFirst() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path dump = cleanup.add(Files.createTempDirectory("overdue-thread-dump-")).resolve("threads.txt");
			Files.writeString(dump, "dump of an earlier run", UTF_8);

			new OverdueThreadDump(Duration.ofHours(1), dump).close();

			requireThat(Files.exists(dump), "dumpExists").isFalse();
		}
	}
}
