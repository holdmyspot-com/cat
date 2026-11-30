package com.holdmyspot.cat.common.optimizer.campaign.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.CampaignEvent;
import com.holdmyspot.cat.common.optimizer.campaign.Choice;
import com.holdmyspot.cat.common.optimizer.campaign.Lifecycle;
import com.holdmyspot.cat.common.optimizer.campaign.PendingDecision;
import com.holdmyspot.cat.common.optimizer.campaign.Transitions;
import com.holdmyspot.cat.common.optimizer.inventory.BlockedEdit;
import com.holdmyspot.cat.common.optimizer.inventory.Limit;

import java.nio.file.Path;
import java.util.List;

import org.testng.annotations.Test;

/**
 * Tests how warnings about edits outside the editable files make the campaign wait for a user choice.
 */
public final class BlockedEditsTest
{
	private static final Path TARGET = Path.of("/external/shared.md").toAbsolutePath();
	private static final Path OTHER_TARGET = Path.of("/external/other.md").toAbsolutePath();
	private static final List<BlockedEdit.Choice> CHOICES = List.of(
		BlockedEdit.Choice.USE_EDITABLE_FILES, BlockedEdit.Choice.STOP_CAMPAIGN,
		BlockedEdit.Choice.REVISE_CAMPAIGN);

	/**
	 * Creates the test.
	 */
	public BlockedEditsTest()
	{
	}

	/**
	 * Returns a warning that an edit through a link reaches an external file, which is read-only.
	 *
	 * @param link the link path
	 * @param target the link's resolved target
	 * @return the warning
	 */
	private static BlockedEdit readOnly(String link, Path target)
	{
		return new BlockedEdit("R1", Path.of(link), target, Limit.EXTERNAL_TARGET_READ_ONLY, CHOICES);
	}

	/**
	 * Verifies that a warning becomes the pending decision and offers only continuing with the editable files and
	 * stopping.
	 */
	@Test
	public void warningAwaitsTheUser()
	{
		// Requirement: R-W4
		Campaign campaign = new Builder().confirmed().working(1).build();
		List<BlockedEdit> warnings = List.of(readOnly("shared.md", TARGET));

		Campaign warned = Transitions.apply(campaign, new CampaignEvent.WarnBlockedEdits(warnings));

		requireThat(warned.pending(), "pending").isEqualTo(new PendingDecision.BlockedEdits(warnings));
		requireThat(warned.choices(), "choices").
			containsExactly(List.of(Choice.USE_EDITABLE_FILES, Choice.STOP));
	}

	/**
	 * Verifies that continuing with the editable files answers the decision, records its warning as answered and leaves
	 * the rest of the campaign unchanged.
	 */
	@Test
	public void useEditableFilesContinuesUnchanged()
	{
		// Requirement: R-W4
		Campaign campaign = new Builder().confirmed().working(1).build();
		BlockedEdit warning = readOnly("shared.md", TARGET);
		Campaign warned = Transitions.apply(campaign, new CampaignEvent.WarnBlockedEdits(List.of(warning)));

		Campaign answered = Transitions.apply(warned, CampaignEvent.Choose.of(Choice.USE_EDITABLE_FILES));

		requireThat(answered, "answered").isEqualTo(new Builder().confirmed().working(1).answered(warning).build());
	}

	/**
	 * Verifies that continuing with the editable files answers every pending warning at once.
	 */
	@Test
	public void useEditableFilesAnswersEveryWarning()
	{
		// Requirement: R-W4
		BlockedEdit first = readOnly("shared.md", TARGET);
		BlockedEdit second = readOnly("other.md", OTHER_TARGET);
		Campaign campaign = new Builder().confirmed().working(1).
			pending(new PendingDecision.BlockedEdits(List.of(first, second))).build();

		Campaign answered = Transitions.apply(campaign, CampaignEvent.Choose.of(Choice.USE_EDITABLE_FILES));

		requireThat(answered.pending(), "pending").isNull();
		requireThat(answered.lifecycle(), "lifecycle").isEqualTo(Lifecycle.ACTIVE);
		requireThat(answered.answeredWarnings(), "answeredWarnings").isEqualTo(List.of(first, second));

		Campaign warnedAgain = Transitions.apply(answered,
			new CampaignEvent.WarnBlockedEdits(List.of(first, second, first)));

		requireThat(warnedAgain.pending(), "warnedAgain.pending").isNull();
		requireThat(warnedAgain.answeredWarnings(), "warnedAgain.answeredWarnings").isEqualTo(List.of(first, second));
	}

	/**
	 * Verifies that stopping at a warning cancels the campaign and keeps the warning, and that revising clears it.
	 */
	@Test
	public void stopKeepsWarningAndRevisionClearsIt()
	{
		// Requirement: R-W4
		PendingDecision.BlockedEdits pending = new PendingDecision.BlockedEdits(
			List.of(readOnly("shared.md", TARGET)));
		Campaign campaign = new Builder().confirmed().working(1).pending(pending).build();

		Campaign stopped = Transitions.apply(campaign, CampaignEvent.Choose.of(Choice.STOP));
		requireThat(stopped.lifecycle(), "lifecycle").isEqualTo(Lifecycle.CANCELLED);
		requireThat(stopped.pending(), "stopped.pending").isEqualTo(pending);

		Campaign revised = Transitions.apply(campaign, new CampaignEvent.Revise());
		requireThat(revised.revisionRequested(), "revisionRequested").isTrue();
		requireThat(revised.pending(), "revised.pending").isNull();
	}

	/**
	 * Verifies that a warning is refused while the campaign waits for a contract revision.
	 */
	@Test(expectedExceptions = IllegalStateException.class)
	public void warningRequiresNoPendingRevision()
	{
		// Requirement: R-W4
		Campaign campaign = new Builder().confirmed().working(1).revisionRequested().build();

		Transitions.apply(campaign, new CampaignEvent.WarnBlockedEdits(List.of(readOnly("shared.md", TARGET))));
	}
}
