package com.holdmyspot.cat.common.runner.test;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.proposal.HookReport;
import com.holdmyspot.cat.common.runner.HookComparisonResult;
import com.holdmyspot.cat.common.runner.HookRead;
import com.holdmyspot.cat.common.runner.HookComparisonLaunch;
import com.holdmyspot.cat.common.runner.HookComparisonRequest;
import com.holdmyspot.cat.common.runner.RequestArchive;
import com.holdmyspot.cat.common.runner.RequestLimits;
import com.holdmyspot.cat.common.runner.TrialPluginInput;
import com.holdmyspot.cat.common.runner.policy.HostAccess;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static org.testng.Assert.expectThrows;

/**
 * Verifies the comparison inputs crossing the owner request boundary.
 */
public final class HookComparisonRequestTest
{
	private static final JsonMapper JSON = JsonMapper.builder().build();

	/**
	 * Confirms that the runner's result document carries the hooks whose output is unfinished to the caller.
	 *
	 * @throws IOException if the document cannot be parsed
	 */
	@Test
	public void resultKeepsUnfinishedHooks() throws IOException
	{
		// Requirement: R-I254
		HookComparisonResult result = new HookComparisonResult(new HookReport(1, List.of()), List.of(),
			List.of("startup hook did not finish its standard output in a trial's workspace"), List.of());

		HookComparisonResult parsed = HookComparisonResult.parse(result.document(JSON));

		requireThat(parsed, "parsed").isEqualTo(result);
	}

	/**
	 * Confirms that the runner's result document carries every slow read to the caller, with each time that the read
	 * has and without the ones that never came.
	 *
	 * @throws IOException if the document cannot be parsed
	 */
	@Test
	public void resultKeepsSlowReads() throws IOException
	{
		// Requirement: R-I254
		HookRead closed = new HookRead(Duration.ofMillis(40),
			Optional.of(Duration.ofMillis(3_000)), Optional.empty(), Duration.ofMillis(3_100), HookRead.EndedBy.CLOSED,
			Optional.empty(), Optional.empty());
		HookRead abandoned = new HookRead(Duration.ofMillis(40), Optional.empty(),
			Optional.of(Duration.ofMillis(5_000)), Duration.ofMillis(35_000), HookRead.EndedBy.ABANDONED,
			Optional.of(HookRead.WaitingFor.CALL), Optional.of("D"));
		HookReport report = new HookReport(1, List.of(), List.of(
			new HookReport.SlowRead("startup hook", false, HookReport.RunKind.SESSION, HookReport.StreamKind.OUTPUT,
				Duration.ofSeconds(5), closed),
			new HookReport.SlowRead("startup hook", false, HookReport.RunKind.TRIAL, HookReport.StreamKind.ERROR,
				Duration.ofSeconds(5), abandoned)));
		HookComparisonResult result = new HookComparisonResult(report, List.of(), List.of(), List.of());

		HookComparisonResult parsed = HookComparisonResult.parse(result.document(JSON));

		requireThat(parsed, "parsed").isEqualTo(result);
		// Reading the written text again gives numbers of equal values the same node type as the expected text's
		requireThat(JSON.readTree(result.document(JSON).path("slow_reads").toString()), "slowReads").
			isEqualTo(JSON.readTree("""
				[{"hook": "startup hook", "compared": false, "run": "session", "stream": "output", "limit_ms": 5000,
				"exit_ms": 40, "last_output_ms": 3000, "end_ms": 3100, "ended_by": "closed"},
				{"hook": "startup hook", "compared": false, "run": "trial", "stream": "error", "limit_ms": 5000,
				"exit_ms": 40, "end_asked_ms": 5000, "end_ms": 35000, "ended_by": "abandoned", "waiting_for": "call",
				"reader_state": "D"}]"""));
	}

	/**
	 * Confirms that a stored report whose slow read has {@code held_ms}, and {@code pipe} as what it waited for, is read,
	 * with that read as one that waited in a call, and that writing it again writes neither.
	 *
	 * @throws IOException if a document cannot be parsed
	 */
	@Test
	public void readsRetiredReadFields() throws IOException
	{
		// Requirement: R-I254
		JsonNode stored = JSON.readTree("""
			[{"hook": "startup hook", "compared": false, "run": "trial", "stream": "error", "limit_ms": 5000,
			"held_ms": 3, "exit_ms": 40, "end_asked_ms": 5000, "end_ms": 35000, "ended_by": "abandoned",
			"waiting_for": "pipe", "reader_state": "D"}]""");

		HookReport report = new HookReport(1, List.of(), HookComparisonResult.parseSlowReads(stored));
		HookComparisonResult result = new HookComparisonResult(report, List.of(), List.of(), List.of());

		// Reading the written text again gives numbers of equal values the same node type as the expected text's
		requireThat(JSON.readTree(result.document(JSON).path("slow_reads").toString()), "slowReads").
			isEqualTo(JSON.readTree("""
				[{"hook": "startup hook", "compared": false, "run": "trial", "stream": "error", "limit_ms": 5000,
				"exit_ms": 40, "end_asked_ms": 5000, "end_ms": 35000, "ended_by": "abandoned", "waiting_for": "call",
				"reader_state": "D"}]"""));
	}

	/**
	 * Confirms that the private launch preserves the broker's selected executables and complete owner policy.
	 *
	 * @throws IOException if the launch cannot be written or read
	 */
	@Test
	public void preservesBrokerLaunchPolicy() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("hook-launch-")).toRealPath();
			Path project = root.resolve("project");
			Path denied = project.resolve("private");
			ParentPolicy policy = new ParentPolicy(true, List.of(project), List.of(denied), List.of(denied),
				List.of(denied.resolve("public")), HostAccess.listed(Set.of("api.example.com")), true,
				List.of(root.resolve("trusted")));
			HookComparisonLaunch launch = new HookComparisonLaunch(project, root.resolve("captured"),
				root.resolve("codex"), root.resolve("bin/codex"), root.resolve("bin/bwrap"), policy);
			ByteArrayOutputStream pipe = new ByteArrayOutputStream();
			launch.write(JSON, pipe);

			HookComparisonLaunch received = HookComparisonLaunch.read(JSON, new ByteArrayInputStream(pipe.toByteArray()));

			requireThat(received, "received").isEqualTo(launch);
		}
	}

	/**
	 * Confirms that the archive carries both workspace copies and retains plugin provenance by position.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void archivesBothWorkspacesAndPlugins() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("hook-request-")).toRealPath();
			Path staged = Files.createDirectories(root.resolve("workspace"));
			Path built = Files.createDirectory(root.resolve("built"));
			Path installed = Files.createDirectory(root.resolve("installed"));
			Files.writeString(built.resolve("content"), "built plugin");
			Files.writeString(installed.resolve("content"), "installed plugin");
			HookComparisonRequest sent = new HookComparisonRequest(staged, List.of(
				new TrialPluginInput(built, Optional.empty()),
				new TrialPluginInput(installed, Optional.of("docs@market"))));
			Files.writeString(Files.createDirectories(sent.production()).resolve("notes"), "conventions");
			Files.createDirectories(sent.trial());
			Path requests = Files.createDirectory(root.resolve("requests"));
			String id = sent.publish(JSON, requests);
			Path extracted = Files.createDirectory(root.resolve("captured"));
			RequestArchive.unpack(requests.resolve(id + ".tar"), extracted, RequestLimits.UNBOUNDED);

			HookComparisonRequest received = HookComparisonRequest.read(JSON, extracted);

			requireThat(Files.readString(received.production().resolve("notes")), "production").
				isEqualTo("conventions");
			requireThat(Files.notExists(received.trial().resolve("notes")), "trialHasNoNotes").isTrue();
			requireThat(received.plugins().stream().map(TrialPluginInput::installedId).toList(), "provenance").
				isEqualTo(List.of(Optional.empty(), Optional.of("docs@market")));
			requireThat(Files.readString(received.plugins().getLast().path().resolve("content")), "plugin").
				isEqualTo("installed plugin");
		}
	}

	/**
	 * Confirms that a caller cannot choose a command, a host workspace path or an isolated native home.
	 *
	 * @throws IOException if fixture I/O fails
	 */
	@Test
	public void refusesCallerSuppliedAuthority() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("hook-request-")).toRealPath();
			HookComparisonRequest captured = new HookComparisonRequest(root.resolve("project"), List.of());
			Files.createDirectories(captured.production());
			Files.createDirectories(captured.trial());
			Path manifest = root.resolve("request.json");
			ObjectNode value = JSON.createObjectNode().put("format_version", 1).put("project", "project");
			Files.writeString(manifest, value.put("command", "unexpected").toString());
			requireThat(expectThrows(IOException.class, () -> HookComparisonRequest.read(JSON, root)).getMessage(),
				"command").contains("may not choose command");

			value.remove("command");
			Files.writeString(manifest, value.put("project", root.toString()).toString());
			requireThat(expectThrows(IOException.class, () -> HookComparisonRequest.read(JSON, root)).getMessage(),
				"hostPath").contains("must name the archive entry");

			Files.writeString(manifest, value.put("project", "project").toString());
			Files.createDirectory(captured.trial().getParent().resolve("home"));
			requireThat(expectThrows(IOException.class, () -> HookComparisonRequest.read(JSON, root)).getMessage(),
				"home").contains("Unexpected hook comparison workspace entry: home");
		}
	}
}
