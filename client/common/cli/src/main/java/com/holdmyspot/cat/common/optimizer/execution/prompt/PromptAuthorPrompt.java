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
import com.holdmyspot.cat.common.optimizer.campaign.HunkEvidence;
import com.holdmyspot.cat.common.optimizer.campaign.PairCounts;
import com.holdmyspot.cat.common.optimizer.campaign.SoundTest;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import com.holdmyspot.cat.common.optimizer.contract.Part;
import com.holdmyspot.cat.common.optimizer.contract.ProposalSchema;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorBrief;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorBrief.BelowReference;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorBrief.EarlierManifest;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorBrief.EndedAttempt;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorProtocol;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorManifest;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorReport;
import com.holdmyspot.cat.common.optimizer.execution.PromptAuthorConflict;
import com.holdmyspot.cat.common.optimizer.execution.NeededEdit;
import com.holdmyspot.cat.common.optimizer.inventory.EditableFiles;
import com.holdmyspot.cat.common.optimizer.inventory.BlockedEdit;
import com.holdmyspot.cat.common.optimizer.inventory.Operation;
import com.holdmyspot.cat.common.optimizer.inventory.Hunk;
import com.holdmyspot.cat.common.optimizer.port.SessionRequest;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;
import com.holdmyspot.cat.common.optimizer.port.SessionRole;
import com.holdmyspot.cat.common.optimizer.proposal.JsonResponse;
import com.holdmyspot.cat.common.optimizer.proposal.PromptTemplate;

import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeMap;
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
	private static final String NEEDED_EDITS = "needed_edits";
	private static final String KINDS = "kinds";
	private static final Set<String> REQUIRED_EDIT_PROPERTIES = Set.of("requirement", "path", "operation");
	private static final String TARGET = "target";
	private final JsonMapper json;
	private final ProposalSchema schema;
	private final JsonResponse responses;
	private final PromptTemplate prompt;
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
	 * author attempts under the confirmed contract with their kinds and results.
	 */
	@Override
	public SessionRequest request(PromptAuthorBrief brief, Path copy)
	{
		requireThat(brief, "brief").isNotNull();
		requireThat(copy, "copy").isNotNull();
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
		return new SessionRequest(SessionRole.PROMPT_AUTHOR, Part.DEVELOPMENT, copy, List.of(turn), readOnly,
			TIME_LIMIT, brief.contract().judge().profile());
	}

	/**
	 * Writes the failure evidence shared by prompt authors and approach ranking, with sections only when supplied.
	 *
	 * @param json  the operation-owned mapper
	 * @param brief the failure context
	 * @return development failures and ended certification attempts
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
		Optional<ObjectNode> output = responses.parseFinalResponse(result);
		if (output.isEmpty() ||
			!properties(output.get()).equals(Set.of(NEEDED_EDITS, KINDS, "hunks", "conflicts")))
			return Optional.empty();
		JsonNode edits = output.get().get(NEEDED_EDITS);
		if (edits == null || !edits.isArray())
			return Optional.empty();
		List<NeededEdit> neededEdits = new ArrayList<>();
		for (JsonNode edit : edits)
		{
			Optional<NeededEdit> neededEdit = parseNeededEdit(edit);
			if (neededEdit.isEmpty())
				return Optional.empty();
			neededEdits.add(neededEdit.get());
		}
		try
		{
			JsonNode kindNodes = output.get().get(KINDS);
			JsonNode hunks = output.get().get("hunks");
			if (!kindNodes.isArray() || !hunks.isArray())
				return Optional.empty();
			List<PromptAuthorKind> kinds = new ArrayList<>();
			for (JsonNode kind : kindNodes)
			{
				Set<String> properties = properties(kind);
				String fault = "";
				if (properties.contains("fault"))
				{
					fault = text(kind, "fault");
					properties.remove("fault");
				}
				if (!properties.equals(Set.of("name", "failures", "classification", "hunks")))
					return Optional.empty();
				kinds.add(new PromptAuthorKind(text(kind, "name"), texts(kind, "failures"),
					EnumNames.parse(text(kind, "classification"), FailureKind.class), texts(kind, "hunks"), fault));
			}
			List<HunkEvidence> evidence = new ArrayList<>();
			for (JsonNode hunk : hunks)
			{
				if (!properties(hunk).equals(Set.of("id", "path", "before_start", "before_end", "after_start",
					"after_end", "failures", "analogous", "dissimilar")) ||
					!hunk.get("path").isString() || !isRangeInteger(hunk, "before_start") ||
					!isRangeInteger(hunk, "before_end") ||
					!isRangeInteger(hunk, "after_start") || !isRangeInteger(hunk, "after_end") ||
					!hunk.get("failures").isArray())
				{
					return Optional.empty();
				}
				List<String> failures = new ArrayList<>();
				for (JsonNode failure : hunk.get("failures"))
				{
					if (!failure.isString() || failure.asString().isBlank())
						return Optional.empty();
					failures.add(failure.asString());
				}
				String dissimilar = null;
				if (!hunk.get("dissimilar").isNull())
					dissimilar = text(hunk, "dissimilar");
				evidence.add(new HunkEvidence(text(hunk, "id"), Path.of(hunk.get("path").asString()),
					hunk.get("before_start").asInt(), hunk.get("before_end").asInt(), hunk.get("after_start").asInt(),
					hunk.get("after_end").asInt(), failures, text(hunk, "analogous"), dissimilar));
			}
			List<PromptAuthorConflict> conflicts = new ArrayList<>();
			if (!output.get().get("conflicts").isArray())
				return Optional.empty();
			for (JsonNode conflict : output.get().get("conflicts"))
				conflicts.add(parseConflict(conflict));
			return Optional.of(new PromptAuthorReport(neededEdits, new PromptAuthorManifest(kinds, evidence),
				conflicts));
		}
		catch (IllegalArgumentException _)
		{
			return Optional.empty();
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
		if (!properties(node).equals(Set.of("failures", "requirement_ids", "quotations", "resolutions",
			"recommended", "reason")) || !isRangeInteger(node, "recommended") ||
			!node.get("quotations").isArray())
		{
			throw new IllegalArgumentException("Invalid conflict properties");
		}
		List<PromptAuthorConflict.Quotation> quotations = new ArrayList<>();
		for (JsonNode quotation : node.get("quotations"))
		{
			if (!properties(quotation).equals(Set.of("path", "text")) || !quotation.get("path").isString())
				throw new IllegalArgumentException("Invalid quotation properties");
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
			throw new IllegalArgumentException("Missing text array: " + name);
		List<String> result = new ArrayList<>();
		for (JsonNode value : array)
		{
			if (!value.isString() || value.asString().isBlank())
				throw new IllegalArgumentException("Invalid text in array: " + name);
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
			throw new IllegalArgumentException("Missing non-blank text: " + name);
		return value.asString();
	}

	/**
	 * Reads one element of the {@code needed_edits} array.
	 *
	 * @param node the element
	 * @return the needed edit, or empty if its fields or paths are invalid
	 */
	private static Optional<NeededEdit> parseNeededEdit(JsonNode node)
	{
		if (!node.isObject())
			return Optional.empty();
		Set<String> names = new HashSet<>();
		for (Map.Entry<String, JsonNode> property : node.properties())
		{
			if (!property.getValue().isString())
				return Optional.empty();
			names.add(property.getKey());
		}
		names.remove(TARGET);
		if (!names.equals(REQUIRED_EDIT_PROPERTIES))
			return Optional.empty();
		Optional<Operation> operation = findOperation(node.get("operation").asString());
		if (operation.isEmpty())
			return Optional.empty();
		try
		{
			Path target = null;
			if (node.has(TARGET))
				target = Path.of(node.get(TARGET).asString());
			return Optional.of(new NeededEdit(node.get("requirement").asString(),
				Path.of(node.get("path").asString()), operation.get(), target));
		}
		// Invalid path syntax and edits that violate NeededEdit's constraints both make the report malformed.
		catch (IllegalArgumentException _)
		{
			return Optional.empty();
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
			if (operation.name().toLowerCase(Locale.ROOT).equals(name))
				return Optional.of(operation);
		}
		return Optional.empty();
	}
}
