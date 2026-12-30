package com.holdmyspot.cat.common.optimizer.contract;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.PortablePaths;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Where a campaign's prompt tests are written as regression scenarios: each prompt test's directory, which holds its
 * {@value PromptTestFiles#SCENARIO} and {@value ValuesFile#NAME}, relative to the project.
 */
public final class PromptTestLocations
{
	/**
	 * The directory of the project's rules.
	 */
	private static final Path RULES = Path.of(".cat/rules");
	/**
	 * The directory of the project's regression scenarios.
	 */
	private static final Path TESTS = Path.of(".cat/tests");
	/**
	 * The file name suffix of guidance that maps to a scenario directory.
	 */
	private static final String MARKDOWN = ".md";
	/**
	 * The name of a target's prompt certification history file in its scenario directory.
	 */
	private static final String PROMPT_CERTIFICATION_HISTORY = "prompt-certifications.json";
	/**
	 * The name that earlier versions of CAT gave the history file. A delivery reads the history from it when the file
	 * named {@value #PROMPT_CERTIFICATION_HISTORY} does not exist, and writes the history to the latter.
	 */
	private static final String EARLIER_HISTORY = "certifications.json";

	/**
	 * Prevents construction.
	 */
	private PromptTestLocations()
	{
	}

	/**
	 * Where a prompt test lies.
	 *
	 * @param directory the prompt test's directory, relative to the project
	 * @param created   {@code true} if delivery creates the directory, or {@code false} if it edits the regression
	 *                  scenario that the prompt test was derived from
	 */
	public record Location(Path directory, boolean created)
	{
		/**
		 * Creates a location.
		 *
		 * @param directory the prompt test's directory, relative to the project
		 * @param created   {@code true} if delivery creates the directory, or {@code false} if it edits the regression
		 *                  scenario that the prompt test was derived from
		 * @throws NullPointerException     if {@code directory} is null
		 * @throws IllegalArgumentException if {@code directory} is absolute
		 */
		public Location
		{
			requireThat(PortablePaths.isRooted(directory), "isRooted(directory)").isFalse();
		}
	}

	/**
	 * Returns the directory in which the regression scenarios of a guidance file are read. A rule
	 * {@code .cat/rules/<path>.md} maps to {@code .cat/tests/<path>}, guidance packaged as a module resource
	 * {@code <module>/src/main/resources/<top>/<path>.md} maps to {@code <module>/src/test/resources/<path>}, and other
	 * guidance {@code <path>.md} maps to {@code .cat/tests/<path>}. A target that does not end in {@code .md} keeps its
	 * whole name, and its scenarios are not read back as regression scenarios.
	 *
	 * @param target the guidance file, relative to the project
	 * @return the scenario directory, relative to the project
	 * @throws NullPointerException     if {@code target} is null
	 * @throws IllegalArgumentException if {@code target} is absolute
	 */
	public static Path scenarioDirectory(Path target)
	{
		requireThat(PortablePaths.isRooted(target), "isRooted(target)").isFalse();
		Path normalized = target.normalize();
		if (normalized.startsWith(RULES) && normalized.getNameCount() > RULES.getNameCount())
			return TESTS.resolve(withoutSuffix(RULES.relativize(normalized)));

		int count = normalized.getNameCount();
		// <module>/src/main/resources/<top>/<path>.md, where <module> may be empty
		for (int i = 0; i + 4 < count; ++i)
		{
			if (normalized.getName(i).toString().equals("src") && normalized.getName(i + 1).toString().equals("main") &&
				normalized.getName(i + 2).toString().equals("resources"))
			{
				Path testResources = Path.of("src", "test", "resources");
				if (i > 0)
					testResources = normalized.subpath(0, i).resolve(testResources);
				return testResources.resolve(withoutSuffix(normalized.subpath(i + 4, count)));
			}
		}
		return TESTS.resolve(withoutSuffix(normalized));
	}

	/**
	 * Returns where a target keeps its prompt certification history: the file {@value #PROMPT_CERTIFICATION_HISTORY} in
	 * the target's scenario directory, beside its prompt test configuration.
	 *
	 * @param target the guidance file, relative to the project
	 * @return the history file, relative to the project
	 * @throws NullPointerException     if {@code target} is null
	 * @throws IllegalArgumentException if {@code target} is absolute
	 */
	public static Path promptCertificationHistory(Path target)
	{
		return scenarioDirectory(target).resolve(PROMPT_CERTIFICATION_HISTORY);
	}

	/**
	 * Returns where earlier versions of CAT kept a target's prompt certification history: the file
	 * {@value #EARLIER_HISTORY} in the target's scenario directory. A history that lies there is read when the file at
	 * {@link #promptCertificationHistory(Path)} does not exist, and is never written.
	 *
	 * @param target the guidance file, relative to the project
	 * @return the earlier history file, relative to the project
	 * @throws NullPointerException     if {@code target} is null
	 * @throws IllegalArgumentException if {@code target} is absolute
	 */
	public static Path earlierPromptCertificationHistory(Path target)
	{
		return scenarioDirectory(target).resolve(EARLIER_HISTORY);
	}

	/**
	 * Returns the test root that holds a prompt test directory: the {@code .cat/tests} directory or a module's
	 * {@code src/test/resources} directory that the path lies in.
	 *
	 * @param normalized a normalized prompt test directory, relative to the project
	 * @return the test root, relative to the project, or an empty value if no test root holds the directory
	 * @throws NullPointerException     if {@code normalized} is null
	 * @throws IllegalArgumentException if {@code normalized} is absolute
	 */
	public static Optional<Path> rootOf(Path normalized)
	{
		requireThat(PortablePaths.isRooted(normalized), "isRooted(normalized)").isFalse();
		if (normalized.startsWith(TESTS))
			return Optional.of(TESTS);
		int count = normalized.getNameCount();
		// <module>/src/test/resources/<path>, where <module> may be empty
		for (int i = 0; i + 2 < count; ++i)
		{
			if (normalized.getName(i).toString().equals("src") && normalized.getName(i + 1).toString().equals("test") &&
				normalized.getName(i + 2).toString().equals("resources"))
			{
				return Optional.of(normalized.subpath(0, i + 3));
			}
		}
		return Optional.empty();
	}

	/**
	 * Removes the Markdown suffix from a path.
	 *
	 * @param path a path
	 * @return {@code path} without a trailing {@code .md}
	 */
	private static Path withoutSuffix(Path path)
	{
		String text = path.toString();
		if (text.endsWith(MARKDOWN))
			return Path.of(text.substring(0, text.length() - MARKDOWN.length()));
		return path;
	}

	/**
	 * Returns the location of each prompt test of a contract. A prompt test that alone cites exactly one
	 * {@value PromptTestFiles#SCENARIO} directly inside a case directory of the target's scenario directory is edited
	 * there. Every other prompt test is created in the target's scenario directory under its identifier.
	 *
	 * @param contract the contract
	 * @param target   the campaign target, relative to the project
	 * @return each prompt test's identifier and location, in contract order
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code target} is absolute
	 */
	public static Map<String, Location> of(Contract contract, Path target)
	{
		requireThat(contract, "contract").isNotNull();
		return of(contract.tests(), target);
	}

	/**
	 * Returns the project location of each available test.
	 *
	 * @param tests the prompt tests
	 * @param target the campaign target, relative to the project
	 * @return each test's location, by identifier
	 */
	private static Map<String, Location> of(List<PromptTest> tests, Path target)
	{
		Path scenarioDirectory = scenarioDirectory(target);
		Map<String, Integer> citers = new HashMap<>();
		for (PromptTest test : tests)
		{
			for (String citation : test.regressionScenarios())
				citers.merge(citation, 1, Integer::sum);
		}

		Map<String, Location> locations = new LinkedHashMap<>();
		for (PromptTest test : tests)
		{
			Location location = new Location(scenarioDirectory.resolve(test.id()), true);
			if (test.regressionScenarios().size() == 1)
			{
				String citation = test.regressionScenarios().getFirst();
				Path scenario = Path.of(citation);
				if (!PortablePaths.isRooted(scenario) && citers.get(citation) == 1 &&
					scenario.getFileName().toString().equals(PromptTestFiles.SCENARIO) &&
					scenario.getParent() != null && scenarioDirectory.equals(scenario.getParent().getParent()))
				{
					location = new Location(scenario.getParent(), false);
				}
			}
			locations.put(test.id(), location);
		}
		return locations;
	}

	/**
	 * Returns the paths that staging leaves out of a candidate so that a trial cannot read the prompt tests: the
	 * directory of each prompt test and each regression scenario that a prompt test cites inside the project, which is
	 * the directory of a {@value PromptTestFiles#SCENARIO} or the file of a scenario in an earlier format, each file or
	 * directory inside a test root that a symbolic link in a cited prompt test's {@value PromptTestFiles#WORKSPACE}
	 * reaches, each recorded file that a prompt test's workspace file was copied from outside its directory, the target's
	 * prompt test configuration, which names the trial plugins, and the target's prompt certification history, which
	 * holds the results of earlier prompt certifications.
	 *
	 * @param contract the contract
	 * @param target   the campaign target, relative to the project
	 * @param project  the project directory, which the cited prompt tests are read from
	 * @return the excluded paths, relative to the project
	 * @throws NullPointerException     if any of the arguments are null
	 * @throws IllegalArgumentException if {@code target} is absolute
	 * @throws IOException              if a cited prompt test cannot be read, or its workspace exceeds a limit on its
	 *                                  size or shape, so that not all paths to leave out are known
	 */
	public static Set<Path> excluded(Contract contract, Path target, Path project) throws IOException
	{
		requireThat(contract, "contract").isNotNull();
		return excludedForTests(contract.tests(), target, project);
	}

	/**
	 * Returns the staging exclusions derived from the available prompt tests.
	 *
	 * @param tests the prompt tests
	 * @param target the campaign target, relative to the project
	 * @param project the project directory, which holds cited prompt tests
	 * @return the excluded paths, relative to the project
	 * @throws NullPointerException if any argument or test is null
	 * @throws IllegalArgumentException if the target is absolute
	 * @throws IOException if a cited prompt test cannot be read, or its workspace exceeds a limit on its size or shape
	 */
	public static Set<Path> excludedForTests(List<PromptTest> tests, Path target, Path project) throws IOException
	{
		try
		{
			// Each cited prompt test is a committed one that has the limits to itself
			return excluded(tests, target, project, WorkspaceReadBudget::new);
		}
		catch (WorkspaceLimitException e)
		{
			throw new IOException(e.getMessage(), e);
		}
	}

	/**
	 * Returns what {@link #excludedForTests(List, Path, Path)} returns, reading all cited prompt tests within the room
	 * that is left for reading workspaces, which other reads may share.
	 *
	 * @param tests   the prompt tests
	 * @param target  the campaign target, relative to the project
	 * @param project the project directory, which holds cited prompt tests
	 * @param budget  the room that is left, which the cited prompt tests' workspaces reduce
	 * @return the excluded paths, relative to the project
	 * @throws NullPointerException     if any argument or test is null
	 * @throws IllegalArgumentException if {@code target} is absolute
	 * @throws IOException              if a cited prompt test cannot be read
	 * @throws WorkspaceLimitException  if a cited prompt test's workspace exceeds the budget, or has a path that is too
	 *                                  long, directories that nest too deeply, or a link that takes too many links to
	 *                                  resolve or whose target has too many names
	 */
	public static Set<Path> excludedForTests(List<PromptTest> tests, Path target, Path project,
		WorkspaceReadBudget budget) throws IOException, WorkspaceLimitException
	{
		requireThat(budget, "budget").isNotNull();
		return excluded(tests, target, project, () -> budget);
	}

	/**
	 * Returns the staging exclusions, reading each cited prompt test within the budget that {@code budgets} supplies.
	 *
	 * @param tests   the prompt tests
	 * @param target  the campaign target, relative to the project
	 * @param project the project directory
	 * @param budgets supplies the budget of each cited prompt test
	 * @return the excluded paths, relative to the project
	 * @throws IOException             if a cited prompt test cannot be read
	 * @throws WorkspaceLimitException if a cited prompt test's workspace exceeds a limit
	 */
	private static Set<Path> excluded(List<PromptTest> tests, Path target, Path project,
		Supplier<WorkspaceReadBudget> budgets) throws IOException, WorkspaceLimitException
	{
		requireThat(tests, "tests").isNotNull();
		requireThat(project, "project").isNotNull();
		Set<Path> excluded = new LinkedHashSet<>();
		for (Location location : of(tests, target).values())
			excluded.add(location.directory());
		excluded.add(PromptConfiguration.location(target));
		excluded.add(promptCertificationHistory(target));
		excluded.add(earlierPromptCertificationHistory(target));
		// Tests that cite one prompt test share one read of it, so that its workspace counts once toward the budget
		Set<Path> readDirectories = new HashSet<>();
		for (PromptTest test : tests)
		{
			for (WorkspaceFile workspaceFile : test.workspaceFiles())
			{
				if (!workspaceFile.source().isEmpty() && !PortablePaths.isRooted(Path.of(workspaceFile.source())))
					excluded.add(Path.of(workspaceFile.source()).normalize());
			}
			for (String citation : test.regressionScenarios())
			{
				Path scenario = Path.of(citation).normalize();
				if (PortablePaths.isRooted(scenario))
					continue;
				if (scenario.getFileName().toString().equals(PromptTestFiles.SCENARIO) && scenario.getParent() != null)
				{
					excluded.add(scenario.getParent());
					if (readDirectories.add(scenario.getParent()))
						excluded.addAll(linkedTargets(project, scenario.getParent(), budgets.get()));
				}
				else
					excluded.add(scenario);
			}
		}
		return excluded;
	}

	/**
	 * Returns the files and directories inside a test root that the links of a prompt test of the project reach.
	 *
	 * @param project   the project directory
	 * @param directory the prompt test directory, normalized and relative to the project
	 * @param budget    the room that is left for reading workspaces
	 * @return the targets, relative to the project, or an empty set if a link is refused, which reading the prompt test
	 *   reports
	 * @throws IOException             if a file cannot be read
	 * @throws WorkspaceLimitException if the workspace exceeds a limit, so that not all targets are known
	 */
	private static Set<Path> linkedTargets(Path project, Path directory, WorkspaceReadBudget budget)
		throws IOException, WorkspaceLimitException
	{
		try
		{
			return PromptTestFiles.linkedTargets(project, project, directory, budget);
		}
		catch (WorkspaceLimitException e)
		{
			throw e;
		}
		catch (ScenarioFormatException _)
		{
			return Set.of();
		}
	}
}
