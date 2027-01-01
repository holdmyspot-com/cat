package com.holdmyspot.cat.common.test;

import com.sun.management.HotSpotDiagnosticMXBean;
import com.sun.management.HotSpotDiagnosticMXBean.ThreadDumpFormat;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

/**
 * Writes the stacks of the JVM's threads, virtual threads included, to a file if this scope is still open after a
 * delay. A test keeps one open around its body, with a delay somewhat shorter than its {@code timeOut}, so that a run
 * that exceeds the timeout leaves a record of what its threads were doing. A daemon platform thread waits and writes.
 */
public final class OverdueThreadDump implements AutoCloseable
{
	/**
	 * The directory that receives Surefire's test reports, relative to the module directory in which the tests run. A
	 * dump written there is kept together with the reports of its run.
	 */
	public static final Path SUREFIRE_REPORTS = Path.of("target/surefire-reports");
	/**
	 * Reaches zero when the scope is closed.
	 */
	private final CountDownLatch closed = new CountDownLatch(1);
	/**
	 * Completes when the dump is written or the scope is closed before the delay passes, and exceptionally when the dump
	 * cannot be written.
	 */
	private final CompletableFuture<Void> watch;

	/**
	 * Opens the scope and starts the delay. Deletes the file that already exists at {@code file}, such as the dump of an
	 * earlier run, so that a file found there afterward is this scope's dump.
	 *
	 * @param delay how long the scope may stay open before the dump is written
	 * @param file  the file that receives the dump; its missing parent directories are created
	 * @throws NullPointerException     if {@code delay} or {@code file} are null
	 * @throws IllegalArgumentException if {@code delay} is not positive
	 * @throws IOException              if the existing file cannot be deleted
	 */
	public OverdueThreadDump(Duration delay, Path file) throws IOException
	{
		requireThat(delay, "delay").isGreaterThan(Duration.ZERO);
		requireThat(file, "file").isNotNull();
		Path absoluteFile = file.toAbsolutePath();
		Files.deleteIfExists(absoluteFile);

		this.watch = CompletableFuture.runAsync(() -> dumpUnlessClosed(delay, absoluteFile),
			task -> Thread.ofPlatform().daemon().name("overdue-thread-dump").start(task));
	}

	/**
	 * Waits until the delay has passed and the dump is written. Returns without a dump if the scope was closed before the
	 * delay passed.
	 *
	 * @throws CompletionException if the dump cannot be written
	 */
	public void awaitDump()
	{
		watch.join();
	}

	/**
	 * Closes the scope. If the delay passed first, returns once the dump is written.
	 *
	 * @throws CompletionException if the dump cannot be written
	 */
	@Override
	public void close()
	{
		closed.countDown();
		watch.join();
	}

	/**
	 * Writes the dump unless the scope is closed before the delay passes.
	 *
	 * @param delay how long to wait for the scope to be closed
	 * @param file  the absolute path of the file that receives the dump
	 * @throws UncheckedIOException if the dump cannot be written
	 */
	private void dumpUnlessClosed(Duration delay, Path file)
	{
		try
		{
			if (closed.await(delay.toNanos(), TimeUnit.NANOSECONDS))
				return;
			Files.createDirectories(file.getParent());
			ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class).dumpThreads(file.toString(),
				ThreadDumpFormat.TEXT_PLAIN);
		}
		catch (InterruptedException e)
		{
			// No other code holds this thread, so nothing interrupts it
			throw new AssertionError(e);
		}
		catch (IOException e)
		{
			throw new UncheckedIOException(e);
		}
	}
}
