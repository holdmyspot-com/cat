package com.holdmyspot.cat.common.optimizer.execution.prompt;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.ProjectRuleLoader;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorDiagnosis;
import com.holdmyspot.cat.common.optimizer.campaign.PromptAuthorKind;
import com.holdmyspot.cat.common.optimizer.campaign.CellCounts;
import com.holdmyspot.cat.common.optimizer.campaign.DiagnosticRerun;
import com.holdmyspot.cat.common.optimizer.campaign.FailedAssertion;
import com.holdmyspot.cat.common.optimizer.campaign.Failure;
import com.holdmyspot.cat.common.optimizer.campaign.FailureSummary;
import com.holdmyspot.cat.common.optimizer.campaign.FailureKind;
import com.holdmyspot.cat.common.optimizer.campaign.PairCounts;
import com.holdmyspot.cat.common.optimizer.campaign.SoundTest;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.TestWorkspace;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorBrief;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorBrief.BelowReference;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorBrief.EarlierManifest;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorBrief.EndedAttempt;
import com.holdmyspot.cat.common.optimizer.execution.FirstDeparture;
import com.holdmyspot.cat.common.optimizer.execution.ChangedHunk;
import com.holdmyspot.cat.common.optimizer.execution.ChangedHunks;
import com.holdmyspot.cat.common.optimizer.execution.HunkCitation;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorProtocol;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorManifest;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorReport;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorConflict;
import com.holdmyspot.cat.common.optimizer.execution.NeededEdit;
import com.holdmyspot.cat.common.optimizer.inventory.EditableFiles;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.BlockedEdit;
import com.holdmyspot.cat.common.optimizer.inventory.Operation;
import com.holdmyspot.cat.common.optimizer.inventory.Hunk;
import com.holdmyspot.cat.common.optimizer.port.FollowUp;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.JsonResponse;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;

import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Builds requests for sessions that edit prompt files, and reads their reports of needed edits outside the allowed
 * paths and operations, together with their evidence manifest.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class PromptAuthorPrompt implements PromptAuthorProtocol
{
	private static final Duration TIME_LIMIT = Duration.ofMinutes(30);
	private static final String PROMPT_RESOURCE = "/optimizer/prompt-author/prompt-author.md";
	private static final String REPORT_SCHEMA_RESOURCE = "/optimizer/prompt-author/report.schema.json";
	/**
	 * Where new guidance goes when the project rules are a prompt source.
	 */
	private static final String PROJECT_RULE_RESOURCE = "/optimizer/prompt-author/new-guidance-project-rule.md";
	/**
	 * Where new guidance goes when no project rule loads.
	 */
	private static final String PROMPT_FILE_RESOURCE = "/optimizer/prompt-author/new-guidance-prompt-file.md";
	private static final String CORRECTION_RESOURCE = "/optimizer/prompt-author/prompt-author-correction.md";
	private static final String HUNK_IDS_RESOURCE = "/optimizer/prompt-author/prompt-author-hunk-ids.md";
	private static final String LISTING_RESOURCE = "/optimizer/prompt-author/prompt-author-listing.md";
	/**
	 * The properties that a hunk entry of a report held before CAT computed them: the path and the four line numbers.
	 */
	private static final List<String> COMPUTED_PROPERTIES = List.of("path", "before_start", "before_end",
		"after_start", "after_end");
	private static final String NEEDED_EDITS = "needed_edits";
	private static final String KINDS = "kinds";
	private static final Set<String> REQUIRED_EDIT_PROPERTIES = Set.of("requirement", "path", "operation");
	private static final String TARGET = "target";
	/**
	 * The turns that CAT sends after the prompt author's reply to the brief: one that lists the changed hunks and one
	 * that corrects the report.
	 */
	private static final int FOLLOW_UP_TURNS = 2;
	private final JsonMapper json;
	private final ProposalSchema schema;
	private final JsonResponse responses;
	private final PromptTemplate prompt;
	private final PromptTemplate correction;
	private final PromptTemplate hunkIds;
	private final PromptTemplate listing;
	private final String reportSchema;
	private final Set<Path> promptSources;
	private final String loaderConfiguration;
	private final String newGuidance;

	/**
	 * Creates the prompt author's prompt for the confirmed editable files.
	 *
	 * @param json the operation-owned JSON mapper
	 * @param schema writes the confirmed requirements, tests and evaluation settings as JSON for the prompt author
	 * @param promptSources the in-project prompt files and directories, relative to the project directory, at or below
	 *   which the prompt author may edit, create, rename and delete ordinary files; a request leaves out each one whose
	 *   path is a symbolic link to a file outside the project, because that file is read-only. When they hold the
	 *   project rules directory, a request tells the prompt author to put new guidance in a project rule; otherwise,
	 *   in a prompt file other than the instruction files that load into every session
	 * @param loaderConfiguration the files and directories that decide which prompt files load, at or below which
	 *   nothing may change
	 * @throws NullPointerException if any of the arguments are null or contain null
	 * @throws UncheckedIOException if the prompt author's packaged prompt or report schema cannot be read
	 */
	public PromptAuthorPrompt(JsonMapper json, ProposalSchema schema, Set<Path> promptSources,
		Set<Path> loaderConfiguration)
	{
		requireThat(json, "json").isNotNull();
		requireThat(schema, "schema").isNotNull();
		this.json = json;
		this.schema = schema;
		this.responses = new JsonResponse(json);
		this.prompt = PromptTemplate.load(PROMPT_RESOURCE);
		this.correction = PromptTemplate.load(CORRECTION_RESOURCE);
		this.hunkIds = PromptTemplate.load(HUNK_IDS_RESOURCE);
		this.listing = PromptTemplate.load(LISTING_RESOURCE);
		this.reportSchema = pretty(json.readTree(PromptTemplate.load(REPORT_SCHEMA_RESOURCE).text()));
		this.promptSources = Set.copyOf(promptSources);
		this.loaderConfiguration = list(loaderConfiguration);
		String placement;
		if (this.promptSources.contains(ProjectRuleLoader.rulesDirectory(Path.of(""))))
			placement = PROJECT_RULE_RESOURCE;
		else
			placement = PROMPT_FILE_RESOURCE;
		this.newGuidance = PromptTemplate.load(placement).text().stripTrailing();
	}

	/**
	 * Returns paths as a Markdown list.
	 *
	 * @param paths the paths
	 * @return one {@code - path} line per path in path order, or {@code - none} if there are none
	 * @throws NullPointerException if {@code paths} is null or contains null
	 */
	private static String list(Set<Path> paths)
	{
		List<Path> sorted = Set.copyOf(paths).stream().sorted().toList();
		if (sorted.isEmpty())
			return "- none";
		return sorted.stream().map(path -> "- " + PortablePaths.text(path)).collect(Collectors.joining("\n"));
	}

	/**
	 * Returns symbolic links as a Markdown list.
	 *
	 * @param links the resolved target of each link, keyed by the link's path
	 * @return one {@code - path -> target} line per link in path order, or {@code - none} if there are none
	 */
	private static String links(Map<Path, Path> links)
	{
		if (links.isEmpty())
			return "- none";
		return new TreeMap<>(links).entrySet().stream().
			map(entry -> "- " + PortablePaths.text(entry.getKey()) + " -> " + PortablePaths.text(entry.getValue())).
			collect(Collectors.joining("\n"));
	}

	/**
	 * Returns the prompt sources that the prompt author may edit as a Markdown list.
	 *
	 * @param links the resolved target of each symbolic link, keyed by the link's path
	 * @return one {@code - path} line per prompt source in path order, leaving out each source whose path is a link to
	 *   a file outside the project, or {@code - none} if no source remains
	 */
	private String editableSources(Map<Path, Path> links)
	{
		Set<Path> editable = new HashSet<>();
		for (Path source : promptSources)
		{
			Path target = links.get(source);
			if (target == null || !EditableFiles.isExternal(target))
				editable.add(source);
		}
		return list(editable);
	}

	/**
	 * Returns the edits outside the editable files that the user declined as a Markdown list.
	 *
	 * @param warnings the warnings that the user answered by continuing with the editable files, in the order answered
	 * @return one {@code - requirement <requirement>: <path> -> <target> (<limit>)} line per warning in order, without
	 *   {@code -> <target>} when the path is not a link, or {@code - none} if there are none
	 */
	private static String declinedEdits(List<BlockedEdit> warnings)
	{
		if (warnings.isEmpty())
			return "- none";
		List<String> lines = new ArrayList<>();
		for (BlockedEdit warning : warnings)
		{
			StringBuilder line = new StringBuilder("- requirement ").append(warning.requirement()).append(": ").
				append(PortablePaths.text(warning.path()));
			if (!warning.target().equals(warning.path()))
				line.append(" -> ").append(PortablePaths.text(warning.target()));
			line.append(" (").append(EnumNames.lowerCase(warning.limit())).append(')');
			lines.add(line.toString());
		}
		return String.join("\n", lines);
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * The prompt lists the editable prompt sources, leaving out each one whose path is a link to a file outside the
	 * project, the edits outside the editable files that the user declined, and a compact table of earlier prompt
	 * author attempts under the confirmed contract with their kinds and results. The request has two follow-up turns.
	 * The first lists the hunks that {@code changed} finds in the session's edits, each under an id that CAT assigns
	 * and with its text, and asks for the report, which cites the hunks by id; no turn is sent when the edits cannot be
	 * compared. The second lets the session correct its report once: when the report cannot be read, names a
	 * requirement that the contract lacks, cites an id that names no changed hunk (in {@code hunks} or in a kind),
	 * gives two {@code hunks} entries the same id or leaves a changed hunk uncited,
	 * it lists each problem with the JSON path of the value that it concerns, and, for a problem with a hunk, the ids
	 * of the changed hunks.
	 */
	@Override
	public SessionRequest request(PromptAuthorBrief brief, Path copy, ChangedHunks changed)
	{
		requireThat(brief, "brief").isNotNull();
		requireThat(copy, "copy").isNotNull();
		requireThat(changed, "changed").isNotNull();
		ObjectNode evidence = failureEvidence(json, brief);
		JsonNode failures = evidence.get("failures");
		JsonNode ended = evidence.get("ended_attempts");
		// The session works in a copy of the project, so it reads a recorded workspace file's file if it needs the content
		ObjectNode contract = DevelopmentContract.toJson(json, schema, brief.contract());
		DevelopmentContract.omitRecordedContent(contract);
		String turn = prompt.fill(Map.ofEntries(
			Map.entry("hunk_definition", Hunk.DEFINITION),
			Map.entry("prompt_sources", editableSources(brief.links())),
			Map.entry("loader_configuration", loaderConfiguration),
			Map.entry("new_guidance", newGuidance),
			Map.entry("links", links(brief.links())),
			Map.entry("declined_edits", declinedEdits(brief.answeredWarnings())),
			Map.entry("cell", brief.cell()),
			Map.entry("approach", brief.approach().text()),
			Map.entry("contract", json.writeValueAsString(contract)),
			Map.entry("campaign_edits", brief.campaignEdits()),
			Map.entry("failures", pretty(failures)),
			Map.entry("development_counts", pretty(encodeCounts(json, brief.developmentCounts()))),
			Map.entry("ended_attempts", pretty(ended)),
			Map.entry("earlier_attempts", earlierAttemptsTable(brief.earlierManifests())),
			Map.entry("sound_tests", pretty(encodeSoundTests(brief.soundTests()))),
			Map.entry("report_schema", reportSchema)));
		List<Path> readOnly = new ArrayList<>();
		for (int index = 0; index < brief.developmentFailures().size(); ++index)
		{
			if (!brief.evidenceSections().containsKey(brief.developmentId(index)))
				continue;
			Path transcriptDirectory = brief.developmentFailures().get(index).files().transcript().getParent();
			if (transcriptDirectory != null && !readOnly.contains(transcriptDirectory))
				readOnly.add(transcriptDirectory);
		}
		Set<String> requirements = new HashSet<>();
		for (Requirement requirement : brief.contract().requirements())
			requirements.add(requirement.id());
		FollowUp followUp = new FollowUp()
		{
			@Override
			public int maxTurns()
			{
				return FOLLOW_UP_TURNS;
			}

			@Override
			public Optional<String> next(SessionResult.Completed result)
			{
				if (result.responses().size() == 1)
					return listing(result, requirements, changed);
				return correction(result, requirements, changed);
			}
		};
		return new SessionRequest(SessionRole.PROMPT_AUTHOR, Part.DEVELOPMENT, copy, List.of(turn), readOnly,
			TIME_LIMIT, brief.contract().evaluator().profile(), TestWorkspace.NONE, List.of(), Optional.of(followUp));
	}

	/**
	 * Writes the failure evidence shared by prompt authors and approach ranking. A development failure has its evidence
	 * section and its {@code first_departure} object only when the brief supplies them.
	 *
	 * @param json  the operation-owned mapper
	 * @param brief the failure context
	 * @return development failures and ended prompt certification attempts
	 */
	public static ObjectNode failureEvidence(JsonMapper json, PromptAuthorBrief brief)
	{
		ArrayNode failures = json.createArrayNode();
		for (int index = 0; index < brief.developmentFailures().size(); ++index)
		{
			Failure failure = brief.developmentFailures().get(index);
			String id = brief.developmentId(index);
			ObjectNode node = FailureJson.encode(json, failure, id, brief.evidenceSections().get(id));
			ArrayNode reruns = node.putArray("diagnostic_reruns");
			for (DiagnosticRerun rerun : failure.reruns())
			{
				ObjectNode rerunNode = reruns.addObject();
				rerunNode.put("verdict", rerun.verdict().name().toLowerCase(Locale.ROOT));
				rerunNode.put("rationale", rerun.rationale());
			}
			FirstDeparture.Summary departure = brief.firstDepartures().get(id);
			if (departure != null)
				encodeFirstDeparture(node.putObject("first_departure"), departure);
			failures.add(node);
		}
		ArrayNode ended = json.createArrayNode();
		for (EndedAttempt attempt : brief.endedAttempts())
		{
			ObjectNode node = ended.addObject();
			node.put("index", attempt.index());
			node.put("outcome", attempt.outcome().label());
			node.set("counts", encodeCounts(json, attempt.counts()));
			ArrayNode attemptFailures = node.putArray("failures");
			for (FailureSummary failure : attempt.failures())
			{
				ObjectNode failureNode = attemptFailures.addObject();
				failureNode.put("cell", failure.cellId());
				failureNode.put("test", failure.testId());
				failureNode.put("boundary_class", failure.boundaryClass());
				ArrayNode failedAssertions = failureNode.putArray("failed_assertions");
				for (FailedAssertion failed : failure.failedAssertions())
				{
					failedAssertions.addObject().put("assertion_id", failed.assertionId()).
						put("behavior", failed.behavior());
				}
			}
			ArrayNode belowControl = node.putArray("below_control");
			for (BelowReference below : attempt.belowControl())
			{
				PairCounts pairs = below.pairs();
				belowControl.addObject().put("cell", below.cellId()).put("test", below.testId()).
					put("assertion_id", below.assertionId()).put("pairs", pairs.pairs()).
					put("candidate_passes", pairs.candidatePasses()).put("control_passes", pairs.referencePasses());
			}
			ArrayNode belowIncumbent = node.putArray("below_incumbent");
			for (BelowReference below : attempt.belowIncumbent())
			{
				PairCounts pairs = below.pairs();
				belowIncumbent.addObject().put("cell", below.cellId()).put("test", below.testId()).
					put("assertion_id", below.assertionId()).put("pairs", pairs.pairs()).
					put("candidate_passes", pairs.candidatePasses()).put("incumbent_passes", pairs.referencePasses());
			}
		}
		ObjectNode evidence = json.createObjectNode();
		evidence.set("failures", failures);
		evidence.set("ended_attempts", ended);
		return evidence;
	}

	/**
	 * Writes where a failed development trial first departed.
	 *
	 * @param node      the object to fill; {@code action_order} and {@code turn} are absent when the trial records no
	 *                  action of the agent, {@code next_comparison} is absent when there is none, and {@code cause} is
	 *                  {@code unknown} when the trial's events establish none
	 * @param departure the structural facts of the first departure
	 */
	private static void encodeFirstDeparture(ObjectNode node, FirstDeparture.Summary departure)
	{
		node.put("requirement_id", departure.requirementId()).
			put("agent", departure.agent()).
			put("observed", EnumNames.lowerCase(departure.observed()));
		departure.actionPosition().ifPresent(position ->
			node.put("action_order", position.order()).put("turn", position.turn()));
		node.put("earlier_actions", departure.earlierActions());
		ArrayNode plausible = node.putArray("plausible_explanations");
		for (FirstDeparture.Explanation explanation : departure.plausible())
			plausible.add(EnumNames.lowerCase(explanation));
		node.put("cause", departure.cause().map(EnumNames::lowerCase).orElse("unknown"));
		departure.nextComparison().ifPresent(explanation ->
			node.put("next_comparison", EnumNames.lowerCase(explanation)));
	}

	/**
	 * Writes the tests that a test revision reported sound under the confirmed contract.
	 *
	 * @param soundTests the reports in report order
	 * @return one object per report with its {@code test} and the {@code reasons} it needs no change
	 */
	private ArrayNode encodeSoundTests(List<SoundTest> soundTests)
	{
		ArrayNode nodes = json.createArrayNode();
		for (SoundTest report : soundTests)
			nodes.addObject().put("test", report.test()).put("reasons", report.reasons());
		return nodes;
	}

	/**
	 * Renders earlier prompt author attempts as a compact Markdown table without hunk evidence or rejection prose.
	 *
	 * @param manifests the earlier attempts in retention order
	 * @return the table header and one row per attempt, oldest first; only the header when there are none
	 */
	public static String earlierAttemptsTable(List<EarlierManifest> manifests)
	{
		StringJoiner table = new StringJoiner("\n");
		table.add("| Attempt | Cell | Result | Manifest rejected | Kinds (classification, failures) |");
		table.add("| --- | --- | --- | --- | --- |");
		List<EarlierManifest> ordered = manifests.stream().
			sorted(Comparator.comparingInt(manifest -> manifest.diagnosis().number())).toList();
		for (EarlierManifest manifest : ordered)
		{
			PromptAuthorDiagnosis diagnosis = manifest.diagnosis();
			StringJoiner kinds = new StringJoiner("; ");
			for (PromptAuthorKind kind : diagnosis.kinds())
			{
				kinds.add(tableCell(kind.name()) + " (" + EnumNames.lowerCase(kind.classification()) + ", " +
					kind.failures().size() + ")");
			}
			String rejected;
			if (diagnosis.rejections().isEmpty())
				rejected = "no";
			else
				rejected = "yes";
			table.add("| %d | %s | %s | %s | %s |".formatted(diagnosis.number(), tableCell(diagnosis.cell()),
				EnumNames.lowerCase(manifest.result()), rejected, kinds));
		}
		return table.toString();
	}

	/**
	 * Escapes text for a single Markdown table cell and keeps it on one line.
	 *
	 * @param text the cell's text
	 * @return the text with backslashes and pipes escaped and line breaks represented by spaces
	 */
	private static String tableCell(String text)
	{
		return text.replace("\\", "\\\\").replace("|", "\\|").replace("\r", " ").replace("\n", " ");
	}

	/**
	 * Writes outcome counts per cell: one prompt test under one trial profile.
	 *
	 * @param json   the operation-owned mapper
	 * @param counts the trial passes and failures to show the prompt author, keyed by cell identifier
	 * @return an object with one {@code passes}, {@code failures} pair per cell, in cell identifier order
	 */
	private static ObjectNode encodeCounts(JsonMapper json, Map<String, CellCounts> counts)
	{
		ObjectNode node = json.createObjectNode();
		for (Map.Entry<String, CellCounts> entry : new TreeMap<>(counts).entrySet())
		{
			ObjectNode cell = node.putObject(entry.getKey());
			cell.put("passes", entry.getValue().passes());
			cell.put("failures", entry.getValue().failures());
		}
		return node;
	}

	/**
	 * Returns JSON as indented text.
	 *
	 * @param node the JSON
	 * @return the text
	 */
	private String pretty(JsonNode node)
	{
		return json.writerWithDefaultPrettyPrinter().writeValueAsString(node);
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * The report is the final response when it is exactly one JSON object, bare or alone inside one Markdown code
	 * fence, that holds the manifest and a {@code needed_edits} array as the report schema requires. Each edit holds
	 * a non-blank {@code requirement}, a {@code path}, an {@code operation} that names an {@link Operation} in lower
	 * case and, optionally, a {@code target}. Path validation follows the schema's parsed-path constraints, including
	 * normalized paths with no leading {@code ..} segment.
	 */
	@Override
	public Optional<PromptAuthorReport> report(SessionResult.Completed result)
	{
		requireThat(result, "result").isNotNull();
		try
		{
			return Optional.of(read(result));
		}
		catch (IllegalArgumentException _)
		{
			return Optional.empty();
		}
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * Each problem starts with the JSON path of the value that it concerns, such as
	 * {@code $.needed_edits[1].requirement}, or describes the final response as a whole. A report that cannot be read
	 * has one problem, the first that the reading met.
	 */
	@Override
	public List<String> problems(SessionResult.Completed result, Set<String> requirements)
	{
		requireThat(result, "result").isNotNull();
		requireThat(requirements, "requirements").isNotNull();
		PromptAuthorReport report;
		try
		{
			report = read(result);
		}
		catch (IllegalArgumentException e)
		{
			return List.of(e.getMessage());
		}
		return report.unknownRequirements(requirements);
	}

	/**
	 * Returns the turn that lists the hunks of the session's edits and asks for the report.
	 *
	 * @param result the session's result after its reply to the brief
	 * @param requirements the identifiers of the contract's requirements
	 * @param changed finds the hunks that the session's edits make
	 * @return the turn, or empty if the edits cannot be compared with the working candidate
	 */
	private Optional<String> listing(SessionResult.Completed result, Set<String> requirements,
		ChangedHunks changed)
	{
		Optional<List<ChangedHunk>> actual = changed.of(result);
		if (actual.isEmpty())
			return Optional.empty();
		return Optional.of(listing.fill(Map.of("changed_hunks", hunkListing(actual.get()),
			"requirements", requirementList(requirements), "report_schema", reportSchema)));
	}

	/**
	 * Returns the turn that asks the session to correct its report.
	 *
	 * @param result the session's result after its reply to the turn that listed the hunks
	 * @param requirements the identifiers of the contract's requirements
	 * @param changed finds the hunks that the session's edits make
	 * @return the turn that lists the report's problems, or empty if the report is valid and cites exactly the ids of
	 *   the hunks of the session's edits
	 */
	private Optional<String> correction(SessionResult.Completed result, Set<String> requirements,
		ChangedHunks changed)
	{
		List<String> problems = new ArrayList<>(problems(result, requirements));
		String ids = "";
		Optional<PromptAuthorReport> report = report(result);
		Optional<List<ChangedHunk>> actual = Optional.empty();
		if (report.isPresent())
			actual = changed.of(result);
		if (actual.isPresent())
		{
			List<Hunk> hunks = actual.get().stream().map(ChangedHunk::hunk).toList();
			List<String> uncovered = report.orElseThrow().manifest().coverageViolations(hunks);
			if (!uncovered.isEmpty())
			{
				problems.addAll(uncovered);
				ids = hunkIds.fill(Map.of("changed_hunks", hunkIdList(hunks))).stripTrailing() + "\n\n";
			}
		}
		if (problems.isEmpty())
			return Optional.empty();
		StringJoiner list = new StringJoiner("\n");
		for (String problem : problems)
			list.add("- " + problem);
		return Optional.of(correction.fill(Map.of("problems", list.toString(),
			"requirements", requirementList(requirements), "hunk_ids", ids, "report_schema", reportSchema)));
	}

	/**
	 * Returns the changed hunks with their text, for the turn that asks for the report.
	 *
	 * @param hunks the hunks
	 * @return one section per hunk, with its id and its removed and added lines, or a sentence saying that the edits
	 *   changed no hunk
	 */
	private static String hunkListing(List<ChangedHunk> hunks)
	{
		if (hunks.isEmpty())
			return "Your edits changed no file, so `hunks` must be an empty array and no kind may name a hunk.";
		StringJoiner sections = new StringJoiner("\n\n");
		for (ChangedHunk changed : hunks)
		{
			StringBuilder fence = new StringBuilder("```");
			while (changed.text().contains(fence))
				fence.append('`');
			sections.add("`" + changed.hunk().id() + "`\n" + fence + "diff\n" + changed.text() + fence);
		}
		return sections.toString();
	}

	/**
	 * Returns the ids of the changed hunks as a Markdown list.
	 *
	 * @param hunks the hunks
	 * @return one line per hunk with its identifier, or a line saying that the edits changed no hunk
	 */
	private static String hunkIdList(List<Hunk> hunks)
	{
		if (hunks.isEmpty())
			return "- none: your edits changed no file, so `hunks` must be an empty array";
		return hunks.stream().map(hunk -> "- " + hunk.id()).collect(Collectors.joining("\n"));
	}

	/**
	 * Returns requirement identifiers as a Markdown list.
	 *
	 * @param requirements the identifiers
	 * @return one {@code - identifier} line per identifier in order
	 */
	private static String requirementList(Set<String> requirements)
	{
		return requirements.stream().sorted().map(requirement -> "- " + requirement).
			collect(Collectors.joining("\n"));
	}

	/**
	 * Reads the report from the final response.
	 *
	 * @param result the completed session
	 * @return the report
	 * @throws IllegalArgumentException if the final response is not a well-formed report; the message holds the
	 *   problem
	 */
	private PromptAuthorReport read(SessionResult.Completed result)
	{
		Optional<ObjectNode> output = responses.parseFinalResponse(result);
		if (output.isEmpty())
		{
			throw new IllegalArgumentException("Your final response is not exactly one JSON object, bare or alone " +
				"inside one Markdown code fence");
		}
		Set<String> names = properties(output.get());
		Set<String> expected = Set.of(NEEDED_EDITS, KINDS, "hunks", "conflicts");
		for (String name : new TreeSet<>(names))
		{
			if (!expected.contains(name))
				throw new IllegalArgumentException("$ has the property '" + name + "', which the schema does not allow");
		}
		for (String name : new TreeSet<>(expected))
		{
			if (!names.contains(name))
				throw new IllegalArgumentException("$ lacks the property '" + name + "', which the schema requires");
		}
		JsonNode edits = output.get().get(NEEDED_EDITS);
		if (!edits.isArray())
			throw new IllegalArgumentException("$.needed_edits is not an array");
		List<NeededEdit> neededEdits = new ArrayList<>();
		int index = 0;
		for (JsonNode edit : edits)
		{
			neededEdits.add(parseNeededEdit(edit, "$.needed_edits[" + index + "]"));
			++index;
		}
		JsonNode kindNodes = output.get().get(KINDS);
		JsonNode hunks = output.get().get("hunks");
		if (!kindNodes.isArray())
			throw new IllegalArgumentException("$.kinds is not an array");
		if (!hunks.isArray())
			throw new IllegalArgumentException("$.hunks is not an array");
		List<PromptAuthorKind> kinds = new ArrayList<>();
		index = 0;
		for (JsonNode kind : kindNodes)
		{
			kinds.add(guarded("$.kinds[" + index + "]", () -> parseKind(kind)));
			++index;
		}
		List<HunkCitation> evidence = new ArrayList<>();
		index = 0;
		for (JsonNode hunk : hunks)
		{
			evidence.add(guarded("$.hunks[" + index + "]", () -> parseHunk(hunk)));
			++index;
		}
		List<PromptAuthorConflict> conflicts = new ArrayList<>();
		if (!output.get().get("conflicts").isArray())
			throw new IllegalArgumentException("$.conflicts is not an array");
		index = 0;
		for (JsonNode conflict : output.get().get("conflicts"))
		{
			conflicts.add(guarded("$.conflicts[" + index + "]", () -> parseConflict(conflict)));
			++index;
		}
		return new PromptAuthorReport(neededEdits, new PromptAuthorManifest(kinds, evidence), conflicts);
	}

	/**
	 * Reads one value of the report.
	 *
	 * @param <T> the type of value
	 * @param path the JSON path of the value
	 * @param reader reads the value
	 * @return the value
	 * @throws IllegalArgumentException if the value is invalid; the message starts with {@code path} unless the reader's
	 *   own message already starts with a JSON path
	 */
	private static <T> T guarded(String path, Supplier<T> reader)
	{
		try
		{
			return reader.get();
		}
		catch (IllegalArgumentException e)
		{
			String message = e.getMessage();
			if (message != null && message.startsWith("$"))
				throw e;
			throw new IllegalArgumentException(path + " is invalid: " + message, e);
		}
	}

	/**
	 * Reads one failure kind.
	 *
	 * @param kind the kind's JSON
	 * @return the kind
	 * @throws IllegalArgumentException if its shape or values are invalid
	 */
	private static PromptAuthorKind parseKind(JsonNode kind)
	{
		Set<String> properties = properties(kind);
		String fault = "";
		if (properties.contains("fault"))
		{
			fault = text(kind, "fault");
			properties.remove("fault");
		}
		requireProperties(kind, properties, Set.of("name", "failures", "classification", "hunks"));
		String classification = text(kind, "classification");
		FailureKind failureKind;
		try
		{
			failureKind = EnumNames.parse(classification, FailureKind.class);
		}
		catch (IllegalArgumentException _)
		{
			throw new IllegalArgumentException("'classification' is '" + classification + "'; use one of " +
				Arrays.stream(FailureKind.values()).map(EnumNames::lowerCase).collect(Collectors.joining(", ")));
		}
		return new PromptAuthorKind(text(kind, "name"), texts(kind, "failures"), failureKind, texts(kind, "hunks"),
			fault);
	}

	/**
	 * Reads one hunk's citation.
	 *
	 * @param hunk the hunk's JSON
	 * @return the citation
	 * @throws IllegalArgumentException if its shape or values are invalid
	 */
	private static HunkCitation parseHunk(JsonNode hunk)
	{
		Set<String> properties = properties(hunk);
		List<String> computed = COMPUTED_PROPERTIES.stream().filter(properties::contains).
			map(name -> "the property '" + name + "'").toList();
		if (!computed.isEmpty())
		{
			throw new IllegalArgumentException("it has " + String.join(" and ", computed) +
				", which the schema does not allow: CAT computes a hunk's path and line numbers, so write only " +
				"the id that CAT assigned to the hunk");
		}
		requireProperties(hunk, properties, Set.of("id", "failures", "analogous", "dissimilar"));
		String dissimilar = null;
		if (!hunk.get("dissimilar").isNull())
			dissimilar = text(hunk, "dissimilar");
		return new HunkCitation(text(hunk, "id"), texts(hunk, "failures"), text(hunk, "analogous"), dissimilar);
	}

	/**
	 * Requires an object to have exactly the given properties.
	 *
	 * @param node the object
	 * @param actual the names of the object's properties that count
	 * @param expected the names that the schema requires
	 * @throws IllegalArgumentException if a property is missing or not allowed
	 */
	private static void requireProperties(JsonNode node, Set<String> actual, Set<String> expected)
	{
		if (!node.isObject())
			throw new IllegalArgumentException("it is not an object");
		for (String name : new TreeSet<>(actual))
		{
			if (!expected.contains(name))
				throw new IllegalArgumentException("it has the property '" + name + "', which the schema does not allow");
		}
		for (String name : new TreeSet<>(expected))
		{
			if (!actual.contains(name))
				throw new IllegalArgumentException("it lacks the property '" + name + "', which the schema requires");
		}
	}

	/**
	 * Reads a conflict's complete shape and constrained values.
	 *
	 * @param node the conflict object
	 * @return the conflict
	 * @throws IllegalArgumentException if its shape or values are invalid
	 */
	private static PromptAuthorConflict parseConflict(JsonNode node)
	{
		requireProperties(node, properties(node), Set.of("failures", "requirement_ids", "quotations", "resolutions",
			"recommended", "reason"));
		if (!isRangeInteger(node, "recommended"))
			throw new IllegalArgumentException("'recommended' is not an integer");
		if (!node.get("quotations").isArray())
			throw new IllegalArgumentException("'quotations' is not an array");
		List<PromptAuthorConflict.Quotation> quotations = new ArrayList<>();
		for (JsonNode quotation : node.get("quotations"))
		{
			requireProperties(quotation, properties(quotation), Set.of("path", "text"));
			if (!quotation.get("path").isString())
				throw new IllegalArgumentException("A quotation's 'path' is not a string");
			quotations.add(new PromptAuthorConflict.Quotation(Path.of(quotation.get("path").asString()),
				text(quotation, "text")));
		}
		return new PromptAuthorConflict(texts(node, "failures"), texts(node, "requirement_ids"), quotations,
			texts(node, "resolutions"), node.get("recommended").asInt(), text(node, "reason"));
	}

	/**
	 * Reads an array of non-blank strings.
	 *
	 * @param node the containing object
	 * @param name the array property
	 * @return its text values, in order
	 * @throws IllegalArgumentException if the array or an element is invalid
	 */
	private static List<String> texts(JsonNode node, String name)
	{
		JsonNode array = node.get(name);
		if (array == null || !array.isArray())
			throw new IllegalArgumentException("'" + name + "' is not an array of text");
		List<String> result = new ArrayList<>();
		for (JsonNode value : array)
		{
			if (!value.isString() || value.asString().isBlank())
				throw new IllegalArgumentException("'" + name + "' holds a value that is not non-blank text");
			result.add(value.asString());
		}
		return result;
	}

	/**
	 * Checks an annotation coordinate's integer representation.
	 *
	 * @param node the annotation
	 * @param name the coordinate property
	 * @return whether it is an integer fitting in a Java line index
	 */
	private static boolean isRangeInteger(JsonNode node, String name)
	{
		JsonNode value = node.get(name);
		return value.isIntegralNumber() && value.canConvertToInt();
	}

	/**
	 * Returns the names of an object's properties.
	 *
	 * @param node the report value
	 * @return the names, empty for a non-object
	 */
	private static Set<String> properties(JsonNode node)
	{
		Set<String> result = new HashSet<>();
		if (node.isObject())
		{
			for (Map.Entry<String, JsonNode> property : node.properties())
				result.add(property.getKey());
		}
		return result;
	}

	/**
	 * Reads required non-blank report text.
	 *
	 * @param node the object
	 * @param name the property
	 * @return the text
	 * @throws IllegalArgumentException if the property is absent, non-textual or blank
	 */
	private static String text(JsonNode node, String name)
	{
		JsonNode value = node.get(name);
		if (value == null || !value.isString() || value.asString().isBlank())
			throw new IllegalArgumentException("'" + name + "' is not non-blank text");
		return value.asString();
	}

	/**
	 * Reads one element of the {@code needed_edits} array.
	 *
	 * @param node the element
	 * @param path the element's JSON path
	 * @return the needed edit
	 * @throws IllegalArgumentException if its fields or paths are invalid; the message starts with the JSON path of the
	 *   value that is invalid
	 */
	private static NeededEdit parseNeededEdit(JsonNode node, String path)
	{
		if (!node.isObject())
			throw new IllegalArgumentException(path + " is not an object");
		Set<String> names = new HashSet<>();
		for (Map.Entry<String, JsonNode> property : node.properties())
		{
			if (!property.getValue().isString())
				throw new IllegalArgumentException(path + "." + property.getKey() + " is not a string");
			names.add(property.getKey());
		}
		for (String name : new TreeSet<>(names))
		{
			if (!REQUIRED_EDIT_PROPERTIES.contains(name) && !name.equals(TARGET))
			{
				throw new IllegalArgumentException(path + " has the property '" + name +
					"', which the schema does not allow");
			}
		}
		for (String name : new TreeSet<>(REQUIRED_EDIT_PROPERTIES))
		{
			if (!names.contains(name))
				throw new IllegalArgumentException(path + " lacks the property '" + name + "', which the schema requires");
		}
		String requirement = node.get("requirement").asString();
		if (requirement.isBlank())
			throw new IllegalArgumentException(path + ".requirement is blank");
		String operationName = node.get("operation").asString();
		Optional<Operation> operation = findOperation(operationName);
		if (operation.isEmpty())
		{
			throw new IllegalArgumentException(path + ".operation is '" + operationName + "'; use one of " +
				Arrays.stream(Operation.values()).map(EnumNames::lowerCase).collect(Collectors.joining(", ")));
		}
		Path editPath = inventoryPath(node.get("path").asString(), path + ".path");
		Path target = null;
		if (node.has(TARGET))
			target = inventoryPath(node.get(TARGET).asString(), path + "." + TARGET);
		return new NeededEdit(requirement, editPath, operation.get(), target);
	}

	/**
	 * Reads a path that the report names.
	 *
	 * @param text the path's text
	 * @param name the JSON path of the value
	 * @return the path
	 * @throws IllegalArgumentException if the path is empty, not normalized or starts with {@code ..}; the message
	 *   starts with {@code name}
	 */
	private static Path inventoryPath(String text, String name)
	{
		try
		{
			Path path = Path.of(text);
			FileInventory.requireInventoryPath(path, "path");
			return path;
		}
		catch (IllegalArgumentException _)
		{
			throw new IllegalArgumentException(name + " is '" + text + "'; use a non-empty path that is normalized, " +
				"with no '.' or '..' segment and no leading '..'");
		}
	}

	/**
	 * Returns the operation that the report names.
	 *
	 * @param name the operation's name in lower case
	 * @return the operation, or empty if no operation has the name
	 */
	private static Optional<Operation> findOperation(String name)
	{
		for (Operation operation : Operation.values())
		{
			if (EnumNames.lowerCase(operation).equals(name))
				return Optional.of(operation);
		}
		return Optional.empty();
	}
}
