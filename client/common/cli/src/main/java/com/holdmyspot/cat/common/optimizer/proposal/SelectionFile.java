package com.holdmyspot.cat.common.optimizer.proposal;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.campaign.Verdict;
import com.holdmyspot.cat.common.optimizer.contract.AssertionEvaluatorTierResolution;
import com.holdmyspot.cat.common.optimizer.contract.EarlierEvaluatorReasons;
import com.holdmyspot.cat.common.optimizer.contract.StoredNames;
import com.holdmyspot.cat.common.optimizer.execution.WordingSensitivityCheckResult;
import com.holdmyspot.cat.common.optimizer.execution.AssertionRewrite;
import com.holdmyspot.cat.common.optimizer.execution.AssertionRewrite.MeasurableCondition;
import com.holdmyspot.cat.common.optimizer.execution.AssertionRewrite.Settlement;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult.CacheUse;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult.Change;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorSelectionResult.Rewrite;
import com.holdmyspot.cat.common.optimizer.execution.EvaluatorTrial;
import com.holdmyspot.cat.common.optimizer.store.FileCampaignStore;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The file in a campaign's held-out directory that holds what evaluator selection decided for each evaluated
 * assertion. It holds the mismatches on trials of assertion certification, which no session that shapes a candidate may
 * read.
 * <p>
 * An earlier version stored the file in the campaign's directory itself. Reading or writing the record leaves it in the
 * held-out directory only.
 * <p>
 * <b>Thread Safety:</b> This class is not thread-safe. The command that holds the campaign's lock is its only user.
 */
public final class SelectionFile
{
	/**
	 * The name of the file.
	 */
	public static final String NAME = "evaluator-selection.json";
	private static final int FORMAT_VERSION = 1;
	private static final String TEST_ID = "test_id";
	private static final String ASSERTION_ID = "assertion_id";
	private static final String TRIAL_ID = "trial_id";
	private static final String AGENT = "agent";
	private static final String MODEL = "model";
	private static final String EFFORT = "effort";
	private static final String WORDING_SENSITIVITY_CHECK = "wording_sensitivity_check";
	private static final String FAULTY = "faulty";
	private static final String REASON = "reason";
	/**
	 * The name that earlier versions stored for {@value #WORDING_SENSITIVITY_CHECK}.
	 */
	private static final String EARLIER_WORDING_SENSITIVITY_CHECK = "altered_check";
	/**
	 * The name that earlier versions stored for {@value #FAULTY}.
	 */
	private static final String EARLIER_FAULTY = "voided";
	/**
	 * The name that earlier versions stored for the kind of settlement that marks a trial faulty.
	 */
	private static final String EARLIER_FAULTY_KIND = "VOID";
	private final Path file;
	/**
	 * Where an earlier version stored the file.
	 */
	private final Path earlierFile;
	private final JsonMapper json;
	private final FileReplacer replacer;

	/**
	 * Creates the file of a campaign.
	 *
	 * @param directory the campaign's directory
	 * @param json the JSON mapper
	 * @param replacer replaces a file atomically
	 * @throws NullPointerException if an argument is null
	 */
	public SelectionFile(Path directory, JsonMapper json, FileReplacer replacer)
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(json, "json").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		this.file = FileCampaignStore.heldOutDirectory(directory).resolve(NAME);
		this.earlierFile = directory.resolve(NAME);
		this.json = json;
		this.replacer = replacer;
	}

	/**
	 * Stores the selections, replacing any stored before.
	 *
	 * @param selections the selections
	 * @throws NullPointerException if {@code selections} is null
	 * @throws IOException if the file cannot be written
	 */
	public void write(List<RecordedSelection> selections) throws IOException
	{
		requireThat(selections, "selections").isNotNull();
		ObjectNode root = json.createObjectNode();
		root.put("format_version", FORMAT_VERSION);
		ArrayNode array = root.putArray("selections");
		for (RecordedSelection selection : selections)
			write(selection, array.addObject());
		Files.createDirectories(file.getParent());
		Path temporary = file.resolveSibling(NAME + "." + UUID.randomUUID() + ".tmp");
		Files.writeString(temporary, json.writerWithDefaultPrettyPrinter().writeValueAsString(root),
			StandardCharsets.UTF_8);
		replacer.replace(temporary, file);
		Files.deleteIfExists(earlierFile);
	}

	/**
	 * Writes one selection.
	 *
	 * @param selection the selection
	 * @param node      the object that receives its properties
	 */
	private static void write(RecordedSelection selection, ObjectNode node)
	{
		node.put("harness", selection.harness().commandName());
		node.put(TEST_ID, selection.testId());
		node.put(ASSERTION_ID, selection.assertionId());
		node.put("identity", selection.identity());
		node.put("original_text", selection.originalText());
		write(selection.resolution(), node);
		if (selection.reason() != null)
			node.put(REASON, selection.reason());
		node.put("tuned_text", selection.tunedText());
		ArrayNode rewrites = node.putArray("rewrites");
		for (Rewrite rewrite : selection.rewrites())
		{
			ObjectNode rewriteNode = rewrites.addObject();
			rewriteNode.put("tier", rewrite.tier());
			rewriteNode.put("before", rewrite.before());
			rewriteNode.put("after", rewrite.after());
			ArrayNode conditions = rewriteNode.putArray("measurable_conditions");
			for (MeasurableCondition condition : rewrite.measurableConditions())
			{
				conditions.addObject().put("degree_word", condition.degreeWord()).
					put("condition", condition.condition());
			}
		}
		ArrayNode changes = node.putArray("changes");
		for (Change change : selection.changes())
		{
			changes.addObject().put("tier", change.tier()).put(TRIAL_ID, change.settlement().trialId()).
				put("kind", change.settlement().kind().name()).put(REASON, change.settlement().reason());
		}
		ArrayNode uses = node.putArray("cache_uses");
		for (CacheUse use : selection.cacheUses())
		{
			ObjectNode useNode = uses.addObject();
			write(use.tier(), useNode);
			useNode.put("reused", use.reused());
			useNode.put("first_round_disagreements", use.firstRoundDisagreements());
			useNode.put("check", use.check().name());
		}
		ArrayNode pilots = node.putArray("pilot_disagreements");
		for (PilotDisagreement pilot : selection.pilotDisagreements())
		{
			pilots.addObject().put(TRIAL_ID, pilot.trialId()).put("first", pilot.first().name()).
				put("second", pilot.second().name());
		}
		write(selection.validation(), node.putObject("validation"));
	}

	/**
	 * Writes a validation.
	 *
	 * @param validation the validation
	 * @param node       the object that receives its properties
	 */
	private static void write(RecordedValidation validation, ObjectNode node)
	{
		node.put("trial_count", validation.trialCount());
		node.put("weaker_check", validation.weakerCheck());
		ArrayNode attempts = node.putArray("attempts");
		for (RecordedValidation.Attempt attempt : validation.attempts())
		{
			ObjectNode attemptNode = attempts.addObject();
			write(attempt.tier(), attemptNode);
			attemptNode.put(WORDING_SENSITIVITY_CHECK, attempt.wordingSensitivityCheck().name());
			attemptNode.put("trial_count", attempt.trialCount());
			if (attempt.reason() != null)
				attemptNode.put(REASON, attempt.reason());
			ArrayNode mismatches = attemptNode.putArray("mismatches");
			for (RecordedValidation.Mismatch mismatch : attempt.mismatches())
			{
				ObjectNode mismatchNode = mismatches.addObject();
				mismatchNode.put(TRIAL_ID, mismatch.trialId());
				mismatchNode.put("class", mismatch.trialClass());
				mismatchNode.put("kind", mismatch.kind().name());
				mismatchNode.put("expected", mismatch.expected().name());
				mismatchNode.put("verdict", mismatch.verdict().name());
				ArrayNode crossCheck = mismatchNode.putArray("cross_check");
				for (Verdict verdict : mismatch.crossCheck())
					crossCheck.add(verdict.name());
				mismatchNode.put(FAULTY, mismatch.faulty());
				if (mismatch.replacementId() != null)
					mismatchNode.put("replacement_id", mismatch.replacementId());
			}
		}
	}

	/**
	 * Writes an evaluator.
	 *
	 * @param resolution the evaluator
	 * @param node       the object that receives its properties
	 */
	private static void write(AssertionEvaluatorTierResolution resolution, ObjectNode node)
	{
		node.put(AGENT, resolution.agent());
		node.put(MODEL, resolution.model());
		node.put(EFFORT, resolution.effort());
	}

	/**
	 * Reads the stored selections.
	 *
	 * @return the selections, which are empty when the campaign has none
	 * @throws IOException if the file cannot be read or is not a selection file
	 */
	public List<RecordedSelection> read() throws IOException
	{
		// The file of an earlier version is the newer one if both exist: a write removes it after storing its own
		if (Files.exists(earlierFile))
		{
			Files.createDirectories(file.getParent());
			replacer.replace(earlierFile, file);
		}
		if (!Files.exists(file))
			return List.of();
		try
		{
			JsonNode root = json.readTree(Files.readString(file, StandardCharsets.UTF_8));
			if (root.path("format_version").asInt() != FORMAT_VERSION || !root.path("selections").isArray())
			{
				throw new IllegalArgumentException("It is not a version " + FORMAT_VERSION +
					" evaluator selection file");
			}
			List<RecordedSelection> selections = new ArrayList<>();
			for (JsonNode node : root.get("selections"))
				selections.add(selection(node));
			return selections;
		}
		catch (IllegalArgumentException | NullPointerException e)
		{
			throw new IOException(file + " is not a valid evaluator selection file: " + e.getMessage() +
				". Delete it so that the next confirmation selects the evaluators again.", e);
		}
	}

	/**
	 * Reads one selection.
	 *
	 * @param node the selection's object
	 * @return the selection
	 * @throws IllegalArgumentException if a property is missing or invalid
	 */
	private static RecordedSelection selection(JsonNode node)
	{
		String harnessName = text(node, "harness");
		Harness harness = Harness.fromCommandName(harnessName).orElseThrow(() ->
			new IllegalArgumentException("Unknown harness '" + harnessName + "'"));
		List<Rewrite> rewrites = new ArrayList<>();
		for (JsonNode rewrite : node.path("rewrites"))
		{
			List<MeasurableCondition> conditions = new ArrayList<>();
			for (JsonNode condition : rewrite.path("measurable_conditions"))
				conditions.add(new MeasurableCondition(text(condition, "degree_word"), text(condition, "condition")));
			rewrites.add(new Rewrite(text(rewrite, "tier"), text(rewrite, "before"), text(rewrite, "after"),
				conditions));
		}
		List<Change> changes = new ArrayList<>();
		for (JsonNode change : node.path("changes"))
		{
			changes.add(new Change(text(change, "tier"), new Settlement(text(change, TRIAL_ID),
				kind(text(change, "kind")), text(change, REASON))));
		}
		List<CacheUse> uses = new ArrayList<>();
		for (JsonNode use : node.path("cache_uses"))
		{
			uses.add(new CacheUse(resolution(use), use.path("reused").asBoolean(),
				use.path("first_round_disagreements").asInt(),
				WordingSensitivityCheckResult.valueOf(text(use, "check"))));
		}
		List<PilotDisagreement> pilots = new ArrayList<>();
		for (JsonNode pilot : node.path("pilot_disagreements"))
		{
			pilots.add(new PilotDisagreement(text(pilot, TRIAL_ID), Verdict.valueOf(text(pilot, "first")),
				Verdict.valueOf(text(pilot, "second"))));
		}
		String reason = null;
		if (node.hasNonNull(REASON))
			reason = EarlierEvaluatorReasons.current(text(node, REASON));
		return new RecordedSelection(harness, text(node, TEST_ID), text(node, ASSERTION_ID), text(node, "identity"),
			text(node, "original_text"), resolution(node), reason, text(node, "tuned_text"), rewrites, changes, uses,
			pilots, validation(node.path("validation")));
	}

	/**
	 * Reads a validation.
	 *
	 * @param node the validation's object, which is missing in a file that an earlier version wrote
	 * @return the validation
	 * @throws IllegalArgumentException if a property is missing or invalid
	 */
	private static RecordedValidation validation(JsonNode node)
	{
		if (node.isMissingNode())
			return RecordedValidation.NONE;
		List<RecordedValidation.Attempt> attempts = new ArrayList<>();
		for (JsonNode attempt : node.path("attempts"))
		{
			List<RecordedValidation.Mismatch> mismatches = new ArrayList<>();
			for (JsonNode mismatch : attempt.path("mismatches"))
			{
				List<Verdict> crossCheck = new ArrayList<>();
				for (JsonNode verdict : mismatch.path("cross_check"))
					crossCheck.add(Verdict.valueOf(verdict.asString()));
				String replacementId = null;
				if (mismatch.hasNonNull("replacement_id"))
					replacementId = text(mismatch, "replacement_id");
				JsonNode faulty = StoredNames.get(mismatch, EARLIER_FAULTY, FAULTY);
				mismatches.add(new RecordedValidation.Mismatch(text(mismatch, TRIAL_ID), text(mismatch, "class"),
					EvaluatorTrial.Kind.valueOf(text(mismatch, "kind")), Verdict.valueOf(text(mismatch, "expected")),
					Verdict.valueOf(text(mismatch, "verdict")), crossCheck,
					faulty != null && faulty.asBoolean(), replacementId));
			}
			String reason = null;
			if (attempt.hasNonNull(REASON))
				reason = EarlierEvaluatorReasons.current(text(attempt, REASON));
			JsonNode check = StoredNames.get(attempt, EARLIER_WORDING_SENSITIVITY_CHECK, WORDING_SENSITIVITY_CHECK);
			if (check == null || !check.isString())
				throw new IllegalArgumentException("The property '" + WORDING_SENSITIVITY_CHECK + "' must be text");
			attempts.add(new RecordedValidation.Attempt(resolution(attempt),
				WordingSensitivityCheckResult.valueOf(check.asString()), attempt.path("trial_count").asInt(),
				mismatches, reason));
		}
		return new RecordedValidation(node.path("trial_count").asInt(), node.path("weaker_check").asBoolean(),
			attempts);
	}

	/**
	 * Reads the kind of a settlement, which earlier versions stored as {@value #EARLIER_FAULTY_KIND} where CAT now
	 * stores {@code FAULTY}.
	 *
	 * @param name the stored name
	 * @return the kind
	 * @throws IllegalArgumentException if {@code name} is not the name of a kind
	 */
	private static AssertionRewrite.Kind kind(String name)
	{
		if (name.equals(EARLIER_FAULTY_KIND))
			return AssertionRewrite.Kind.FAULTY;
		return AssertionRewrite.Kind.valueOf(name);
	}

	/**
	 * Reads an evaluator.
	 *
	 * @param node the object that holds its properties
	 * @return the evaluator
	 * @throws IllegalArgumentException if a property is missing or blank
	 */
	private static AssertionEvaluatorTierResolution resolution(JsonNode node)
	{
		return new AssertionEvaluatorTierResolution(text(node, AGENT), text(node, MODEL), text(node, EFFORT));
	}

	/**
	 * Reads a required text property.
	 *
	 * @param node the object
	 * @param name the property's name
	 * @return the text
	 * @throws IllegalArgumentException if the property is missing or is not text
	 */
	private static String text(JsonNode node, String name)
	{
		JsonNode value = node.get(name);
		if (value == null || !value.isString())
			throw new IllegalArgumentException("The property '" + name + "' must be text");
		return value.asString();
	}
}
