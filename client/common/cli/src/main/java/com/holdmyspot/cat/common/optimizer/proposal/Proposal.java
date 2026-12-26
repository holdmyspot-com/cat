package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.CampaignEvent;
import com.holdmyspot.cat.common.optimizer.campaign.Transitions;
import com.holdmyspot.cat.common.optimizer.campaign.ContractIdentity;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.contract.AddedTestCases;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorSetting;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.PromptCertificationScope;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.Split;
import com.holdmyspot.cat.common.optimizer.contract.TrialPlugin;
import com.holdmyspot.cat.common.optimizer.contract.PromptTest;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfiles;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveredTest;
import com.holdmyspot.cat.common.optimizer.execution.CapCalibrator;
import com.holdmyspot.cat.common.optimizer.execution.PilotResult;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.lint.LintState;
import com.holdmyspot.cat.common.optimizer.report.PromptCertificationStatus;
import com.holdmyspot.cat.common.optimizer.statistics.CapCalibrationException;
import com.holdmyspot.cat.common.optimizer.statistics.ErrorBudget;
import com.holdmyspot.cat.common.optimizer.statistics.SignificanceLevel;
import com.holdmyspot.cat.common.optimizer.workspace.LinkReport;
import com.holdmyspot.cat.common.optimizer.workspace.ReferencedFiles;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Pattern;

/**
 * The contract proposal that the user confirms or answers with feedback.
 * <p>
 * It combines the contract author's proposal with the items that CAT computes: the statistical procedure, the
 * symbolic-link report, the authentication and volume warning, and the minimum session count.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class Proposal
{
	/**
	 * The limitation that a proposal states when CAT ran the hooks that run before the model acts.
	 */
	public static final String HOOK_CHECK_LIMIT = "CAT ran each hook that runs at session start or prompt " +
		"submission once in a trial's workspace and once as your sessions run it, with one input, so a hook that " +
		"reads other files under another input can still fail in trials; the guard pilot's hook status shows such " +
		"a failure.";
	/**
	 * The limitation that every confirmed contract records: no harness names the instruction files it loaded, so
	 * their loading is derived from documented rules rather than observed.
	 */
	public static final String DERIVED_LOADING_LIMIT = "Prompt files that no harness event reports loading were " +
		"identified from documented loading rules rather than observed, so trials can load a different set of " +
		"prompt files than production if the harness does not follow those rules.";
	/**
	 * The limitation that every confirmed contract records: an emptied prompt file stays where it was, so a file that
	 * references it still does, and control trials remove only the listed dependents.
	 */
	public static final String CONTROL_SOURCE_LIMIT = "Control trials empty the target prompt file but leave it in " +
		"place, and remove only the dependents of the target that the contract lists. A file that references the " +
		"target still references it, so a control trial may still read it and find nothing, and a part of the prompt " +
		"system that serves the target but that the contract does not list still runs in control trials.";
	/**
	 * The number of prompt certification attempts whose caps the proposal shows.
	 */
	private static final int ATTEMPTS_SHOWN = 3;
	/**
	 * The fewest distinct expected outcomes that each part of a test needs, so that development and held-out trials
	 * each vary the test's content.
	 */
	public static final int MINIMUM_OUTCOMES = 2;
	/**
	 * The number of hexadecimal digits in a proposal's ID.
	 */
	private static final int ID_DIGITS = 12;
	/**
	 * The form of a proposal's ID.
	 */
	private static final Pattern ID = Pattern.compile("[0-9a-f]{" + ID_DIGITS + "}");

	/**
	 * Indicates whether a text has the form of a proposal's ID.
	 *
	 * @param text the text
	 * @return {@code true} if it is 12 lowercase hexadecimal digits
	 * @throws NullPointerException if {@code text} is null
	 */
	public static boolean isId(String text)
	{
		return ID.matcher(text).matches();
	}

	private final DerivedProposal derived;
	private final Contract contract;
	private final ProposalSchema schema;
	private final LinkReport links;
	private final Path controlFile;
	private final int ceiling;
	private final Map<PromptCertificationScope, Campaign> previews;
	private final List<String> caps;
	private final PromptCertificationStatus incumbent;
	private final Map<String, PilotResult> pilots;
	private final Map<String, DeliveredTest> delivered;
	private final PluginCheck plugin;
	private final List<String> controlRefusals;
	private final List<String> trialFiles;
	private final HookReport hooks;
	private final ReferencedFiles referencedFiles;
	private final BlockedEditReport blockedEdits;
	private final String goal;
	private final LintState lint;
	private final SelectionPlan selection;
	private final Map<Harness, AssertionEvaluatorTierResolution> xhighEvaluators;

	/**
	 * Creates a proposal.
	 *
	 * @param derived the contract author's proposal
	 * @param contract the contract that confirmation freezes once the user chooses its prompt certification scope
	 * @param links the symbolic links
	 * @param controlFile the target prompt file, which the control source empties, relative to the project directory
	 * @param schema the proposal schema, which identifies the contract
	 * @param ceiling the campaign's concurrency ceiling
	 * @param previews the campaign as it would be after confirmation with each prompt certification scope that the user
	 *   may choose, in choice order; empty while a test has several cells and none of their models is ranked
	 * @param caps the level and cap of each of the first attempts, as text
	 * @param incumbent the delivered prompt certification of the target, or {@code null} if the target has none
	 * @param pilots the guard pilot of each prompt test that has one, by prompt test
	 * @param delivered each prompt test as delivery would write it, by prompt test
	 * @param plugin the check of the trial plugins
	 * @param controlRefusals the reasons why the control source cannot be built, which block confirmation
	 * @param trialFiles the files that every trial receives from the incumbent, relative to the project
	 * @param hooks what running the hooks that run before the model acts showed
	 * @param referencedFiles the files that the contract declares the target refers to
	 * @param blockedEdits the proposal's blocked edits with what the inventory says about each file
	 * @param goal what the user wants the target to achieve, or {@code null} if the user stated no goal
	 * @param selection which evaluated assertions keep a recorded evaluator selection and which have none that is valid
	 */
	private Proposal(DerivedProposal derived, Contract contract, LinkReport links, Path controlFile,
		ProposalSchema schema, int ceiling, Map<PromptCertificationScope, Campaign> previews,
		List<String> caps, PromptCertificationStatus incumbent, Map<String, PilotResult> pilots,
		Map<String, DeliveredTest> delivered, PluginCheck plugin, List<String> controlRefusals,
		List<String> trialFiles, HookReport hooks, ReferencedFiles referencedFiles,
		BlockedEditReport blockedEdits, String goal, SelectionPlan selection)
	{
		this.derived = derived;
		this.contract = contract;
		this.schema = schema;
		this.links = links;
		this.controlFile = controlFile;
		this.ceiling = ceiling;
		this.previews = previews;
		this.caps = List.copyOf(caps);
		this.incumbent = incumbent;
		this.pilots = Collections.unmodifiableMap(new LinkedHashMap<>(pilots));
		this.delivered = Collections.unmodifiableMap(new LinkedHashMap<>(delivered));
		this.plugin = plugin;
		this.controlRefusals = List.copyOf(controlRefusals);
		this.trialFiles = List.copyOf(trialFiles);
		this.hooks = hooks;
		this.referencedFiles = referencedFiles;
		this.blockedEdits = blockedEdits;
		this.goal = goal;
		this.selection = selection;
		this.lint = null;
		this.xhighEvaluators = Map.of();
	}

	/**
	 * Creates a copy of a proposal that shows lint's results and the xhigh evaluators.
	 *
	 * @param proposal the proposal
	 * @param lint     how far lint got with the proposal's prompt tests
	 * @param xhighEvaluators the model and effort that each harness's xhigh evaluator agent resolves to
	 */
	private Proposal(Proposal proposal, LintState lint, Map<Harness, AssertionEvaluatorTierResolution> xhighEvaluators)
	{
		this.derived = proposal.derived;
		this.contract = proposal.contract;
		this.schema = proposal.schema;
		this.links = proposal.links;
		this.controlFile = proposal.controlFile;
		this.ceiling = proposal.ceiling;
		this.previews = proposal.previews;
		this.caps = proposal.caps;
		this.incumbent = proposal.incumbent;
		this.pilots = proposal.pilots;
		this.delivered = proposal.delivered;
		this.plugin = proposal.plugin;
		this.controlRefusals = proposal.controlRefusals;
		this.trialFiles = proposal.trialFiles;
		this.hooks = proposal.hooks;
		this.referencedFiles = proposal.referencedFiles;
		this.blockedEdits = proposal.blockedEdits;
		this.goal = proposal.goal;
		this.selection = proposal.selection;
		this.lint = lint;
		this.xhighEvaluators = xhighEvaluators;
	}

	/**
	 * Returns the proposal with lint's results for each prompt test.
	 *
	 * @param lint how far lint got with the proposal's prompt tests
	 * @return the proposal
	 * @throws NullPointerException if {@code lint} is null
	 */
	public Proposal withLint(LintState lint)
	{
		requireThat(lint, "lint").isNotNull();
		return new Proposal(this, lint, xhighEvaluators);
	}

	/**
	 * Returns the proposal that shows the model and effort that each harness's xhigh evaluator agent resolves to now.
	 *
	 * @param xhighEvaluators the resolution of the xhigh evaluator agent of each harness that evaluates the target
	 * @return the proposal
	 * @throws NullPointerException if {@code xhighEvaluators} is null
	 */
	public Proposal withXhighEvaluators(Map<Harness, AssertionEvaluatorTierResolution> xhighEvaluators)
	{
		requireThat(xhighEvaluators, "xhighEvaluators").isNotNull();
		return new Proposal(this, lint, Map.copyOf(xhighEvaluators));
	}

	/**
	 * Completes a contract author's proposal for presentation.
	 *
	 * @param derived the contract author's proposal
	 * @param campaign the campaign that the proposal is for, which has no confirmed contract or has a revision
	 *   requested
	 * @param links the symbolic links of the prompt system
	 * @param controlFile the target prompt file, which the control source empties, relative to the project directory
	 * @param calibrator calibrates the caps of the first prompt certification attempts
	 * @param schema the proposal schema, which identifies the contract
	 * @return the proposal
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalStateException if the campaign cannot accept a confirmation
	 */
	public static Proposal of(DerivedProposal derived, Campaign campaign, LinkReport links, Path controlFile,
		CapCalibrator calibrator, ProposalSchema schema)
	{
		return of(derived, campaign, links, controlFile, calibrator, schema, null);
	}

	/**
	 * Completes a contract author's proposal for presentation, showing the target's delivered prompt certification.
	 *
	 * @param derived the contract author's proposal
	 * @param campaign the campaign that the proposal is for, which has no confirmed contract or has a revision
	 *   requested
	 * @param links the symbolic links of the prompt system
	 * @param controlFile the target prompt file, which the control source empties, relative to the project directory
	 * @param calibrator calibrates the caps of the first prompt certification attempts
	 * @param schema the proposal schema, which identifies the contract
	 * @param incumbent the target's delivered prompt certification and whether it applies to what CAT knows when it
	 *   proposes, or null if the target has none
	 * @return the proposal
	 * @throws NullPointerException if any argument other than {@code incumbent} is null
	 * @throws IllegalStateException if the campaign cannot accept a confirmation
	 */
	public static Proposal of(DerivedProposal derived, Campaign campaign, LinkReport links, Path controlFile,
		CapCalibrator calibrator, ProposalSchema schema, PromptCertificationStatus incumbent)
	{
		return of(derived, campaign, links, controlFile, calibrator, schema, incumbent, Map.of());
	}

	/**
	 * Completes a contract author's proposal for presentation, showing the target's delivered prompt certification and
	 * the guard pilot of each prompt test.
	 *
	 * @param derived the contract author's proposal
	 * @param campaign the campaign that the proposal is for, which has no confirmed contract or has a revision
	 *   requested
	 * @param links the symbolic links of the prompt system
	 * @param controlFile the target prompt file, which the control source empties, relative to the project directory
	 * @param calibrator calibrates the caps of the first prompt certification attempts
	 * @param schema the proposal schema, which identifies the contract
	 * @param incumbent the target's delivered prompt certification and whether it applies to what CAT knows when it
	 *   proposes, or null if the target has none
	 * @param pilots the guard pilot of each prompt test that has one, by prompt test
	 * @return the proposal
	 * @throws NullPointerException if any argument other than {@code incumbent} is null
	 * @throws IllegalStateException if the campaign cannot accept a confirmation
	 */
	public static Proposal of(DerivedProposal derived, Campaign campaign, LinkReport links, Path controlFile,
		CapCalibrator calibrator, ProposalSchema schema, PromptCertificationStatus incumbent,
		Map<String, PilotResult> pilots)
	{
		return of(derived, campaign, links, controlFile, calibrator, schema, incumbent, pilots,
			PluginCheck.NONE);
	}

	/**
	 * Completes a contract author's proposal for presentation, showing the target's delivered prompt certification, the
	 * guard pilot of each prompt test and the trial plugins.
	 *
	 * @param derived the contract author's proposal
	 * @param campaign the campaign that the proposal is for, which has no confirmed contract or has a revision
	 *   requested
	 * @param links the symbolic links of the prompt system
	 * @param controlFile the target prompt file, which the control source empties, relative to the project directory
	 * @param calibrator calibrates the caps of the first prompt certification attempts
	 * @param schema the proposal schema, which identifies the contract
	 * @param incumbent the target's delivered prompt certification and whether it applies to what CAT knows when it
	 *   proposes, or null if the target has none
	 * @param pilots the guard pilot of each prompt test that has one, by prompt test
	 * @param plugin the check of the campaign's trial plugins
	 * @return the proposal
	 * @throws NullPointerException if any argument other than {@code incumbent} is null
	 * @throws IllegalStateException if the campaign cannot accept a confirmation
	 */
	public static Proposal of(DerivedProposal derived, Campaign campaign, LinkReport links, Path controlFile,
		CapCalibrator calibrator, ProposalSchema schema, PromptCertificationStatus incumbent,
		Map<String, PilotResult> pilots, PluginCheck plugin)
	{
		return of(derived, campaign, links, controlFile, calibrator, schema, incumbent, pilots, plugin,
			List.of());
	}

	/**
	 * Completes a contract author's proposal for presentation, showing the target's delivered prompt certification, the
	 * guard pilot of each prompt test, the trial plugins and why the control source cannot be built.
	 *
	 * @param derived the contract author's proposal
	 * @param campaign the campaign that the proposal is for, which has no confirmed contract or has a revision
	 *   requested
	 * @param links the symbolic links of the prompt system
	 * @param controlFile the target prompt file, which the control source empties, relative to the project directory
	 * @param calibrator calibrates the caps of the first prompt certification attempts
	 * @param schema the proposal schema, which identifies the contract
	 * @param incumbent the target's delivered prompt certification and whether it applies to what CAT knows when it
	 *   proposes, or null if the target has none
	 * @param pilots the guard pilot of each prompt test that has one, by prompt test
	 * @param plugin the check of the campaign's trial plugins
	 * @param controlRefusals the reasons why the control source cannot remove the contract's dependents, which block
	 *   confirmation; empty if it can
	 * @return the proposal
	 * @throws NullPointerException if any argument other than {@code incumbent} is null
	 * @throws IllegalStateException if the campaign cannot accept a confirmation
	 */
	public static Proposal of(DerivedProposal derived, Campaign campaign, LinkReport links, Path controlFile,
		CapCalibrator calibrator, ProposalSchema schema, PromptCertificationStatus incumbent,
		Map<String, PilotResult> pilots, PluginCheck plugin, List<String> controlRefusals)
	{
		return of(derived, campaign, links, controlFile, calibrator, schema, incumbent, pilots, plugin,
			controlRefusals, List.of());
	}

	/**
	 * Completes a contract author's proposal for presentation, showing the target's delivered prompt certification, the
	 * guard pilot of each prompt test, the trial plugins, why the control source cannot be built and the files that
	 * every trial receives.
	 *
	 * @param derived the contract author's proposal
	 * @param campaign the campaign that the proposal is for, which has no confirmed contract or has a revision
	 *   requested
	 * @param links the symbolic links of the prompt system
	 * @param controlFile the target prompt file, which the control source empties, relative to the project directory
	 * @param calibrator calibrates the caps of the first prompt certification attempts
	 * @param schema the proposal schema, which identifies the contract
	 * @param incumbent the target's delivered prompt certification and whether it applies to what CAT knows when it
	 *   proposes, or null if the target has none
	 * @param pilots the guard pilot of each prompt test that has one, by prompt test
	 * @param plugin the check of the campaign's trial plugins
	 * @param controlRefusals the reasons why the control source cannot remove the contract's dependents, which block
	 *   confirmation; empty if it can
	 * @param trialFiles the files that every trial receives from the incumbent besides its prompt test's workspace
	 *   files, relative to the project, in the order to list them
	 * @return the proposal
	 * @throws NullPointerException if any argument other than {@code incumbent} is null
	 * @throws IllegalStateException if the campaign cannot accept a confirmation
	 */
	public static Proposal of(DerivedProposal derived, Campaign campaign, LinkReport links, Path controlFile,
		CapCalibrator calibrator, ProposalSchema schema, PromptCertificationStatus incumbent,
		Map<String, PilotResult> pilots, PluginCheck plugin, List<String> controlRefusals, List<String> trialFiles)
	{
		return of(derived, campaign, links, controlFile, calibrator, schema, incumbent, pilots, plugin,
			controlRefusals, trialFiles, HookReport.NONE);
	}

	/**
	 * Completes a contract author's proposal for presentation, showing the target's delivered prompt certification, the
	 * guard pilot of each prompt test, the trial plugins, why the control source cannot be built, the files that
	 * every trial receives and the hooks whose output differs in a trial's workspace.
	 *
	 * @param derived the contract author's proposal
	 * @param campaign the campaign that the proposal is for, which has no confirmed contract or has a revision
	 *   requested
	 * @param links the symbolic links of the prompt system
	 * @param controlFile the target prompt file, which the control source empties, relative to the project directory
	 * @param calibrator calibrates the caps of the first prompt certification attempts
	 * @param schema the proposal schema, which identifies the contract
	 * @param incumbent the target's delivered prompt certification and whether it applies to what CAT knows when it
	 *   proposes, or null if the target has none
	 * @param pilots the guard pilot of each prompt test that has one, by prompt test
	 * @param plugin the check of the campaign's trial plugins
	 * @param controlRefusals the reasons why the control source cannot remove the contract's dependents, which block
	 *   confirmation; empty if it can
	 * @param trialFiles the files that every trial receives from the incumbent besides its prompt test's workspace
	 *   files, relative to the project, in the order to list them
	 * @param hooks what running the hooks that run before the model acts showed
	 * @return the proposal
	 * @throws NullPointerException if any argument other than {@code incumbent} is null
	 * @throws IllegalStateException if the campaign cannot accept a confirmation
	 */
	public static Proposal of(DerivedProposal derived, Campaign campaign, LinkReport links, Path controlFile,
		CapCalibrator calibrator, ProposalSchema schema, PromptCertificationStatus incumbent,
		Map<String, PilotResult> pilots, PluginCheck plugin, List<String> controlRefusals, List<String> trialFiles,
		HookReport hooks)
	{
		return of(derived, campaign, links, controlFile, calibrator, schema, incumbent, pilots, plugin,
			controlRefusals, trialFiles, hooks, ReferencedFiles.NONE);
	}

	/**
	 * Completes a contract author's proposal for presentation, showing the target's delivered prompt certification, the
	 * guard pilot of each prompt test, the trial plugins, why the control source cannot be built, the files that
	 * every trial receives, the hooks whose output differs in a trial's workspace and the files that the contract
	 * declares the target refers to.
	 *
	 * @param derived the contract author's proposal
	 * @param campaign the campaign that the proposal is for, which has no confirmed contract or has a revision
	 *   requested
	 * @param links the symbolic links of the prompt system
	 * @param controlFile the target prompt file, which the control source empties, relative to the project directory
	 * @param calibrator calibrates the caps of the first prompt certification attempts
	 * @param schema the proposal schema, which identifies the contract
	 * @param incumbent the target's delivered prompt certification and whether it applies to what CAT knows when it
	 *   proposes, or null if the target has none
	 * @param pilots the guard pilot of each prompt test that has one, by prompt test
	 * @param plugin the check of the campaign's trial plugins
	 * @param controlRefusals the reasons why the control source cannot remove the contract's dependents, which block
	 *   confirmation; empty if it can
	 * @param trialFiles the files that every trial receives from the incumbent besides its prompt test's workspace
	 *   files, relative to the project, in the order to list them
	 * @param hooks what running the hooks that run before the model acts showed
	 * @param referencedFiles the files that the contract declares the target refers to
	 * @return the proposal
	 * @throws NullPointerException if any argument other than {@code incumbent} is null
	 * @throws IllegalStateException if the campaign cannot accept a confirmation
	 */
	public static Proposal of(DerivedProposal derived, Campaign campaign, LinkReport links, Path controlFile,
		CapCalibrator calibrator, ProposalSchema schema, PromptCertificationStatus incumbent,
		Map<String, PilotResult> pilots, PluginCheck plugin, List<String> controlRefusals, List<String> trialFiles,
		HookReport hooks, ReferencedFiles referencedFiles)
	{
		return of(derived, campaign, links, controlFile, calibrator, schema, incumbent, pilots, plugin,
			controlRefusals, trialFiles, hooks, referencedFiles, BlockedEditReport.NONE);
	}

	/**
	 * Completes a contract author's proposal for presentation, showing everything that the shorter form shows and
	 * refusing confirmation for a blocked edit that the fork's files contradict.
	 *
	 * @param derived the contract author's proposal
	 * @param campaign the campaign that the proposal is for, which has no confirmed contract or has a revision
	 *   requested
	 * @param links the symbolic links of the prompt system
	 * @param controlFile the target prompt file, which the control source empties, relative to the project directory
	 * @param calibrator calibrates the caps of the first prompt certification attempts
	 * @param schema the proposal schema, which identifies the contract
	 * @param incumbent the target's delivered prompt certification and whether it applies to what CAT knows when it
	 *   proposes, or null if the target has none
	 * @param pilots the guard pilot of each prompt test that has one, by prompt test
	 * @param plugin the check of the campaign's trial plugins
	 * @param controlRefusals the reasons why the control source cannot remove the contract's dependents, which block
	 *   confirmation; empty if it can
	 * @param trialFiles the files that every trial receives from the incumbent besides its prompt test's workspace
	 *   files, relative to the project, in the order to list them
	 * @param hooks what running the hooks that run before the model acts showed
	 * @param referencedFiles the files that the contract declares the target refers to
	 * @param blockedEdits the proposal's blocked edits with what the inventory says about each file
	 * @return the proposal
	 * @throws NullPointerException if any argument other than {@code incumbent} is null
	 * @throws IllegalStateException if the campaign cannot accept a confirmation
	 */
	public static Proposal of(DerivedProposal derived, Campaign campaign, LinkReport links, Path controlFile,
		CapCalibrator calibrator, ProposalSchema schema, PromptCertificationStatus incumbent,
		Map<String, PilotResult> pilots, PluginCheck plugin, List<String> controlRefusals, List<String> trialFiles,
		HookReport hooks, ReferencedFiles referencedFiles, BlockedEditReport blockedEdits)
	{
		return of(derived, campaign, links, controlFile, calibrator, schema, incumbent, pilots, plugin,
			controlRefusals, trialFiles, hooks, referencedFiles, blockedEdits, SelectionPlan.NONE);
	}

	/**
	 * Completes a contract author's proposal for presentation, showing everything that the shorter form shows, the
	 * evaluator selection that earlier work recorded and the assertions that have no valid selection.
	 * <p>
	 * The contract records the evaluator setting of each valid selection.
	 *
	 * @param derived the contract author's proposal
	 * @param campaign the campaign that the proposal is for, which has no confirmed contract or has a revision
	 *   requested
	 * @param links the symbolic links of the prompt system
	 * @param controlFile the target prompt file, which the control source empties, relative to the project directory
	 * @param calibrator calibrates the caps of the first prompt certification attempts
	 * @param schema the proposal schema, which identifies the contract
	 * @param incumbent the target's delivered prompt certification and whether it applies to what CAT knows when it
	 *   proposes, or null if the target has none
	 * @param pilots the guard pilot of each prompt test that has one, by prompt test
	 * @param plugin the check of the campaign's trial plugins
	 * @param controlRefusals the reasons why the control source cannot remove the contract's dependents, which block
	 *   confirmation; empty if it can
	 * @param trialFiles the files that every trial receives from the incumbent besides its prompt test's workspace
	 *   files, relative to the project, in the order to list them
	 * @param hooks what running the hooks that run before the model acts showed
	 * @param referencedFiles the files that the contract declares the target refers to
	 * @param blockedEdits the proposal's blocked edits with what the inventory says about each file
	 * @param selection which evaluated assertions keep a recorded evaluator selection and which have none that is valid
	 * @return the proposal
	 * @throws NullPointerException if any argument other than {@code incumbent} is null
	 * @throws IllegalStateException if the campaign cannot accept a confirmation
	 */
	public static Proposal of(DerivedProposal derived, Campaign campaign, LinkReport links, Path controlFile,
		CapCalibrator calibrator, ProposalSchema schema, PromptCertificationStatus incumbent,
		Map<String, PilotResult> pilots, PluginCheck plugin, List<String> controlRefusals, List<String> trialFiles,
		HookReport hooks, ReferencedFiles referencedFiles, BlockedEditReport blockedEdits, SelectionPlan selection)
	{
		requireThat(selection, "selection").isNotNull();
		requireThat(blockedEdits, "blockedEdits").isNotNull();
		requireThat(referencedFiles, "referencedFiles").isNotNull();
		requireThat(plugin, "plugin").isNotNull();
		requireThat(controlRefusals, "controlRefusals").isNotNull();
		requireThat(trialFiles, "trialFiles").isNotNull();
		requireThat(hooks, "hooks").isNotNull();
		requireThat(pilots, "pilots").isNotNull();
		requireThat(derived, "derived").isNotNull();
		requireThat(campaign, "campaign").isNotNull();
		requireThat(links, "links").isNotNull();
		requireThat(controlFile, "controlFile").isNotNull();
		requireThat(calibrator, "calibrator").isNotNull();
		requireThat(schema, "schema").isNotNull();

		Contract proposed = derived.contract();
		List<String> limitations = new ArrayList<>(proposed.limitations());
		limitations.add(DERIVED_LOADING_LIMIT);
		limitations.add(CONTROL_SOURCE_LIMIT);
		if (!links.entries().isEmpty())
			limitations.add(LinkReport.STAGING_CONSEQUENCE);
		limitations.addAll(pluginHooksLimits(plugin));
		List<AssertionEvaluatorSetting> settings = selection.valid().stream().map(RecordedSelection::setting).
			toList();
		Contract contract = new Contract(proposed.requirements(), proposed.tests(), proposed.profiles(),
			proposed.evaluator(), limitations, proposed.minimumPassRate(), proposed.salt(),
			proposed.dependents(), proposed.referencedFiles(), settings);
		Map<PromptCertificationScope, Campaign> previews = new LinkedHashMap<>();
		if (contract.profiles().testsWithoutRankedCell().isEmpty())
		{
			for (PromptCertificationScope scope : PromptCertificationScope.values())
			{
				if (scope == PromptCertificationScope.DESCRIBED && contract.profiles().described().isEmpty())
					continue;
				// The seed changes only the draw streams, which the remaining work does not depend on
				previews.put(scope, Transitions.apply(campaign, confirm(contract, scope, schema, 0)));
			}
		}

		List<String> caps = new ArrayList<>();
		int first = campaign.nextPromptCertificationIndex();
		for (int index = first; index < first + ATTEMPTS_SHOWN; ++index)
		{
			SignificanceLevel level = ErrorBudget.promptCertificationLevel(index);
			String cap;
			try
			{
				cap = String.valueOf(calibrator.calibrate(level, contract.minimumPassRate()).cap());
			}
			catch (CapCalibrationException e)
			{
				cap = "unavailable: " + e.getMessage();
			}
			caps.add("Attempt " + index + ": α = " + Markdown.level(level) + ", cap " + cap);
		}
		Path target = campaign.header().root().relativize(campaign.header().target());
		Map<String, DeliveredTest> delivered = new LinkedHashMap<>();
		for (DeliveredTest test : DeliveredTest.of(contract, AddedTestCases.NONE, target))
			delivered.put(test.id(), test);
		return new Proposal(derived, contract, links, controlFile, schema, campaign.ceiling(), previews,
			caps, incumbent, pilots, delivered, plugin, controlRefusals, trialFiles, hooks, referencedFiles,
			blockedEdits, campaign.header().goal(), selection);
	}

	/**
	 * Returns the limitations that a contract records when trials do not run some hooks of the trial plugins. Trials
	 * run a hook once CAT verifies the user's approval of it, except a hook of a plugin that the project builds and that
	 * is not CAT, which inherits no approval.
	 *
	 * @param plugin the trial plugins and the hooks that trials do not run
	 * @return the limitations, which are empty when trials run every hook
	 */
	private static List<String> pluginHooksLimits(PluginCheck plugin)
	{
		List<String> unverified = new ArrayList<>();
		List<String> built = new ArrayList<>();
		if (plugin.byHarness().isEmpty())
			classifyUnapprovedHooks(plugin, "", unverified, built);
		for (Map.Entry<Harness, PluginCheck> local : plugin.byHarness().entrySet())
		{
			classifyUnapprovedHooks(local.getValue(), local.getKey().productName() + " — ", unverified, built);
		}
		List<String> limitations = new ArrayList<>(2);
		if (!unverified.isEmpty())
		{
			limitations.add("Trials skip these hooks of the trial plugins because CAT could not verify their approval " +
				"for the installed trial copies: " + String.join("; ", unverified) + ". Review those hooks and their " +
				"approvals in the harness, then run `request-changes` to check them again.");
		}
		if (!built.isEmpty())
		{
			limitations.add("Trials skip these hooks of trial plugins that the project builds: " +
				String.join("; ", built) + ". CAT reuses the user's hook approvals only for a copy of an installed " +
				"plugin and for CAT, so approving these hooks in the harness does not change this.");
		}
		return limitations;
	}

	/**
	 * Sorts one check's unapproved hooks by whether an approval in the harness can make trials run them.
	 *
	 * @param check the check of one harness
	 * @param label the text that names the check's harness before each hook, or empty for a single check
	 * @param unverified receives each hook whose approval CAT could not verify
	 * @param built receives each hook of a plugin that the project builds and that is not CAT
	 */
	private static void classifyUnapprovedHooks(PluginCheck check, String label, List<String> unverified,
		List<String> built)
	{
		Set<String> inheritsNone = new LinkedHashSet<>();
		for (TrialPlugin trialPlugin : check.plugins())
		{
			if (trialPlugin.isProjectBuilt() && !trialPlugin.isCat())
				inheritsNone.add(trialPlugin.name());
		}
		for (String hook : check.unapprovedHooks())
		{
			// Each hook starts with its plugin's name, which contains no space
			int end = hook.indexOf(' ');
			if (end > 0 && inheritsNone.contains(hook.substring(0, end)))
				built.add(label + hook);
			else
				unverified.add(label + hook);
		}
	}

	/**
	 * Returns the event that confirms a contract with a prompt certification scope.
	 *
	 * @param contract the contract, without a prompt certification scope
	 * @param scope the prompt certification scope
	 * @param schema the proposal schema, which identifies the contract
	 * @param seed the seed of the contract's draw streams
	 * @return the event
	 */
	private static CampaignEvent.Confirm confirm(Contract contract, PromptCertificationScope scope, ProposalSchema schema,
		long seed)
	{
		Contract scoped = contract.withScope(scope);
		return new CampaignEvent.Confirm(scoped, ContractIdentity.of(schema, scoped), seed);
	}

	/**
	 * Returns the contract that confirmation freezes once the user chooses its prompt certification scope: the contract
	 * author's contract with the limitations that CAT records.
	 *
	 * @return the contract, without a prompt certification scope
	 */
	public Contract contract()
	{
		return contract;
	}

	/**
	 * Indicates whether the user may confirm the proposal with a prompt certification scope. A link cycle or a link to a
	 * missing target blocks confirmation until the user resolves it. Conflicting requirements, a test with fewer than
	 * {@value #MINIMUM_OUTCOMES} distinct expected outcomes in either part, an inventory model whose family the
	 * capability ranking does not list, and a described scope without described cells also block confirmation.
	 *
	 * @param scope the prompt certification scope that the user chose
	 * @return {@code true} if nothing blocks confirmation
	 * @throws NullPointerException if {@code scope} is null
	 */
	public boolean isConfirmable(PromptCertificationScope scope)
	{
		return confirmationRefusal(scope).isEmpty();
	}

	/**
	 * Returns the reason confirmation with a prompt certification scope is refused, listing blocking links, conflicting
	 * requirements, dependents that the control source cannot remove, referenced files that a candidate may edit,
	 * tests with too few distinct expected outcomes in a part, a guard pilot that stopped before it finished,
	 * evaluated assertions that have no valid evaluator selection, tests whose models the ranking does not list and a
	 * described scope without described cells, in that order.
	 *
	 * @param scope the prompt certification scope that the user chose
	 * @return the refusal message, or an empty string if confirmation is allowed
	 * @throws NullPointerException if {@code scope} is null
	 */
	public String confirmationRefusal(PromptCertificationScope scope)
	{
		requireThat(scope, "scope").isNotNull();
		List<String> reasons = new ArrayList<>();
		String links = linksAndConflictsRefusal();
		if (!links.isEmpty())
			reasons.add(links);
		reasons.addAll(controlRefusals);
		reasons.addAll(referencedFiles.refusals());
		reasons.addAll(blockedEdits.refusals());
		reasons.addAll(splitRefusals());
		for (Map.Entry<String, PilotResult> entry : pilots.entrySet())
		{
			String stopReason = entry.getValue().stopReason();
			if (stopReason != null)
			{
				reasons.add("The guard pilot of the test `" + entry.getKey() + "` did not finish (" + stopReason +
					"). Run `start` again to finish it.");
			}
		}
		for (SelectionPlan.Pending pending : selection.pending())
		{
			reasons.add("The evaluated assertion `" + pending.testId() + "` / `" + pending.assertionId() + "` on " +
				pending.harness().commandName() + " has no valid evaluator selection: " + pending.reason() +
				". Run `start` again to select its evaluator.");
		}
		TrialProfiles profiles = contract.profiles();
		List<String> unrankedTests = profiles.testsWithoutRankedCell();
		if (!unrankedTests.isEmpty())
		{
			reasons.add("The capability ranking (" + profiles.ranking().source() + ") does not rank the family of any " +
				"model that " + TrialProfiles.testList(unrankedTests) + " uses. Run `request-changes` with feedback that " +
				"ranks them.");
		}
		if (scope == PromptCertificationScope.DESCRIBED && profiles.described().isEmpty())
		{
			reasons.add("The described prompt certification scope needs the cells that you described in revision " +
				"feedback, and none are described. Run `request-changes` with feedback that describes them, or choose " +
				PromptCertificationScope.WEAKEST_CELL.id() + " or " + PromptCertificationScope.LATEST_VERSIONS.id() + ".");
		}
		StringJoiner refusal = new StringJoiner(" ");
		for (int i = 0; i < reasons.size(); ++i)
		{
			String reason = reasons.get(i);
			if (i + 1 < reasons.size() && !reason.endsWith("."))
				refusal.add(reason + ".");
			else
				refusal.add(reason);
		}
		return refusal.toString();
	}

	/**
	 * Returns one reason for each test whose distinct expected outcomes number fewer than {@value #MINIMUM_OUTCOMES}
	 * in either part.
	 *
	 * @return the reasons, in contract order
	 */
	private List<String> splitRefusals()
	{
		List<String> reasons = new ArrayList<>();
		Split split = contract.split();
		for (PromptTest test : contract.tests())
		{
			int development = split.outcomeCount(test, Part.DEVELOPMENT);
			int heldOut = split.outcomeCount(test, Part.HELD_OUT);
			if (development < MINIMUM_OUTCOMES || heldOut < MINIMUM_OUTCOMES)
			{
				reasons.add("The test `" + test.id() + "` has " + development + " distinct expected outcomes in the " +
					"development part and " + heldOut + " in the held-out part, but each part needs at least " +
					MINIMUM_OUTCOMES + ". Run `request-changes` with feedback that gives it test cases with more expected " +
					"outcomes.");
			}
		}
		return reasons;
	}

	/**
	 * Returns the reason that links or conflicting requirements block confirmation, listing blocking links before
	 * conflicting requirements.
	 *
	 * @return the message, or an empty string if neither blocks confirmation
	 */
	private String linksAndConflictsRefusal()
	{
		String linksMessage = "";
		List<String> blocking = links.blocking().stream().map(entry -> entry.link().toString()).toList();
		if (!blocking.isEmpty())
		{
			linksMessage = "These symbolic links block confirmation until they are resolved: " +
				String.join(", ", blocking);
		}
		if (derived.conflicts().isEmpty())
			return linksMessage;
		StringJoiner groups = new StringJoiner("; ");
		for (Conflict conflict : derived.conflicts())
		{
			List<String> ids = conflict.requirementIds().stream().map(id -> "`" + id + "`").toList();
			groups.add(String.join(", ", ids.subList(0, ids.size() - 1)) + " and " + ids.getLast());
		}
		String conflictsMessage = "Confirmation is refused because the proposal lists conflicting requirements: " +
			groups + ". Run `request-changes` with feedback that resolves each conflict." + blockedResolutions();
		if (linksMessage.isEmpty())
			return conflictsMessage;
		return linksMessage + ". " + conflictsMessage;
	}

	/**
	 * Returns the sentence that tells the user how to resolve a conflict by an edit that CAT cannot make.
	 *
	 * @return the sentence with a leading space, or an empty string if the inventory confirms no blocked edit that is
	 *   a resolution
	 */
	private String blockedResolutions()
	{
		StringJoiner resolutions = new StringJoiner(", ");
		for (BlockedEditReport.Entry entry : blockedEdits.entries())
		{
			BlockedEditFinding.ConflictResolution resolves = entry.finding().resolves();
			if (resolves == null)
				continue;
			List<String> ids = derived.conflicts().get(resolves.conflict() - 1).requirementIds().stream().
				map(id -> "`" + id + "`").toList();
			resolutions.add("resolution " + resolves.resolution() + " of the conflict of " +
				String.join(", ", ids.subList(0, ids.size() - 1)) + " and " + ids.getLast());
		}
		if (resolutions.length() == 0)
			return "";
		return " To resolve a conflict by an edit that CAT cannot make (" + resolutions + "), make the edit " +
			"outside CAT and then run `request-changes`. Confirming does not make the file editable.";
	}

	/**
	 * Returns the proposal as Markdown, with every item listed, below a first line that holds its ID.
	 *
	 * @return the text
	 */
	public String render()
	{
		String textBelowId = textBelowId();
		return idOf(textBelowId) + "\n" + textBelowId;
	}

	/**
	 * Returns the proposal's ID, by which an approval names the proposal that the user reviewed: the first 12
	 * hexadecimal digits of the SHA-256 of the contract's identity and the text below the first line of
	 * {@link #render()}. A change to the contract, or to any result or warning that the text shows, gives a new ID.
	 *
	 * @return the ID
	 */
	public String id()
	{
		return idOf(textBelowId());
	}

	/**
	 * Returns the text that follows the line that holds the proposal's ID.
	 *
	 * @return the text, which starts with the blank line that separates it from the ID
	 */
	private String textBelowId()
	{
		return "\n" + new Markdown(derived, contract, links, controlFile, ceiling, previews, caps, incumbent, pilots,
			delivered, plugin, controlRefusals, trialFiles, hooks, referencedFiles, blockedEdits, goal, lint,
			selection, xhighEvaluators).render();
	}

	/**
	 * Returns the ID of the proposal that shows a text.
	 *
	 * @param textBelowId the text below the line that holds the ID
	 * @return the ID
	 */
	private String idOf(String textBelowId)
	{
		String identified = ContractIdentity.of(schema, contract).hex() + textBelowId;
		return Sha256.of(identified.getBytes(UTF_8)).hex().substring(0, ID_DIGITS);
	}

	/**
	 * Returns the events that confirm the proposal with a prompt certification scope: the confirmation, then one report
	 * for each condition that makes prompt certification unavailable.
	 *
	 * @param scope the prompt certification scope that the user chose
	 * @param seed the seed of the contract's draw streams
	 * @return the events, in the order to apply them
	 * @throws NullPointerException if {@code scope} is null
	 * @throws IllegalStateException if anything blocks confirmation with {@code scope}
	 */
	public List<CampaignEvent> confirmation(PromptCertificationScope scope, long seed)
	{
		if (!isConfirmable(scope))
			throw new IllegalStateException(confirmationRefusal(scope));
		List<CampaignEvent> events = new ArrayList<>();
		events.add(confirm(contract, scope, schema, seed));
		Set<Outcome> outcomes = new LinkedHashSet<>();
		for (ScopeCondition condition : derived.scopeConditions())
			outcomes.add(condition.outcome());
		for (Outcome outcome : outcomes)
			events.add(new CampaignEvent.ReportUnavailable(outcome));
		return events;
	}
}
