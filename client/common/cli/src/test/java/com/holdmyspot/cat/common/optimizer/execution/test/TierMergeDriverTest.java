package com.holdmyspot.cat.common.optimizer.execution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.OptimizationStage;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.contract.AgentTier;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCases;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;
import com.holdmyspot.cat.common.optimizer.execution.Driver;
import com.holdmyspot.cat.common.optimizer.port.TokenUsage;
import com.holdmyspot.cat.common.optimizer.port.test.FakeRoleAgents;
import com.holdmyspot.cat.common.optimizer.report.TierMergeReport;
import com.holdmyspot.cat.common.optimizer.report.TierMergeReport.Candidate;
import com.holdmyspot.cat.common.optimizer.store.test.TierMappingFixture;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.testng.annotations.Test;

/**
 * Tests that the slice's status reports the tiers that no stored problem type maps to.
 */
public final class TierMergeDriverTest
{
	/**
	 * Creates the test.
	 */
	public TierMergeDriverTest()
	{
	}

	/**
	 * The slice's status holds the tier merge report of the tier mapping entries that are stored for the campaign's
	 * harness and the sessions that the campaign recorded.
	 *
	 * @throws IOException if the fixture cannot be used
	 */
	@Test
	public void sliceStatusReportsTheTierMergeCandidates() throws IOException
	{
		// Requirement: R-E29
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			DriverHarness harness = new DriverHarness(cleanup.add(Files.createTempDirectory("tier-merge")),
				new Builder().confirmed().ceiling(1).build());
			FakeRoleAgents agents = new FakeRoleAgents();
			List<TierMappingEntry> entries = new ArrayList<>();
			for (TierProblemType problemType : TierProblemType.of(RoleAgent.ASSERTION_LINTER))
			{
				entries.add(TierMappingFixture.passedEntry(Harness.CLAUDE.commandName(),
					TierMappingFixture.cases(problemType, ProblemTypeCases.MINIMUM, ""), AgentTier.LOW, agents));
			}
			harness.tierEntries(entries);
			harness.store().appendSessionUsage(DriverHarness.CAMPAIGN, new SessionUsageRecord(Harness.CLAUDE,
				OptimizationStage.LINT, "assertion linter", RoleAgent.ASSERTION_LINTER.agentName(AgentTier.MEDIUM),
				"linter-session", "model", "effort", new TokenUsage(2000, 300, 0, 0)));
			try (Driver driver = harness.open())
			{
				TierMergeReport report = harness.runSlice(driver).status().tokenUsage().tierMerge();

				requireThat(report.candidates().stream().map(Candidate::tier).toList(), "tiers").
					isEqualTo(List.of(AgentTier.MEDIUM, AgentTier.HIGH));
				Candidate medium = report.candidates().getFirst();
				requireThat(medium.role(), "role").isEqualTo(RoleAgent.ASSERTION_LINTER);
				requireThat(medium.counted(), "counted").isEqualTo(1);
			}
		}
	}
}
