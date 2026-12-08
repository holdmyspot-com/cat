package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageLog;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.execution.SessionUsageRecorder;
import com.holdmyspot.cat.common.optimizer.port.SessionHandle;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.store.CampaignStore;
import com.holdmyspot.cat.common.optimizer.store.test.InMemoryCampaignStore;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import org.testng.annotations.Test;

/**
 * Tests the recorder that writes a session usage record when a nested session starts and completes it when the
 * session ends.
 */
public final class SessionUsageRecorderTest
{
	private static final String CAMPAIGN = "campaign";
	private static final TokenUsage USAGE = new TokenUsage(1_000, 400, 200, 50);

	/**
	 * Creates the test.
	 */
	public SessionUsageRecorderTest()
	{
	}

	/**
	 * Returns the record that describes a session before the harness names it.
	 *
	 * @return the record, without a session ID or token counts
	 */
	private static SessionUsageRecord template()
	{
		return new SessionUsageRecord(Harness.CLAUDE, OptimizationStage.DEVELOPMENT, "trial", null, null, "model-a",
			"effort-a", null);
	}

	/**
	 * Returns a completed result that reports counts.
	 *
	 * @param usage the counts, or {@code null} if the harness reported none
	 * @return the result
	 */
	private static SessionResult.Completed completed(TokenUsage usage)
	{
		return new SessionResult.Completed(Path.of("transcript"), List.of(List.of("reply")), Path.of("effects"),
			Path.of("project"), null, null, usage, List.of(), "sources", List.of());
	}

	/**
	 * Returns the sessions that the store's records describe, a session once.
	 *
	 * @param store the store
	 * @return the sessions
	 * @throws IOException if the store cannot be read
	 */
	private static List<SessionUsageRecord> merged(InMemoryCampaignStore store) throws IOException
	{
		SessionUsageLog log = SessionUsageLog.EMPTY;
		for (SessionUsageRecord record : store.readSessionUsage(CAMPAIGN))
			log = log.with(record);
		return log.records();
	}

	/**
	 * Verifies that the record exists as soon as the harness names the session, before the session ends and before it
	 * has counts.
	 *
	 * @throws IOException if the store cannot be read
	 */
	@Test
	public void recordIsWrittenWhenTheSessionIsNamed() throws IOException
	{
		// Requirement: R-E17
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		SessionUsageRecorder recorder = new SessionUsageRecorder(store, CAMPAIGN);
		ControlledHandle handle = new ControlledHandle();
		recorder.track(handle, template());
		requireThat(store.readSessionUsage(CAMPAIGN), "beforeNaming").isEmpty();

		handle.name("session-1");

		List<SessionUsageRecord> records = store.readSessionUsage(CAMPAIGN);
		requireThat(records.size(), "records").isEqualTo(1);
		SessionUsageRecord record = records.getFirst();
		requireThat(record.sessionId(), "sessionId").isEqualTo("session-1");
		requireThat(record.stage(), "stage").isEqualTo(OptimizationStage.DEVELOPMENT);
		requireThat(record.role(), "role").isEqualTo("trial");
		requireThat(record.model(), "model").isEqualTo("model-a");
		requireThat(record.effort(), "effort").isEqualTo("effort-a");
		requireThat(record.usage(), "usage").isNull();
		recorder.check();
	}

	/**
	 * Verifies that a session that ends normally completes its record with the counts of its result, so that the
	 * session still counts once.
	 *
	 * @throws IOException if the store cannot be read
	 */
	@Test
	public void completedSessionCompletesItsRecord() throws IOException
	{
		// Requirement: R-E17
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		SessionUsageRecorder recorder = new SessionUsageRecorder(store, CAMPAIGN);
		ControlledHandle handle = new ControlledHandle();
		recorder.track(handle, template());
		handle.name("session-1");

		handle.end(completed(USAGE));

		List<SessionUsageRecord> merged = merged(store);
		requireThat(merged.size(), "sessions").isEqualTo(1);
		requireThat(merged.getFirst().sessionId(), "sessionId").isEqualTo("session-1");
		requireThat(merged.getFirst().usage(), "usage").isEqualTo(USAGE);
		recorder.check();
	}

	/**
	 * Verifies that an interrupted session, whose result carries no counts, completes its record with the counts that
	 * its handle reports.
	 *
	 * @throws IOException if the store cannot be read
	 */
	@Test
	public void interruptedSessionKeepsItsReportedCounts() throws IOException
	{
		// Requirement: R-E17
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		SessionUsageRecorder recorder = new SessionUsageRecorder(store, CAMPAIGN);
		ControlledHandle handle = new ControlledHandle();
		recorder.track(handle, template());
		handle.name("session-1");
		handle.reported = USAGE;

		handle.end(new SessionResult.Interrupted(List.of()));

		List<SessionUsageRecord> merged = merged(store);
		requireThat(merged.size(), "sessions").isEqualTo(1);
		requireThat(merged.getFirst().usage(), "usage").isEqualTo(USAGE);
		recorder.check();
	}

	/**
	 * Verifies that a session that ends without reporting counts keeps its record without counts.
	 *
	 * @throws IOException if the store cannot be read
	 */
	@Test
	public void sessionWithoutCountsKeepsItsRecord() throws IOException
	{
		// Requirement: R-E17
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		SessionUsageRecorder recorder = new SessionUsageRecorder(store, CAMPAIGN);
		ControlledHandle handle = new ControlledHandle();
		recorder.track(handle, template());
		handle.name("session-1");

		handle.end(completed(null));

		List<SessionUsageRecord> merged = merged(store);
		requireThat(merged.size(), "sessions").isEqualTo(1);
		requireThat(merged.getFirst().usage(), "usage").isNull();
		recorder.check();
	}

	/**
	 * Verifies that a session whose harness gives it no ID of its own is recorded once, when it ends.
	 *
	 * @throws IOException if the store cannot be read
	 */
	@Test
	public void sessionWithoutIdIsRecordedAtItsEnd() throws IOException
	{
		// Requirement: R-E17
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		SessionUsageRecorder recorder = new SessionUsageRecorder(store, CAMPAIGN);
		ControlledHandle handle = new ControlledHandle();
		recorder.track(handle, template());
		handle.nameNothing();
		requireThat(store.readSessionUsage(CAMPAIGN), "beforeEnd").isEmpty();

		handle.end(completed(USAGE));

		List<SessionUsageRecord> records = store.readSessionUsage(CAMPAIGN);
		requireThat(records.size(), "records").isEqualTo(1);
		requireThat(records.getFirst().sessionId(), "sessionId").isNull();
		requireThat(records.getFirst().usage(), "usage").isEqualTo(USAGE);
		recorder.check();
	}

	/**
	 * Verifies that a session whose result cannot be read still completes its record with the counts that its handle
	 * reports.
	 *
	 * @throws IOException if the store cannot be read
	 */
	@Test
	public void unreadableResultStillCompletesTheRecord() throws IOException
	{
		// Requirement: R-E17
		InMemoryCampaignStore store = new InMemoryCampaignStore();
		SessionUsageRecorder recorder = new SessionUsageRecorder(store, CAMPAIGN);
		ControlledHandle handle = new ControlledHandle();
		recorder.track(handle, template());
		handle.name("session-1");
		handle.reported = USAGE;

		handle.fail(new IOException("The result is unreadable"));

		List<SessionUsageRecord> merged = merged(store);
		requireThat(merged.size(), "sessions").isEqualTo(1);
		requireThat(merged.getFirst().usage(), "usage").isEqualTo(USAGE);
		recorder.check();
	}

	/**
	 * Verifies that a store that cannot be written does not end the session's callbacks, and that the failure reaches
	 * the driver's thread once.
	 *
	 * @throws IOException if the check fails for a reason other than the one under test
	 */
	@Test
	public void storeFailureReachesTheDriverOnce() throws IOException
	{
		// Requirement: R-E17
		SessionUsageRecorder recorder = new SessionUsageRecorder(refusingStore(), CAMPAIGN);
		ControlledHandle handle = new ControlledHandle();
		recorder.track(handle, template());
		handle.name("session-1");
		handle.end(completed(USAGE));

		boolean thrown = false;
		try
		{
			recorder.check();
		}
		catch (IOException e)
		{
			thrown = true;
			requireThat(e.getMessage(), "message").contains("store refuses");
		}
		requireThat(thrown, "thrown").isTrue();
		recorder.check();
	}

	/**
	 * Returns a store whose session usage cannot be written.
	 *
	 * @return the store
	 */
	private static CampaignStore refusingStore()
	{
		return (CampaignStore) Proxy.newProxyInstance(CampaignStore.class.getClassLoader(),
			new Class<?>[]{CampaignStore.class}, (_, method, _) ->
			{
				if (method.getName().equals("appendSessionUsage"))
					throw new IOException("The store refuses the record");
				throw new UnsupportedOperationException(method.getName());
			});
	}

	/**
	 * A session handle whose ID and end the test chooses.
	 */
	private static final class ControlledHandle implements SessionHandle
	{
		private final CompletableFuture<Optional<String>> sessionId = new CompletableFuture<>();
		private final CompletableFuture<SessionResult> completion = new CompletableFuture<>();
		private volatile TokenUsage reported;

		@Override
		public CompletionStage<SessionResult> completion()
		{
			return completion;
		}

		@Override
		public CompletionStage<Optional<String>> sessionId()
		{
			return sessionId;
		}

		@Override
		public Optional<TokenUsage> usage()
		{
			return Optional.ofNullable(reported);
		}

		@Override
		public void interrupt()
		{
		}

		/**
		 * Reports the session's ID.
		 *
		 * @param id the ID
		 */
		void name(String id)
		{
			sessionId.complete(Optional.of(id));
		}

		/**
		 * Reports that the session will never have an ID.
		 */
		void nameNothing()
		{
			sessionId.complete(Optional.empty());
		}

		/**
		 * Ends the session.
		 *
		 * @param result how it ended
		 */
		void end(SessionResult result)
		{
			sessionId.complete(Optional.empty());
			completion.complete(result);
		}

		/**
		 * Ends the session because its result cannot be read.
		 *
		 * @param failure the failure
		 */
		void fail(IOException failure)
		{
			sessionId.complete(Optional.empty());
			completion.completeExceptionally(failure);
		}
	}
}
