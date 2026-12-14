package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.InvalidProposalException;
import com.holdmyspot.cat.common.optimizer.contract.PromptTestLocations;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfiles;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.LintTrials;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.port.test.FakeWorkspacePort;
import com.holdmyspot.cat.common.optimizer.proposal.ContractAuthorProtocol;
import com.holdmyspot.cat.common.optimizer.proposal.DerivedProposal;
import com.holdmyspot.cat.common.optimizer.proposal.DraftDirectory;
import com.holdmyspot.cat.common.optimizer.proposal.OutputFile;
import com.holdmyspot.cat.common.optimizer.proposal.ProfileEvidence;
import com.holdmyspot.cat.common.optimizer.proposal.test.ContractToolSessions;
import com.holdmyspot.cat.common.optimizer.proposal.test.DraftFixtures;
import com.holdmyspot.cat.common.optimizer.store.test.InMemoryCampaignStore;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;

/**
 * Tests the test workspace that a lint trial receives from a prompt test whose {@code workspace/} links to a tracked
 * project directory. The prompt test is authored in a contract author session, stored the way the optimizer stores a
 * draft, restored against the user's project, and linted. No harness or model runs.
 */
public final class LintTestWorkspaceTest
{
	private static final ProfileEvidence PROFILES = new ProfileEvidence(ContractFixtures.ONE_PROFILE,
		ContractFixtures.ranking(ContractFixtures.ONE_PROFILE), Map.of());
	/**
	 * The report that the project tracks as {@code queues/billing.md}.
	 */
	private static final String BILLING = "Billing queue: 3 open reports.\n";
	/**
	 * The report that the project tracks as {@code queues/shipping.md}.
	 */
	private static final String SHIPPING = "Shipping queue: 1 open report.\n";
	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public LintTestWorkspaceTest()
	{
	}

	/**
	 * A lint trial of a stored draft whose test links its {@code workspace/queues} to the project's {@code queues}
	 * directory receives a workspace that holds each report as a regular file with the project's content, and its
	 * request names that workspace.
	 *
	 * @throws IOException              if the test directory cannot be used
	 * @throws InterruptedException     if the thread is interrupted
	 * @throws InvalidProposalException if the stored draft is refused
	 */
	@Test
	public void trialReceivesLinkedProjectDirectory() throws IOException, InterruptedException,
		InvalidProposalException
	{
		// Requirement: R-I172
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(cleanup);
			Path heldOut = cleanup.add(Files.createTempDirectory("lint-linked-held-out-"));
			Authored authored = author(cleanup, project, heldOut);

			requireReports(cleanup, project, authored.restored().contract());
		}
	}

	/**
	 * The proposal that the contract author session produced, which lint runs on before CAT stores the draft, gives a
	 * lint trial the same workspace as the proposal restored from the stored draft.
	 *
	 * @throws IOException              if the test directory cannot be used
	 * @throws InterruptedException     if the thread is interrupted
	 * @throws InvalidProposalException if the draft is refused
	 */
	@Test
	public void authoredProposalReachesTrials() throws IOException, InterruptedException, InvalidProposalException
	{
		// Requirement: R-I172
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(cleanup);
			Path heldOut = cleanup.add(Files.createTempDirectory("lint-linked-held-out-"));
			Authored authored = author(cleanup, project, heldOut);

			requireReports(cleanup, project, authored.derived().contract());
		}
	}

	/**
	 * A contract that is written as JSON and read again, as CAT stores a contract, still gives each lint trial the
	 * linked reports.
	 *
	 * @throws IOException              if the test directory cannot be used
	 * @throws InterruptedException     if the thread is interrupted
	 * @throws InvalidProposalException if the draft or the contract JSON is refused
	 */
	@Test
	public void storedContractJsonKeepsLinkedFiles() throws IOException, InterruptedException,
		InvalidProposalException
	{
		// Requirement: R-I172
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(cleanup);
			Path heldOut = cleanup.add(Files.createTempDirectory("lint-linked-held-out-"));
			Authored authored = author(cleanup, project, heldOut);
			ProposalSchema schema = new ProposalSchema(json);
			Contract read = schema.parse(schema.toJson(authored.restored().contract()));

			requireReports(cleanup, project, read);
		}
	}

	/**
	 * A stored draft whose link reaches a project directory that no longer holds a report is refused when CAT restores
	 * the proposal, with a problem that names the prompt test's link, so that no lint trial runs with an empty
	 * workspace.
	 *
	 * @throws IOException              if the test directory cannot be used
	 * @throws InvalidProposalException if the draft is refused before it is stored
	 */
	@Test
	public void restoreRefusesLinkToEmptyDirectory() throws IOException, InvalidProposalException
	{
		// Requirement: R-I172
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path project = project(cleanup);
			Path heldOut = cleanup.add(Files.createTempDirectory("lint-linked-held-out-"));
			Authored authored = author(cleanup, project, heldOut);
			Files.delete(project.resolve("queues/billing.md"));
			Files.delete(project.resolve("queues/shipping.md"));
			ContractAuthorProtocol author = ContractToolSessions.contractAuthor(json, _ -> OptionalLong.empty(), project);
			Path draft = heldOut.resolve("drafts/1");
			try
			{
				author.proposal(authored.derived().derivation(), draft, "skill: release-notes", PROFILES,
					ContractFixtures.SALT);
				requireThat(false, "refused").isTrue();
			}
			catch (InvalidProposalException e)
			{
				String link = Path.of(".cat/tests/CLAUDE/formatting/workspace/queues").toString();
				requireThat(e.problems().toString(), "problems").contains(link).contains("holds no file");
			}
		}
	}

	/**
	 * Returns a project that tracks two reports.
	 *
	 * @param cleanup the directories that the test removes
	 * @return the project
	 * @throws IOException if a file cannot be written
	 */
	private static Path project(TemporaryDirectories cleanup) throws IOException
	{
		Path project = cleanup.add(Files.createTempDirectory("lint-linked-project-")).toRealPath();
		Files.writeString(project.resolve("CLAUDE.md"), "Answer in the requested tone.\n", UTF_8);
		Files.createDirectories(project.resolve("queues"));
		Files.writeString(project.resolve("queues/billing.md"), BILLING, UTF_8);
		Files.writeString(project.resolve("queues/shipping.md"), SHIPPING, UTF_8);
		return project;
	}

	/**
	 * Lints a contract and requires every lint trial to receive both reports with the project's content.
	 *
	 * @param cleanup  the directories that the test removes
	 * @param project  the user's project
	 * @param contract the contract that lint runs on
	 * @throws IOException          if a file cannot be used
	 * @throws InterruptedException if the thread is interrupted
	 */
	private void requireReports(TemporaryDirectories cleanup, Path project, Contract contract)
		throws IOException, InterruptedException
	{
		Contract lintable = lintable(contract);
		Path directory = cleanup.add(Files.createTempDirectory("lint-linked-run-"));
		SessionScript claude = new SessionScript(directory.resolve("claude"), _ -> "pass");
		FakeWorkspacePort workspace = LintFixture.workspace(directory);
		LintTrials lint = LintFixture.lint(claude, workspace, 4, new InMemoryCampaignStore());
		Set<Path> excluded = PromptTestLocations.excluded(lintable, Path.of("CLAUDE.md"), project);
		lint.run(lintable, LintFixture.sources(Harness.CLAUDE, excluded), LintFixture.tests("formatting"), Map.of(), _ ->
		{
		}, null);

		List<SessionRequest> trials = claude.requests(SessionRole.TRIAL);
		requireThat(trials, "trials").isNotEmpty();
		for (SessionRequest request : trials)
		{
			requireThat(request.files().isEmpty(), "workspaceIsEmpty").isFalse();
			Path received = cleanup.add(Files.createTempDirectory("lint-linked-received-"));
			request.files().write(received);
			requireThat(Files.readString(received.resolve("queues/billing.md"), UTF_8), "billing").isEqualTo(BILLING);
			requireThat(Files.readString(received.resolve("queues/shipping.md"), UTF_8), "shipping").
				isEqualTo(SHIPPING);
		}
	}

	/**
	 * A proposal as the contract author session produced it and as it reads back from the stored draft.
	 *
	 * @param derived  the proposal that validation of the session's result gave
	 * @param restored the proposal that the stored draft and derivation give
	 */
	private record Authored(DerivedProposal derived, DerivedProposal restored)
	{
	}

	/**
	 * Authors a draft for the project, stores it in the held-out directory, removes the session's files, and restores
	 * the proposal from the stored draft, as the optimizer restores a stored proposal.
	 *
	 * @param cleanup  the directories that the test removes
	 * @param project  the user's project
	 * @param heldOut  the held-out directory that receives the draft
	 * @return the authored proposal and the restored one
	 * @throws IOException              if a file cannot be used
	 * @throws InvalidProposalException if the proposal is refused
	 */
	private Authored author(TemporaryDirectories cleanup, Path project, Path heldOut)
		throws IOException, InvalidProposalException
	{
		ContractAuthorProtocol author = ContractToolSessions.contractAuthor(json, _ -> OptionalLong.empty(), project);
		Path initialProject = cleanup.add(Files.createTempDirectory("lint-linked-initial-"));
		Path effects = cleanup.add(Files.createTempDirectory("lint-linked-session-"));
		author.request(project, PROFILES, List.of(), List.of(), Set.of(), ContractFixtures.SALT).files().write(effects);
		// The session's copy of the project holds the tracked directory too
		Files.createDirectories(effects.resolve("queues"));
		for (String file : List.of("queues/billing.md", "queues/shipping.md"))
			Files.copy(project.resolve(file), effects.resolve(file));
		String output = ContractToolSessions.derivation(json, _ ->
		{
		});
		String proposalFile = DraftFixtures.write(json, output, effects.resolve(DraftDirectory.name(initialProject)),
			Path.of("CLAUDE.md"), Map.of());
		Files.writeString(effects.resolve(OutputFile.name(initialProject)), proposalFile, UTF_8);
		Path workspace = effects.resolve(DraftDirectory.name(initialProject)).
			resolve(".cat/tests/CLAUDE/formatting/workspace");
		Files.createDirectories(workspace);
		Files.createSymbolicLink(workspace.resolve("queues"), Path.of("../../../../../queues"));

		SessionResult.Completed session = new SessionResult.Completed(effects.resolve("transcript.jsonl"),
			List.of(List.of("The proposal is in " + OutputFile.name(initialProject) + ".")), effects, initialProject,
			"model", null, null, List.of(), "skill: release-notes", List.of());
		DerivedProposal derived = author.proposal(session, project, PROFILES, Set.of(), ContractFixtures.SALT);
		Path draft = DraftDirectory.store(derived.draft(), heldOut);
		TemporaryDirectories.deleteRecursively(effects);
		TemporaryDirectories.deleteRecursively(initialProject);
		return new Authored(derived, author.proposal(derived.derivation(), draft, "skill: release-notes", PROFILES,
			ContractFixtures.SALT));
	}

	/**
	 * Returns a contract that lint can run in both harnesses.
	 *
	 * @param contract the restored contract
	 * @return the contract with the same profiles in each harness
	 */
	private static Contract lintable(Contract contract)
	{
		TrialProfiles profiles = TrialProfiles.forHarnesses(Map.of(Harness.CLAUDE, contract.profiles(),
			Harness.CODEX, contract.profiles()));
		return new Contract(contract.requirements(), contract.tests(), profiles, contract.evaluator(),
			contract.limitations(), contract.minimumPassRate(), contract.salt(), contract.dependents(),
			contract.referencedFiles(), contract.evaluatorSettings());
	}
}
