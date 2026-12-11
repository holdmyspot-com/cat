package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The model and reasoning-effort combinations used to measure a contract's pass rates. It records the combinations
 * available from the harness, their capability ranking, the choices selected by prompt files, the user's restriction,
 * the resulting pairs of prompt test and trial profile, called cells, and the prompt certification scope.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param inventory   the profile inventory and its source for the individual or first harness
 * @param ranking     the model families ranked by capability for the individual or first harness
 * @param bindings    the prompt files that bind a model or an effort for the individual or first harness
 * @param restriction the selected profile patterns for the individual or first harness, or empty
 * @param described   the prompt certification scope patterns for the individual or first harness, or empty
 * @param scope       the prompt certification scope, or null until the user chooses it at confirmation
 * @param cells       every cell, in harness order and then test order
 * @param dropped     the tests that have no cell because no model of their several profiles is ranked while another
 *                    test has a ranked cell, in test order
 * @param byHarness the assigned harness profile sets, or empty for an individual profile set
 */
public record TrialProfiles(ProfileCatalog inventory, CapabilityRanking ranking, List<ProfileBinding> bindings,
	List<TrialProfile> restriction, List<TrialProfile> described, PromptCertificationScope scope, List<Cell> cells,
	List<String> dropped, Map<Harness, TrialProfiles> byHarness)
{
	/**
	 * The identifier of a contract cell under a tool-output token limit: the contract cell's identifier, then
	 * {@code /tool-output-} and the token count.
	 */
	private static final Pattern LIMITED_CELL = Pattern.compile("(.+)/" + TrialProfile.TOOL_OUTPUT_LABEL +
		"([1-9][0-9]*)");

	/**
	 * Combines independently computed profile sets into the cells of one contract.
	 *
	 * @param harnesses a nonempty map of harnesses to their individual profile sets
	 * @return the combined profile sets; each cell names its harness and shared contracts qualify their addresses
	 * @throws NullPointerException     if the map or one of its keys or values is null
	 * @throws IllegalArgumentException if a profile set is itself combined, a cell is assigned to another harness,
	 *   or the profile sets use different prompt certification scopes
	 */
	public static TrialProfiles forHarnesses(Map<Harness, TrialProfiles> harnesses)
	{
		requireThat(harnesses, "harnesses").isNotEmpty();
		Map<Harness, TrialProfiles> assigned = new EnumMap<>(Harness.class);
		List<Cell> cells = new ArrayList<>();
		boolean shared = harnesses.size() > 1;
		for (Map.Entry<Harness, TrialProfiles> entry : new EnumMap<>(Map.copyOf(harnesses)).entrySet())
		{
			Harness harness = entry.getKey();
			TrialProfiles local = entry.getValue();
			if (!local.byHarness().isEmpty())
				throw new IllegalArgumentException("Expected an individual profile set for " + harness.commandName());
			List<Cell> localCells = local.cells().stream().map(cell -> assign(cell, harness, shared)).toList();
			assigned.put(harness, new TrialProfiles(local.inventory(), local.ranking(), local.bindings(),
				local.restriction(), local.described(), local.scope(), localCells, local.dropped()));
			cells.addAll(localCells);
		}
		TrialProfiles first = assigned.values().iterator().next();
		return new TrialProfiles(first.inventory(), first.ranking(), first.bindings(), first.restriction(),
			first.described(), first.scope(), cells, droppedByAll(assigned), assigned);
	}

	/**
	 * Returns the tests that every harness's profile set dropped, which are the tests without a cell in the combined
	 * contract.
	 *
	 * @param harnesses the assigned harness profile sets
	 * @return the identifiers, in the first harness's order
	 */
	private static List<String> droppedByAll(Map<Harness, TrialProfiles> harnesses)
	{
		List<String> dropped = new ArrayList<>(harnesses.values().iterator().next().dropped());
		for (TrialProfiles local : harnesses.values())
			dropped.retainAll(local.dropped());
		return dropped;
	}

	/**
	 * Creates the trial profiles.
	 *
	 * @param inventory   the inventory and its source for the individual or first harness
	 * @param ranking     the capability ranking for the individual or first harness
	 * @param bindings    the model and effort bindings for the individual or first harness
	 * @param restriction the patterns that the user restricted the profile set to, or empty
	 * @param described   the patterns of the profiles that the user described as the prompt certification scope, or empty
	 * @param scope       the prompt certification scope, or null until the user chooses it
	 * @param cells       every cell, in harness order and then test order
	 * @param dropped     the tests without a cell because no model of their profiles is ranked
	 * @param byHarness the assigned harness profile sets, or empty for an individual profile set
	 * @throws NullPointerException     if any of the arguments other than {@code scope} are null
	 * @throws IllegalArgumentException if {@code cells} is empty, a dropped test is listed twice or has a cell, two cells
	 *   share an identifier, two bindings name the same file, a restriction or described pattern binds nothing or
	 *   matches no inventory profile, the described patterns leave a test of several cells without a cell,
	 *   {@code scope} is {@link PromptCertificationScope#DESCRIBED} and no pattern is described, or a scope is chosen
	 *   while a test has several cells and none of their models is ranked by {@code ranking}
	 */
	public TrialProfiles
	{
		requireThat(inventory, "inventory").isNotNull();
		requireThat(ranking, "ranking").isNotNull();
		requireThat(bindings, "bindings").isNotNull();
		requireThat(restriction, "restriction").isNotNull();
		requireThat(described, "described").isNotNull();
		requireThat(cells, "cells").isNotEmpty();
		bindings = List.copyOf(bindings);
		restriction = List.copyOf(restriction);
		described = List.copyOf(described);
		cells = List.copyOf(cells);
		requireThat(dropped, "dropped").isNotNull();
		dropped = List.copyOf(dropped);
		if (dropped.size() != Set.copyOf(dropped).size())
			throw new IllegalArgumentException("A dropped test is listed twice: " + dropped);
		for (Cell cell : cells)
		{
			if (dropped.contains(cell.testId()))
			{
				throw new IllegalArgumentException("The dropped test '" + cell.testId() + "' has the cell '" +
					cell.id() + "'");
			}
		}
		byHarness = Map.copyOf(byHarness);
		if (!byHarness.isEmpty())
		{
			byHarness = Collections.unmodifiableMap(new EnumMap<>(byHarness));
			verifyCombined(scope, cells, dropped, byHarness);
		}
		else
			verifyLocal(inventory, ranking, bindings, restriction, described, scope, cells);
	}

	/**
	 * Creates one harness's profile set before assignment.
	 *
	 * @param inventory   the inventory and its source
	 * @param ranking     the model families ranked by capability
	 * @param bindings    the model and effort bindings of prompt files
	 * @param restriction the selection patterns, or empty
	 * @param described   the prompt certification scope patterns, or empty
	 * @param scope       the prompt certification scope, or null until confirmed
	 * @param cells       the individual profile set's cells
	 * @throws NullPointerException     if any required value is null
	 * @throws IllegalArgumentException if the canonical constructor rejects a value
	 */
	public TrialProfiles(ProfileCatalog inventory, CapabilityRanking ranking, List<ProfileBinding> bindings,
		List<TrialProfile> restriction, List<TrialProfile> described, PromptCertificationScope scope, List<Cell> cells)
	{
		this(inventory, ranking, bindings, restriction, described, scope, cells, List.of(), Map.of());
	}

	/**
	 * Creates one harness's profile set before assignment, with dropped tests.
	 *
	 * @param inventory   the inventory and its source
	 * @param ranking     the model families ranked by capability
	 * @param bindings    the model and effort bindings of prompt files
	 * @param restriction the selection patterns, or empty
	 * @param described   the prompt certification scope patterns, or empty
	 * @param scope       the prompt certification scope, or null until confirmed
	 * @param cells       the individual profile set's cells
	 * @param dropped     the tests without a cell because no model of their profiles is ranked
	 * @throws NullPointerException     if any required value is null
	 * @throws IllegalArgumentException if the canonical constructor rejects a value
	 */
	public TrialProfiles(ProfileCatalog inventory, CapabilityRanking ranking, List<ProfileBinding> bindings,
		List<TrialProfile> restriction, List<TrialProfile> described, PromptCertificationScope scope, List<Cell> cells,
		List<String> dropped)
	{
		this(inventory, ranking, bindings, restriction, described, scope, cells, dropped, Map.of());
	}

	/**
	 * Assigns an individual cell and checks the harness of a previously assigned cell.
	 *
	 * @param cell      the cell to assign
	 * @param harness the harness of the cell
	 * @param shared    whether the address includes a harness prefix
	 * @return the assigned cell
	 * @throws IllegalArgumentException if a recorded cell belongs to another harness or has an invalid prefix
	 */
	private static Cell assign(Cell cell, Harness harness, boolean shared)
	{
		String id = cell.id();
		String prefix = harness.commandName() + ":";
		if (shared && cell.harness().isEmpty())
			id = prefix + id;
		if (cell.harness().orElse(harness) != harness || shared && !id.startsWith(prefix))
			throw new IllegalArgumentException("The cell '" + id + "' is not qualified for " + harness.commandName());
		return new Cell(id, cell.testId(), cell.profile(), Optional.of(harness));
	}

	/**
	 * Checks that the combined cells and scope agree with the harness profile sets.
	 *
	 * @param scope       the shared prompt certification scope
	 * @param cells       the combined cells in harness order
	 * @param dropped     the combined dropped tests
	 * @param byHarness the harness profile sets in harness order
	 * @throws IllegalArgumentException if the profile sets do not account for each cell and agree on scope
	 */
	private static void verifyCombined(PromptCertificationScope scope, List<Cell> cells, List<String> dropped,
		Map<Harness, TrialProfiles> byHarness)
	{
		List<Cell> combined = new ArrayList<>();
		Set<String> addresses = new HashSet<>();
		for (Map.Entry<Harness, TrialProfiles> entry : byHarness.entrySet())
		{
			Harness harness = entry.getKey();
			TrialProfiles local = entry.getValue();
			if (local.scope() != scope || !local.byHarness().isEmpty())
				throw new IllegalArgumentException("The profile set for " + harness.commandName() +
					" must use the shared prompt certification scope");
			for (Cell cell : local.cells())
			{
				if (cell.harness().orElse(null) != harness || !addresses.add(cell.id()))
					throw new IllegalArgumentException("The cell '" + cell.id() + "' does not have one harness");
				combined.add(cell);
			}
		}
		if (!cells.equals(combined))
			throw new IllegalArgumentException("Combined cells differ from the harness profile sets");
		if (!dropped.equals(droppedByAll(byHarness)))
			throw new IllegalArgumentException("Combined dropped tests differ from the harness profile sets");
	}

	/**
	 * Checks profile selections within an individual harness's inventory.
	 *
	 * @param inventory   the inventory and its source
	 * @param ranking     the model families ranked by capability
	 * @param bindings    the model and effort bindings of prompt files
	 * @param restriction the selection patterns, or empty
	 * @param described   the prompt certification scope patterns, or empty
	 * @param scope       the prompt certification scope, or null until confirmed
	 * @param cells       the individual profile set's cells
	 * @throws IllegalArgumentException if the profiles cannot support the contract
	 */
	private static void verifyLocal(ProfileCatalog inventory, CapabilityRanking ranking, List<ProfileBinding> bindings,
		List<TrialProfile> restriction, List<TrialProfile> described, PromptCertificationScope scope, List<Cell> cells)
	{
		Set<String> files = new HashSet<>();
		for (ProfileBinding binding : bindings)
		{
			if (!files.add(binding.file()))
				throw new IllegalArgumentException("The file '" + binding.file() + "' is bound twice");
		}
		for (TrialProfile pattern : restriction)
			requireRestrictable(inventory, pattern);
		Set<String> ids = new HashSet<>();
		for (Cell cell : cells)
		{
			if (!ids.add(cell.id()))
				throw new IllegalArgumentException("The cell '" + cell.id() + "' is listed twice");
		}
		requireDescribable(inventory, described, cells);
		if (scope == PromptCertificationScope.DESCRIBED && described.isEmpty())
		{
			throw new IllegalArgumentException("The described prompt certification scope needs the cells that the user " +
				"described in revision feedback, and none are described");
		}
		Map<String, List<String>> unrankedTests = withoutRankedCell(cells, ranking);
		if (scope != null && !unrankedTests.isEmpty())
		{
			Map.Entry<String, List<String>> test = unrankedTests.entrySet().iterator().next();
			throw new IllegalArgumentException("The capability ranking (" + ranking.source() + ") does not rank the " +
				"family of any model that the test '" + test.getKey() + "' uses: " + String.join(", ", test.getValue()) +
				". Rank them in revision feedback before confirming.");
		}
	}

	/**
	 * Returns the tests that have several cells and no cell with a ranked model, so that no weakest cell exists.
	 *
	 * @param cells   the cells of an individual profile set
	 * @param ranking the capability ranking
	 * @return each such test's identifier and the models of its cells, in contract order
	 */
	private static Map<String, List<String>> withoutRankedCell(List<Cell> cells, CapabilityRanking ranking)
	{
		Map<String, List<String>> byTest = new LinkedHashMap<>();
		for (Cell cell : cells)
			byTest.computeIfAbsent(cell.testId(), _ -> new ArrayList<>()).add(cell.profile().model());
		Map<String, List<String>> unranked = new LinkedHashMap<>();
		for (Map.Entry<String, List<String>> entry : byTest.entrySet())
		{
			List<String> models = entry.getValue();
			if (models.size() > 1 && models.stream().noneMatch(ranking::isRanked))
				unranked.put(entry.getKey(), models.stream().distinct().toList());
		}
		return unranked;
	}

	/**
	 * Requires the described patterns to select inventory profiles and to leave every test of several cells with a
	 * cell.
	 *
	 * @param inventory the inventory
	 * @param described the described patterns, or empty
	 * @param cells every cell, grouped by test
	 * @throws IllegalArgumentException if a pattern binds nothing or matches no inventory profile, or the patterns
	 *   leave a test of several cells without a cell
	 */
	private static void requireDescribable(ProfileCatalog inventory, List<TrialProfile> described, List<Cell> cells)
	{
		if (described.isEmpty())
			return;
		for (TrialProfile pattern : described)
		{
			if (!pattern.isBound())
				throw new IllegalArgumentException("A described prompt certification cell must name a model, an effort or " +
					"both");
			if (inventory.isOutside(pattern))
			{
				throw new IllegalArgumentException("The described prompt certification cell " + pattern.label() + " matches " +
					"no profile in the inventory (" + inventory.source() + ")");
			}
		}
		Map<String, List<TrialProfile>> byTest = new LinkedHashMap<>();
		for (Cell cell : cells)
			byTest.computeIfAbsent(cell.testId(), _ -> new ArrayList<>()).add(cell.profile());
		for (Map.Entry<String, List<TrialProfile>> entry : byTest.entrySet())
		{
			List<TrialProfile> profiles = entry.getValue();
			if (profiles.size() > 1 && profiles.stream().noneMatch(profile -> isDescribed(profile, described)))
			{
				throw new IllegalArgumentException("The described prompt certification cells " + labels(described) +
					" leave the test '" + entry.getKey() + "' with no cell to certify. Its cells are " +
					labels(profiles));
			}
		}
	}

	/**
	 * Indicates whether a profile matches a described pattern.
	 *
	 * @param profile a profile
	 * @param described the described patterns
	 * @return {@code true} if a pattern matches the profile
	 */
	private static boolean isDescribed(TrialProfile profile, List<TrialProfile> described)
	{
		return described.stream().anyMatch(profile::matches);
	}

	/**
	 * Indicates whether the user described a cell's profile as part of the prompt certification scope.
	 *
	 * @param cell a cell
	 * @return {@code true} if a described pattern matches the cell's profile
	 * @throws NullPointerException if {@code cell} is null
	 */
	public boolean isDescribed(Cell cell)
	{
		requireThat(cell, "cell").isNotNull();
		if (!byHarness.isEmpty())
			return forHarness(cell.harness().orElseThrow()).isDescribed(cell);
		return isDescribed(cell.profile(), described);
	}

	/**
	 * Requires a restriction pattern to select part of the inventory.
	 *
	 * @param inventory the inventory
	 * @param pattern the pattern
	 * @throws IllegalArgumentException if {@code pattern} binds nothing or matches no inventory profile
	 */
	private static void requireRestrictable(ProfileCatalog inventory, TrialProfile pattern)
	{
		if (!pattern.isBound())
			throw new IllegalArgumentException("A profile restriction must name a model, an effort or both");
		if (inventory.isOutside(pattern))
		{
			throw new IllegalArgumentException("The profile restriction " + pattern.label() + " matches no " +
				"profile in the inventory (" + inventory.source() + ")");
		}
	}

	/**
	 * Describes the trial profiles for the user: the inventory and its source, the capability ranking and its source
	 * with a warning for any unranked models, the bindings, marking each value outside the inventory, the restriction,
	 * the described prompt certification cells and each test's cells.
	 *
	 * @return the lines of the description
	 */
	public List<String> describe()
	{
		if (byHarness.size() == 1)
			return byHarness.values().iterator().next().describe();
		if (!byHarness.isEmpty())
		{
			List<String> described = new ArrayList<>();
			for (Map.Entry<Harness, TrialProfiles> entry : byHarness.entrySet())
			{
				described.add("Evaluation harness: " + entry.getKey().commandName());
				described.addAll(entry.getValue().describe());
			}
			return described;
		}
		List<String> lines = new ArrayList<>();
		lines.add("Trial profile inventory (" + inventory.source() + "): " + labels(inventory.profiles()));
		lines.add(ranking.describe());
		lines.addAll(unrankedWarning());
		if (bindings.isEmpty())
			lines.add("Profile bindings: none");
		else
		{
			lines.add("Profile bindings:");
			for (ProfileBinding binding : bindings)
			{
				String outside = "";
				if (inventory.isOutside(binding.profile()))
					outside = " (outside the inventory, used as written)";
				lines.add("  - " + binding.file() + " binds " + binding.profile().label() + outside);
			}
		}
		if (!restriction.isEmpty())
			lines.add("Profile restriction: " + labels(restriction));
		if (!described.isEmpty())
			lines.add("Described prompt certification cells: " + labels(described));
		lines.add("Cells:");
		Map<String, List<TrialProfile>> byTest = new LinkedHashMap<>();
		for (Cell cell : cells)
			byTest.computeIfAbsent(cell.testId(), _ -> new ArrayList<>()).add(cell.profile());
		Map<List<TrialProfile>, List<String>> byProfiles = new LinkedHashMap<>();
		for (Map.Entry<String, List<TrialProfile>> entry : byTest.entrySet())
			byProfiles.computeIfAbsent(entry.getValue(), _ -> new ArrayList<>()).add(entry.getKey());
		String prefix = addressPrefix();
		for (Map.Entry<List<TrialProfile>, List<String>> entry : byProfiles.entrySet())
			lines.add("  - " + describeGroup(entry.getValue(), entry.getKey(), prefix));
		return lines;
	}

	/**
	 * Finds the common harness prefix for the displayed addresses of an individual profile set.
	 *
	 * @return the harness prefix, or empty for unqualified addresses
	 */
	private String addressPrefix()
	{
		Cell first = cells.getFirst();
		if (first.harness().isEmpty())
			return "";
		String prefix = first.harness().orElseThrow().commandName() + ":";
		if (first.id().startsWith(prefix))
			return prefix;
		return "";
	}

	/**
	 * Describes the prompt tests that share a profile set: how many cells each has, how the cells are named and the
	 * profiles.
	 *
	 * @param testIds  the identifiers of the tests
	 * @param profiles the profiles of each test's cells
	 * @param prefix   the harness prefix of the cell addresses, or empty
	 * @return the description
	 */
	private static String describeGroup(List<String> testIds, List<TrialProfile> profiles, String prefix)
	{
		String tests;
		String each;
		if (testIds.size() == 1)
		{
			tests = "test ";
			each = "";
		}
		else
		{
			tests = "tests ";
			each = " each";
		}
		String count;
		String naming;
		if (profiles.size() == 1)
		{
			count = "1 cell";
			naming = "named by the test";
			if (!prefix.isEmpty())
				naming = "named `" + prefix + "<test>`";
		}
		else
		{
			count = profiles.size() + " cells";
			naming = "named `" + prefix + "<test>@<profile>`";
		}
		return tests + String.join(", ", testIds) + " (" + count + each + ", " + naming + "): " +
			labels(profiles);
	}

	/**
	 * Returns the labels of profiles.
	 *
	 * @param profiles the profiles
	 * @return the labels, separated by commas
	 */
	private static String labels(List<TrialProfile> profiles)
	{
		return String.join(", ", profiles.stream().map(TrialProfile::label).toList());
	}

	/**
	 * Computes each prompt test's profile set and the resulting cells.
	 * <p>
	 * A test's profile set comes from the files that supply the requirements that the proposal maps to its assertions.
	 * When every such file binds the same complete profile, the test has one cell under that profile. Otherwise it has
	 * one cell for each inventory profile that matches every dimension that the files all bind to the same value; if no
	 * inventory profile matches, the bound values are used as written. The user's restriction then narrows each set.
	 *
	 * @param inventory the harness's profile inventory
	 * @param ranking the model families ranked by advertised capability
	 * @param bindings every prompt file that binds a model or an effort
	 * @param restriction the patterns that the user restricted the profile set to, or empty
	 * @param described the patterns of the profiles that the user described as the prompt certification scope, or empty
	 * @param requirements every requirement of the contract
	 * @param tests every prompt test of the contract
	 * @return the trial profiles, without a prompt certification scope
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IllegalArgumentException if a restriction pattern binds nothing or matches no inventory profile, the
	 *   restriction leaves a test without a profile, a test's prompt files bind a profile that no inventory profile
	 *   matches and leave a dimension open, or a test names a requirement that {@code requirements} does not list
	 */
	public static TrialProfiles compute(ProfileCatalog inventory, CapabilityRanking ranking,
		List<ProfileBinding> bindings, List<TrialProfile> restriction, List<TrialProfile> described,
		List<Requirement> requirements, List<PromptTest> tests)
	{
		requireThat(inventory, "inventory").isNotNull();
		requireThat(ranking, "ranking").isNotNull();
		requireThat(described, "described").isNotNull();
		requireThat(bindings, "bindings").isNotNull();
		requireThat(restriction, "restriction").isNotNull();
		requireThat(requirements, "requirements").isNotNull();
		requireThat(tests, "tests").isNotNull();
		for (TrialProfile pattern : restriction)
			requireRestrictable(inventory, pattern);
		Map<String, String> sources = new HashMap<>();
		for (Requirement requirement : requirements)
			sources.put(requirement.id(), requirement.source());
		Map<String, TrialProfile> bound = new HashMap<>();
		for (ProfileBinding binding : bindings)
			bound.put(binding.file(), binding.profile());

		Map<String, List<TrialProfile>> sets = new LinkedHashMap<>();
		for (PromptTest test : tests)
		{
			Set<String> files = new LinkedHashSet<>();
			for (String requirementId : test.requirementIds())
			{
				String source = sources.get(requirementId);
				if (source == null)
				{
					throw new IllegalArgumentException("The test '" + test.id() + "' checks the requirement '" +
						requirementId + "', which the contract does not list");
				}
				files.add(source);
			}
			List<TrialProfile> available = profileSet(test.id(), inventory, files, bound);
			List<TrialProfile> set = restrict(available, restriction);
			if (set.isEmpty())
			{
				throw new IllegalArgumentException("The profile restriction leaves the test '" + test.id() +
					"' with no trial profile. Its profile set is " +
					available.stream().map(TrialProfile::label).toList());
			}
			sets.put(test.id(), set);
		}
		boolean someTestHasRankedCell = sets.values().stream().
			anyMatch(set -> set.size() == 1 || set.stream().anyMatch(profile -> ranking.isRanked(profile.model())));
		List<Cell> cells = new ArrayList<>();
		List<String> dropped = new ArrayList<>();
		for (Map.Entry<String, List<TrialProfile>> entry : sets.entrySet())
		{
			String testId = entry.getKey();
			List<TrialProfile> set = rankedOnly(entry.getValue(), ranking, someTestHasRankedCell);
			if (set.isEmpty())
				dropped.add(testId);
			else if (set.size() == 1)
				cells.add(new Cell(testId, testId, set.getFirst()));
			else
			{
				for (TrialProfile profile : set)
					cells.add(new Cell(testId + "@" + profile.label(), testId, profile));
			}
		}
		return new TrialProfiles(inventory, ranking, bindings, restriction, described, null, cells, dropped);
	}

	/**
	 * Leaves the profiles of unranked models out of a test's profile set, because no ranking orders them against the
	 * others, and drops a test whose profiles are all unranked while another test still has a ranked cell.
	 *
	 * @param set                    the test's profile set
	 * @param ranking                the capability ranking
	 * @param someTestHasRankedCell  whether some test has one profile or a profile whose model the ranking lists
	 * @return the profiles whose models the ranking lists; {@code set} if it has one profile, which needs no ranking;
	 *   empty if none of several profiles is ranked and another test has a ranked cell; otherwise {@code set}, so that
	 *   the proposal can name the tests that confirmation is refused for
	 */
	private static List<TrialProfile> rankedOnly(List<TrialProfile> set, CapabilityRanking ranking,
		boolean someTestHasRankedCell)
	{
		if (set.size() < 2)
			return set;
		List<TrialProfile> ranked = set.stream().filter(profile -> ranking.isRanked(profile.model())).toList();
		if (!ranked.isEmpty())
			return ranked;
		if (someTestHasRankedCell)
			return List.of();
		return set;
	}

	/**
	 * Returns the profile set of the files that supply a test's requirements, before any restriction.
	 *
	 * @param testId the test's identifier
	 * @param inventory the harness's profile inventory
	 * @param files the files
	 * @param bound the profile that each binding file binds
	 * @return the matching profiles in inventory order, or the files' shared selections when no inventory profile
	 *   matches and they name both a model and an effort
	 * @throws IllegalArgumentException if no inventory profile matches the files' shared selections and they leave a
	 *   dimension open, so that no profile that names both dimensions can be derived
	 */
	private static List<TrialProfile> profileSet(String testId, ProfileCatalog inventory, Set<String> files,
		Map<String, TrialProfile> bound)
	{
		TrialProfile fixed = new TrialProfile(common(files, bound, TrialProfile::model),
			common(files, bound, TrialProfile::effort));
		if (fixed.isComplete())
			return List.of(fixed);
		List<TrialProfile> matching = inventory.profiles().stream().filter(profile -> profile.matches(fixed)).
			toList();
		if (matching.isEmpty())
		{
			String open;
			if (fixed.model().isEmpty())
				open = "model";
			else
				open = "effort";
			throw new IllegalArgumentException("The prompt files of the test '" + testId + "' bind " + fixed.label() +
				", which no inventory profile matches, and leave its " + open + " open. A trial profile names both a " +
				"model and an effort: bind the " + open + " as well.");
		}
		return matching;
	}

	/**
	 * Returns the value that every file binds one dimension to.
	 *
	 * @param files the files
	 * @param bound the profile that each binding file binds
	 * @param dimension returns one dimension of a profile
	 * @return the common value, or empty if there are no files, a file leaves the dimension open or two files bind
	 *   different values
	 */
	private static String common(Set<String> files, Map<String, TrialProfile> bound,
		Function<TrialProfile, String> dimension)
	{
		String common = null;
		for (String file : files)
		{
			String value = dimension.apply(bound.getOrDefault(file, TrialProfile.UNBOUND));
			if (value.isEmpty() || (common != null && !common.equals(value)))
				return "";
			common = value;
		}
		if (common == null)
			return "";
		return common;
	}

	/**
	 * Narrows a profile set to the profiles that match a restriction.
	 *
	 * @param set the profile set
	 * @param restriction the restriction patterns, or empty for no restriction
	 * @return {@code set} when unrestricted, otherwise its profiles that match a pattern
	 */
	private static List<TrialProfile> restrict(List<TrialProfile> set, List<TrialProfile> restriction)
	{
		if (restriction.isEmpty())
			return set;
		return set.stream().filter(profile -> restriction.stream().anyMatch(profile::matches)).toList();
	}

	/**
	 * Returns the warning lines for the inventory models whose family the capability ranking does not list.
	 *
	 * @return one line for each unranked family that names its inventory models, then a line that states what CAT does
	 *   without them; empty if every family is ranked
	 */
	private List<String> unrankedWarning()
	{
		List<String> unranked = unranked();
		if (unranked.isEmpty())
			return List.of();
		Map<String, List<String>> families = new LinkedHashMap<>();
		for (String model : unranked)
			families.computeIfAbsent(CapabilityRanking.family(model), _ -> new ArrayList<>()).add("`" + model + "`");
		List<String> lines = new ArrayList<>();
		for (Map.Entry<String, List<String>> family : families.entrySet())
		{
			lines.add("Warning: the capability ranking (" + ranking.source() + ") does not rank the family `" +
				family.getKey() + "`, whose inventory models are " + String.join(", ", family.getValue()) + ".");
		}
		List<String> tests = testsWithoutRankedCell();
		if (tests.isEmpty())
		{
			Map<String, List<String>> kept = oneProfileUnranked();
			if (!kept.isEmpty())
			{
				List<String> models = kept.values().stream().flatMap(List::stream).distinct().
					map(model -> "`" + model + "`").toList();
				lines.add("CAT keeps the unranked " + modelNoun(models.size()) + String.join(", ", models) + " as cells " +
					"of " + testList(List.copyOf(kept.keySet())) + ", because each of those tests has only one profile " +
					"and its weakest cell needs no ranking. Those cells stay in the prompt certification scopes, the claim and " +
					"the minimum session count.");
			}
			lines.add("In a test with several profiles, CAT leaves unranked models out of the cells, the " +
				"prompt certification scopes, the claim and the minimum session count. To include them, rank their families " +
				"in revision feedback.");
		}
		else
		{
			lines.add("CAT cannot find the weakest cell of " + testList(tests) + ", whose models are all unranked, " +
				"and no test has a ranked cell, so confirmation is refused until revision feedback ranks their " +
				"families.");
		}
		return lines;
	}

	/**
	 * Returns the unranked models of the tests that have exactly one cell.
	 *
	 * @return the models of each such test, by test identifier, in contract order
	 */
	private Map<String, List<String>> oneProfileUnranked()
	{
		Map<String, List<Cell>> byTest = new LinkedHashMap<>();
		for (Cell cell : cells)
			byTest.computeIfAbsent(cell.testId(), _ -> new ArrayList<>()).add(cell);
		Map<String, List<String>> kept = new LinkedHashMap<>();
		for (Map.Entry<String, List<Cell>> entry : byTest.entrySet())
		{
			if (entry.getValue().size() == 1)
			{
				String model = entry.getValue().getFirst().profile().model();
				if (!ranking.isRanked(model))
					kept.put(entry.getKey(), List.of(model));
			}
		}
		return kept;
	}

	/**
	 * Returns the noun for models.
	 *
	 * @param count the number of models
	 * @return {@code "model "} or {@code "models "}
	 */
	private static String modelNoun(int count)
	{
		if (count == 1)
			return "model ";
		return "models ";
	}

	/**
	 * Names tests for the user.
	 *
	 * @param tests the identifiers of the tests
	 * @return the text, such as {@code test `a`} or {@code tests `a`, `b`}
	 */
	public static String testList(List<String> tests)
	{
		String noun = "test ";
		if (tests.size() > 1)
			noun = "tests ";
		return noun + String.join(", ", tests.stream().map(test -> "`" + test + "`").toList());
	}

	/**
	 * Returns the inventory models whose family the capability ranking does not list.
	 *
	 * @return the models, each once, in inventory order
	 */
	public List<String> unranked()
	{
		if (!byHarness.isEmpty())
			return byHarness.values().stream().flatMap(local -> local.unranked().stream()).distinct().toList();
		return ranking.unranked(inventory);
	}

	/**
	 * Returns the tests that have several cells and no cell with a ranked model. Such a test has no weakest cell, so no
	 * prompt certification scope can be chosen while one exists.
	 *
	 * @return the identifiers of the tests, each once, in contract order
	 */
	public List<String> testsWithoutRankedCell()
	{
		if (!byHarness.isEmpty())
		{
			return byHarness.values().stream().flatMap(local -> local.testsWithoutRankedCell().stream()).distinct().
				toList();
		}
		return List.copyOf(withoutRankedCell(cells, ranking).keySet());
	}

	/**
	 * Returns these trial profiles with a prompt certification scope.
	 *
	 * @param scope the prompt certification scope
	 * @return the trial profiles; the described patterns are kept only for {@link PromptCertificationScope#DESCRIBED}
	 * @throws NullPointerException if {@code scope} is null
	 * @throws IllegalArgumentException if {@code scope} is {@link PromptCertificationScope#DESCRIBED} and the user
	 *   described no profile, or a test has several cells and none of their models is ranked by the
	 *   capability ranking
	 */
	public TrialProfiles withScope(PromptCertificationScope scope)
	{
		requireThat(scope, "scope").isNotNull();
		if (!byHarness.isEmpty())
		{
			Map<Harness, TrialProfiles> scoped = new EnumMap<>(Harness.class);
			byHarness.forEach((harness, local) -> scoped.put(harness, local.withScope(scope)));
			return forHarnesses(scoped);
		}
		List<TrialProfile> kept = described;
		if (scope != PromptCertificationScope.DESCRIBED)
			kept = List.of();
		return new TrialProfiles(inventory, ranking, bindings, restriction, kept, scope, cells, dropped);
	}

	/**
	 * Looks up a harness's inventory, ranking and cells within these profiles.
	 *
	 * @param harness the requested harness
	 * @return the harness's profile set, or this set if assignment has not happened yet
	 * @throws NullPointerException     if {@code harness} is null
	 * @throws IllegalArgumentException if assigned profiles do not contain the requested harness
	 */
	public TrialProfiles forHarness(Harness harness)
	{
		requireThat(harness, "harness").isNotNull();
		if (byHarness.isEmpty() && cells.getFirst().harness().orElse(harness) == harness)
			return this;
		TrialProfiles local = byHarness.get(harness);
		if (local == null)
			throw new IllegalArgumentException("No profile set for evaluation harness " + harness.commandName());
		return local;
	}

	/**
	 * Returns a prompt test's cells.
	 *
	 * @param testId the test
	 * @return the cells, in contract order; empty if the test has none
	 * @throws NullPointerException if {@code testId} is null
	 */
	public List<Cell> cellsOf(String testId)
	{
		requireThat(testId, "testId").isNotNull();
		return cells.stream().filter(cell -> cell.testId().equals(testId)).toList();
	}

	/**
	 * Finds a cell: a contract cell with the identifier, or else, for an identifier that ends with
	 * {@code /tool-output-} and a positive token count, that contract cell under the tool-output token limit.
	 *
	 * @param id a cell identifier
	 * @return the cell, or empty if there is none
	 * @throws NullPointerException if {@code id} is null
	 */
	public Optional<Cell> findCell(String id)
	{
		requireThat(id, "id").isNotNull();
		Optional<Cell> contractCell = findContractCell(id);
		if (contractCell.isPresent())
			return contractCell;
		Matcher limited = LIMITED_CELL.matcher(id);
		if (!limited.matches())
			return Optional.empty();
		int tokens;
		try
		{
			tokens = Integer.parseInt(limited.group(2));
		}
		catch (NumberFormatException _)
		{
			// The token count exceeds the largest limit
			return Optional.empty();
		}
		return findContractCell(limited.group(1)).map(cell -> cell.withToolOutputTokenLimit(tokens));
	}

	/**
	 * Finds a cell of the contract.
	 *
	 * @param id a cell identifier
	 * @return the cell, or empty if the contract has none with that identifier
	 */
	private Optional<Cell> findContractCell(String id)
	{
		return cells.stream().filter(cell -> cell.id().equals(id)).findFirst();
	}
}
