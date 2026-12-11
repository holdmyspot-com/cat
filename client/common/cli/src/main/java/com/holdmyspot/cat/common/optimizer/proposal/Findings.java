package com.holdmyspot.cat.common.optimizer.proposal;

import com.holdmyspot.cat.common.PortablePaths;
import com.holdmyspot.cat.common.optimizer.campaign.Outcome;
import com.holdmyspot.cat.common.optimizer.contract.CapabilityRanking;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.Requirement;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;
import com.holdmyspot.cat.common.optimizer.proposal.BlockedEditFinding.ConflictResolution;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import tools.jackson.databind.JsonNode;

/**
 * Validates {@link ContractAuthorProtocol}'s additional findings alongside the proposed contract:
 * {@code profile_restriction}, {@code capability_ranking}, {@code prompt_certification_profiles},
 * {@code scope_conditions}, {@code conflicts} and {@code blocked_edits}, as
 * {@code contract-author-findings.schema.json} describes them.
 * <p>
 * Each violation is reported at its location in the contract author's output, in the form that the proposal schema
 * uses.
 */
final class Findings
{
	/**
	 * The property that lists the derived prompt sources, which CAT computes instead of the contract author.
	 */
	static final String DERIVED_SOURCES = "derived_sources";
	/**
	 * The property that lists the user's profile restriction.
	 */
	static final String PROFILE_RESTRICTION = "profile_restriction";
	/**
	 * The property that lists the capability ranking that the user's feedback supplies.
	 */
	static final String CAPABILITY_RANKING = "capability_ranking";
	/**
	 * The property that lists the profiles of the prompt certification scope that the user described.
	 */
	static final String PROMPT_CERTIFICATION_PROFILES = "prompt_certification_profiles";
	/**
	 * The source of a capability ranking that the user's feedback supplies.
	 */
	static final String FEEDBACK_RANKING_SOURCE = "the user's revision feedback";
	/**
	 * The property that lists the scope conditions.
	 */
	static final String SCOPE_CONDITIONS = "scope_conditions";
	/**
	 * The property that lists the conflicting requirements.
	 */
	static final String CONFLICTS = "conflicts";
	/**
	 * The property that lists the edits that CAT cannot make, which would meet requirements or resolve conflicts.
	 */
	static final String BLOCKED_EDITS = "blocked_edits";
	/**
	 * The outcome that each scope condition reports.
	 */
	private static final List<Outcome> CONDITIONS = List.of(Outcome.UNSUPPORTED_INSTRUCTION_SOURCE,
		Outcome.UNSUPPORTED_OUTPUT, Outcome.INELIGIBLE_TRIAL_EFFECT, Outcome.UNSUPPORTED_TEST_INTERACTION);
	private static final Map<String, Outcome> CONDITIONS_BY_NAME = CONDITIONS.stream().
		collect(Collectors.toUnmodifiableMap(Findings::conditionName, outcome -> outcome));
	private static final String CONDITION_NAMES = CONDITIONS.stream().map(Findings::conditionName).
		collect(Collectors.joining(", "));
	private final List<String> problems;
	private final Set<Path> editablePaths;

	/**
	 * Creates a reader that appends violations to the supplied list.
	 *
	 * @param problems      receives one message per violation
	 * @param editablePaths the paths, relative to the project, that the campaign can edit, which a blocked edit may
	 *                      not name
	 */
	Findings(List<String> problems, Set<Path> editablePaths)
	{
		this.problems = problems;
		this.editablePaths = editablePaths;
	}

	/**
	 * Reads the user's profile restriction.
	 *
	 * @param node the {@code profile_restriction} value, or null if the output omits it
	 * @return the patterns that are valid
	 */
	List<TrialProfile> profileRestriction(JsonNode node)
	{
		return patterns(node, PROFILE_RESTRICTION);
	}

	/**
	 * Reads the profiles of the prompt certification scope that the user described.
	 *
	 * @param node the {@code prompt_certification_profiles} value, or null if the output omits it
	 * @return the patterns that are valid
	 */
	List<TrialProfile> promptCertificationProfiles(JsonNode node)
	{
		return patterns(node, PROMPT_CERTIFICATION_PROFILES);
	}

	/**
	 * Reads the capability ranking that the user's feedback supplies.
	 *
	 * @param node the {@code capability_ranking} value, or null if the output omits it
	 * @return the ranking, or empty if the feedback supplies none or the value is invalid
	 */
	Optional<CapabilityRanking> capabilityRanking(JsonNode node)
	{
		String location = "$." + CAPABILITY_RANKING;
		if (!isArray(node, location) || node.isEmpty())
			return Optional.empty();
		Optional<List<String>> families = strings(node, location, 1, true, "family");
		if (families.isEmpty())
			return Optional.empty();
		try
		{
			return Optional.of(new CapabilityRanking(families.get(), FEEDBACK_RANKING_SOURCE));
		}
		catch (IllegalArgumentException e)
		{
			problems.add(location + ": " + e.getMessage());
			return Optional.empty();
		}
	}

	/**
	 * Reads profile patterns.
	 *
	 * @param node the value, or null if the output omits it
	 * @param name the property name
	 * @return the patterns that are valid
	 */
	private List<TrialProfile> patterns(JsonNode node, String name)
	{
		List<TrialProfile> patterns = new ArrayList<>();
		String location = "$." + name;
		if (!isArray(node, location))
			return patterns;
		for (int i = 0; i < node.size(); ++i)
		{
			String itemLocation = location + "[" + i + "]";
			JsonNode item = node.get(i);
			if (!isObject(item, itemLocation, Set.of("model", "effort")))
				continue;
			String model = string(item, "model", itemLocation);
			String effort = string(item, "effort", itemLocation);
			if (model == null || effort == null)
				continue;
			try
			{
				patterns.add(new TrialProfile(model, effort));
			}
			catch (IllegalArgumentException e)
			{
				problems.add(itemLocation + ": " + e.getMessage());
			}
		}
		return patterns;
	}

	/**
	 * Reads a required string property that may be empty.
	 *
	 * @param object the object
	 * @param name the property name
	 * @param location the location of the object
	 * @return the value, or null if it is invalid
	 */
	private String string(JsonNode object, String name, String location)
	{
		JsonNode value = object.get(name);
		String valueLocation = location + "." + name;
		if (value == null)
		{
			problems.add(valueLocation + ": required property is missing");
			return null;
		}
		if (!value.isString())
		{
			problems.add(valueLocation + ": expected string but found " + typeOf(value));
			return null;
		}
		return value.asString();
	}

	/**
	 * Reads the scope conditions.
	 *
	 * @param node the {@code scope_conditions} value, or null if the output omits it
	 * @return the conditions that are valid
	 */
	List<ScopeCondition> scopeConditions(JsonNode node)
	{
		List<ScopeCondition> conditions = new ArrayList<>();
		String location = "$." + SCOPE_CONDITIONS;
		if (!isArray(node, location))
			return conditions;
		for (int i = 0; i < node.size(); ++i)
		{
			String itemLocation = location + "[" + i + "]";
			JsonNode item = node.get(i);
			if (!isObject(item, itemLocation, Set.of("condition", "requirement_ids", "evidence")))
				continue;
			Outcome outcome = null;
			String condition = text(item, "condition", itemLocation);
			if (condition != null)
			{
				outcome = CONDITIONS_BY_NAME.get(condition);
				if (outcome == null)
					problems.add(itemLocation + ".condition: must be one of " + CONDITION_NAMES);
			}
			Optional<List<String>> requirementIds = strings(item.get("requirement_ids"),
				itemLocation + ".requirement_ids", 1, false, "requirement identifier");
			String evidence = text(item, "evidence", itemLocation);
			if (outcome != null && requirementIds.isPresent() && evidence != null)
				conditions.add(new ScopeCondition(outcome, requirementIds.get(), evidence));
		}
		return conditions;
	}

	/**
	 * Reads the groups of conflicting requirements.
	 *
	 * @param node the {@code conflicts} value, or null if the output omits it
	 * @return the conflicts that are valid
	 */
	List<Conflict> conflicts(JsonNode node)
	{
		List<Conflict> conflicts = new ArrayList<>();
		String location = "$." + CONFLICTS;
		if (!isArray(node, location))
			return conflicts;
		for (int i = 0; i < node.size(); ++i)
		{
			String itemLocation = location + "[" + i + "]";
			JsonNode item = node.get(i);
			if (!isObject(item, itemLocation, Set.of("requirement_ids", "evidence",
				"resolutions", "recommended", "reason")))
				continue;
			Optional<List<String>> requirementIds = strings(item.get("requirement_ids"),
				itemLocation + ".requirement_ids", 2, true, "requirement identifier");
			String evidence = text(item, "evidence", itemLocation);
			Optional<List<String>> resolutions = strings(item.get("resolutions"), itemLocation + ".resolutions",
				2, true, "resolution");
			Integer recommended = position(item.get("recommended"), itemLocation + ".recommended",
				item.path("resolutions").size());
			String reason = text(item, "reason", itemLocation);
			if (requirementIds.isPresent() && evidence != null && resolutions.isPresent() && recommended != null &&
				reason != null)
			{
				conflicts.add(new Conflict(requirementIds.get(), evidence, resolutions.get(), recommended, reason));
			}
		}
		return conflicts;
	}

	/**
	 * Reads the edits that CAT cannot make.
	 *
	 * @param node the {@code blocked_edits} value, or null if the output omits it
	 * @param conflicts the conflicts that the output lists, which a blocked edit may resolve
	 * @return the blocked edits that are valid
	 */
	List<BlockedEditFinding> blockedEdits(JsonNode node, List<Conflict> conflicts)
	{
		List<BlockedEditFinding> edits = new ArrayList<>();
		if (node == null)
			return edits;
		String location = "$." + BLOCKED_EDITS;
		if (!isArray(node, location))
			return edits;
		for (int i = 0; i < node.size(); ++i)
		{
			String itemLocation = location + "[" + i + "]";
			JsonNode item = node.get(i);
			if (!isObject(item, itemLocation, Set.of("requirement_ids", "conflict", "resolution", "path", "edit")))
				continue;
			Optional<List<String>> requirementIds = strings(item.get("requirement_ids"),
				itemLocation + ".requirement_ids", 1, true, "requirement identifier");
			Path path = inventoryPath(item, "path", itemLocation);
			if (path != null && editablePaths.contains(path))
			{
				problems.add(itemLocation + ".path: `" + PortablePaths.text(path) + "` is a file that the campaign " +
					"can edit, so an edit to it is not one that CAT cannot make. Leave it out of " + BLOCKED_EDITS +
					" and state the edit as a requirement or as a resolution that the campaign makes");
				path = null;
			}
			String edit = text(item, "edit", itemLocation);
			ConflictResolution resolves = resolves(item, itemLocation, conflicts);
			boolean referencesConflict = item.has("conflict") || item.has("resolution");
			if ((resolves != null || !referencesConflict) && requirementIds.isPresent() && path != null &&
				edit != null)
			{
				edits.add(new BlockedEditFinding(requirementIds.get(), resolves, path, edit));
			}
		}
		return edits;
	}

	/**
	 * Reads the conflict resolution that a blocked edit is.
	 *
	 * @param item the blocked edit
	 * @param location the location of the blocked edit
	 * @param conflicts the conflicts that the output lists
	 * @return the resolution, or null if the edit resolves no conflict or the reference is invalid
	 */
	private ConflictResolution resolves(JsonNode item, String location, List<Conflict> conflicts)
	{
		JsonNode conflictNode = item.get("conflict");
		JsonNode resolutionNode = item.get("resolution");
		if (conflictNode == null && resolutionNode == null)
			return null;
		if (conflictNode == null)
		{
			problems.add(location + ".conflict: required with resolution");
			return null;
		}
		if (resolutionNode == null)
		{
			problems.add(location + ".resolution: required with conflict");
			return null;
		}
		Integer conflict = position(conflictNode, location + ".conflict", conflicts.size());
		// A resolution is checked against its conflict's list, which is unknown while the conflict is invalid
		int count = 0;
		if (conflict != null)
			count = conflicts.get(conflict - 1).resolutions().size();
		Integer resolution = position(resolutionNode, location + ".resolution", count);
		if (conflict == null || resolution == null)
			return null;
		return new ConflictResolution(conflict, resolution);
	}

	/**
	 * Reads a required path that an inventory records.
	 *
	 * @param object the object
	 * @param name the property name
	 * @param location the location of the object
	 * @return the path, or null if it is invalid
	 */
	private Path inventoryPath(JsonNode object, String name, String location)
	{
		String text = text(object, name, location);
		if (text == null)
			return null;
		String valueLocation = location + "." + name;
		Path path;
		try
		{
			path = Path.of(text);
		}
		catch (InvalidPathException _)
		{
			problems.add(valueLocation + ": is not a valid path");
			return null;
		}
		if (!path.equals(path.normalize()) || (!PortablePaths.isRooted(path) && path.getName(0).toString().equals("..")))
		{
			problems.add(valueLocation + ": must be normalized and must not start with `..`");
			return null;
		}
		return path;
	}

	/**
	 * Reads a 1-based position in a list.
	 *
	 * @param node the position, or null if missing
	 * @param location its JSON location
	 * @param count the number of items in the list
	 * @return the position, or null if invalid
	 */
	private Integer position(JsonNode node, String location, int count)
	{
		if (node == null)
		{
			problems.add(location + ": required property is missing");
			return null;
		}
		if (!node.isIntegralNumber())
		{
			problems.add(location + ": expected integer but found " + typeOf(node));
			return null;
		}
		if (!node.canConvertToInt() || node.asInt() < 1 || node.asInt() > count)
		{
			problems.add(location + ": must be between 1 and " + count);
			return null;
		}
		return node.asInt();
	}

	/**
	 * Reports each finding identifier that the contract does not contain.
	 *
	 * @param node the findings array, or null if the output omits it
	 * @param name the findings property name
	 * @param contract the proposed contract
	 */
	void checkRequirements(JsonNode node, String name, Contract contract)
	{
		if (node == null || !node.isArray())
			return;
		Set<String> known = contract.requirements().stream().map(Requirement::id).collect(Collectors.toSet());
		for (int i = 0; i < node.size(); ++i)
		{
			JsonNode ids = node.get(i).path("requirement_ids");
			if (!ids.isArray())
				continue;
			for (int j = 0; j < ids.size(); ++j)
			{
				JsonNode id = ids.get(j);
				if (id.isString() && !known.contains(id.asString()))
				{
					problems.add("$." + name + "[" + i + "].requirement_ids[" + j + "]: " + id.asString() +
						" is not a requirement of the proposal");
				}
			}
		}
	}

	/**
	 * Reads non-blank strings of a finding.
	 *
	 * @param node the value, or null if it is missing
	 * @param location the location of the value
	 * @param minimum the minimum number of strings
	 * @param distinct whether duplicate strings are rejected
	 * @param itemName the item name used to report a duplicate
	 * @return the strings, or empty if the value is invalid
	 */
	private Optional<List<String>> strings(JsonNode node, String location, int minimum, boolean distinct,
		String itemName)
	{
		if (!isArray(node, location))
			return Optional.empty();
		if (node.size() < minimum)
		{
			problems.add(location + ": must list at least " + minimum + " item(s) but lists " + node.size());
			return Optional.empty();
		}
		List<String> ids = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		boolean valid = true;
		for (int i = 0; i < node.size(); ++i)
		{
			String id = nonBlank(node.get(i), location + "[" + i + "]");
			if (id == null)
				valid = false;
			else if (distinct && !seen.add(id))
			{
				problems.add(location + "[" + i + "]: duplicate " + itemName + " " + id);
				valid = false;
			}
			else
				ids.add(id);
		}
		if (!valid)
			return Optional.empty();
		return Optional.of(ids);
	}

	/**
	 * Indicates whether the value is an array, and reports a missing value or another JSON type.
	 *
	 * @param node the value, or null if it is missing
	 * @param location the location of the value
	 * @return {@code true} if it is an array
	 */
	private boolean isArray(JsonNode node, String location)
	{
		if (node == null)
		{
			problems.add(location + ": required property is missing");
			return false;
		}
		if (!node.isArray())
		{
			problems.add(location + ": expected array but found " + typeOf(node));
			return false;
		}
		return true;
	}

	/**
	 * Indicates whether the value is an object, and reports another JSON type or unexpected properties.
	 *
	 * @param node the value
	 * @param location the location of the value
	 * @param allowed the names of the allowed properties
	 * @return {@code true} if it is an object, even if it has an unexpected property
	 */
	private boolean isObject(JsonNode node, String location, Set<String> allowed)
	{
		if (!node.isObject())
		{
			problems.add(location + ": expected object but found " + typeOf(node));
			return false;
		}
		for (String name : node.propertyNames())
		{
			if (!allowed.contains(name))
				problems.add(location + "." + name + ": unexpected property");
		}
		return true;
	}

	/**
	 * Reads a required non-blank string property.
	 *
	 * @param object the object
	 * @param name the property name
	 * @param location the location of the object
	 * @return the value, or null if it is invalid
	 */
	private String text(JsonNode object, String name, String location)
	{
		JsonNode value = object.get(name);
		String valueLocation = location + "." + name;
		if (value == null)
		{
			problems.add(valueLocation + ": required property is missing");
			return null;
		}
		return nonBlank(value, valueLocation);
	}

	/**
	 * Reads a non-blank string.
	 *
	 * @param value the value
	 * @param location the location of the value
	 * @return the string, or null if it is invalid
	 */
	private String nonBlank(JsonNode value, String location)
	{
		if (!value.isString())
		{
			problems.add(location + ": expected string but found " + typeOf(value));
			return null;
		}
		if (value.asString().isBlank())
		{
			problems.add(location + ": must not be blank");
			return null;
		}
		return value.asString();
	}

	/**
	 * Returns the JSON condition name for an unavailability outcome.
	 *
	 * @param outcome the outcome
	 * @return the lowercase name used by the contract author findings schema
	 */
	private static String conditionName(Outcome outcome)
	{
		return outcome.name().toLowerCase(Locale.ROOT);
	}

	/**
	 * Names the JSON type of a value.
	 *
	 * @param value the value
	 * @return the type name, such as {@code object}
	 */
	private static String typeOf(JsonNode value)
	{
		return value.getNodeType().name().toLowerCase(Locale.ROOT);
	}
}
