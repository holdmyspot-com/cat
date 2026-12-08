package com.holdmyspot.cat.common.optimizer.proposal.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.proposal.RecordedSelection;
import com.holdmyspot.cat.common.optimizer.proposal.SelectionFile;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Tests the file that keeps what evaluator selection decided.
 */
public final class SelectionFileTest
{
	/**
	 * Creates the test.
	 */
	public SelectionFileTest()
	{
	}

	/**
	 * Verifies that a stored selection reads back with everything that the proposal shows, and that a campaign that
	 * stored none reads none.
	 *
	 * @throws IOException if the file cannot be written or read
	 */
	@Test
	public void roundTripsEverySelectionDetail() throws IOException
	{
		// Requirement: R-L28
		try (TestJvmScope jvm = new TestJvmScope();
			TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "selection"));
			SelectionFile file = new SelectionFile(directory, JsonMapper.builder().build(), Yielding.fileReplacer());
			requireThat(file.read(), "empty").isEmpty();
			Contract contract = SelectionFixtures.contractWithSecondAssertion("The summary states its tone.");
			List<RecordedSelection> stored = List.of(
				SelectionFixtures.certified(contract, SelectionFixtures.ASSERTION_ID, 4),
				SelectionFixtures.fellBack(contract, "states_the_tone", "refinement_exhausted", Harness.CLAUDE));

			file.write(stored);

			requireThat(new SelectionFile(directory, JsonMapper.builder().build(), Yielding.fileReplacer()).read(),
				"read").isEqualTo(stored);
		}
	}
}
