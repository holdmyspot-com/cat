package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.testng.annotations.Test;

/**
 * Tests that the description of each of CAT's agents, which a harness shows in its agent list to a session choosing an
 * agent to delegate to, says what the agent does.
 */
public final class AgentDescriptionsTest
{
	/**
	 * The {@code description} entry of a Claude Code agent's frontmatter or of a Codex agent's TOML file.
	 */
	private static final Pattern DESCRIPTION = Pattern.compile("(?m)^description\\s*[:=]\\s*\"([^\"]*)\"\\s*$");
	/**
	 * The name of the agent family that the requirements agents replaced.
	 */
	private static final String REMOVED_FAMILY = "feasi" + "bility";
	/**
	 * The optimizer roles that have one agent each, with no tier suffix.
	 */
	private static final List<String> ROLES_WITHOUT_TIERS = List.of("prompt-approach-ranker", "contract-author",
		"prompt-author", "evaluator-refusal-analyst");
	/**
	 * The families of the optimizer's role agents, which no delegation rule routes.
	 */
	private static final List<String> ROLE_FAMILIES = List.of("assertion-linter", "trial-failure-classifier");
	/**
	 * What a reviewer's description says about a job that reviews and then fixes, so that a parent that picks an agent
	 * from the agent list launches the reviewer before the executor.
	 */
	private static final String REVIEWS_FIRST = " For a review then a fix, launch it first, then executor-*.";
	/**
	 * What an executor agent's description adds, so that a parent that picks an agent from the agent list knows that it
	 * is the agent that writes and runs, and that it comes after the review in a job that reviews and then fixes.
	 */
	private static final String WRITES_AND_RUNS = "; writes files and runs commands, including runbooks, gates and " +
		"test suites. For a review then a fix, launch it only after the review.";
	/**
	 * The folder, on the class path, of the rules whose questions choose an agent's tier.
	 */
	private static final String DELEGATION_RULES = "rules/include/common/delegation/";
	/**
	 * The agent families that review as a stakeholder. In Claude Code their tiers share one rule, so that a parent that
	 * picks a reviewer from the agent list reads the questions that choose its tier before it launches one.
	 */
	private static final List<String> REVIEWER_FAMILIES = List.of("requirements", "architecture", "business",
		"deployment", "design", "legal", "performance", "security", "testing", "ux");
	/**
	 * The Claude agent families whose name takes "an", not "a", in the sentence that names their tier rule.
	 */
	private static final List<String> FAMILIES_WITH_AN = List.of("executor", "architecture");
	/**
	 * The rule that a Claude agent's description sends a parent to, so that a parent that picks an agent from the agent
	 * list reads the questions that choose its tier before it launches one. Maps each agent family that has such a rule
	 * to the rule's path on the class path. The optimizer's role agents have none, because no delegation rule routes
	 * them.
	 */
	private static final Map<String, String> TIER_QUESTIONS = tierQuestions();
	/**
	 * The words that start the sentence which ends the description of every agent that has a tier rule.
	 */
	private static final String CHOOSE_TIER_PREFIX = " Before you choose ";
	/**
	 * The shared body that an agent's wrapper includes.
	 */
	private static final Pattern BODY = Pattern.compile("<!-- cat:include common/([a-z-]+)\\.md -->");

	/**
	 * Creates the test.
	 */
	public AgentDescriptionsTest()
	{
	}

	/**
	 * Verifies that the research agents of both harnesses are described, in every tier, as researchers of the web or a
	 * local codebase, so that a parent choosing an agent for a question about a local codebase finds them.
	 *
	 * @throws IOException        if an agent definition cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void researcherCoversWebAndLocalCode() throws IOException, URISyntaxException
	{
		for (String harness : List.of("claude", "codex"))
		{
			Map<String, String> agents = agents(harness);
			for (String tier : List.of("low", "medium", "high"))
			{
				String name = "research-" + tier;
				String definition = agents.get(name);
				requireThat(definition, harness + "-" + name).isNotNull();
				String capitalized = Character.toUpperCase(tier.charAt(0)) + tier.substring(1);
				String expected = capitalized + "-tier CAT researcher of the web or a local codebase, read-only. Send it " +
					"all such research, including fact checks.";
				String tierSentence = "";
				if (harness.equals("claude"))
					tierSentence = chooseTier("research");
				requireThat(description(definition, harness + "-" + name), harness + "-" + name + ".description").
					isEqualTo(expected + tierSentence);
			}
		}
	}

	/**
	 * Verifies that the planner agents of both harnesses are described as design and plan drafters in every tier, and
	 * that their wrappers name the tier as a drafter's, not a reviewer's.
	 *
	 * @throws IOException        if an agent definition cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void plannerIsDescribedAsDrafter() throws IOException, URISyntaxException
	{
		for (String harness : List.of("claude", "codex"))
		{
			Map<String, String> agents = agents(harness);
			for (String tier : List.of("low", "medium", "high"))
			{
				String name = "planner-" + tier;
				String definition = agents.get(name);
				requireThat(definition, harness + "-" + name).isNotNull();
				String capitalized = Character.toUpperCase(tier.charAt(0)) + tier.substring(1);
				String expected = capitalized + "-tier CAT design and plan drafter, read-only: drafts decisions, " +
					"requirements, work items, gates and rulings.";
				String tierSentence = "";
				if (harness.equals("claude"))
					tierSentence = chooseTier("planner");
				requireThat(description(definition, harness + "-" + name), harness + "-" + name + ".description").
					isEqualTo(expected + tierSentence);
				requireThat(definition, harness + "-" + name).contains("Drafter tier: " + tier + ".").
					doesNotContain("Reviewer tier");
			}
		}
	}

	/**
	 * Verifies that the requirements reviewers of both harnesses are described, in every tier, by what they check a plan
	 * or change against, so that a parent choosing a reviewer finds the one that checks it against the request.
	 *
	 * @throws IOException        if an agent definition cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void requirementsReviewerSaysWhatItChecks() throws IOException, URISyntaxException
	{
		for (String harness : List.of("claude", "codex"))
		{
			Map<String, String> agents = agents(harness);
			for (String tier : List.of("low", "medium", "high"))
			{
				String name = "requirements-" + tier;
				String definition = agents.get(name);
				requireThat(definition, harness + "-" + name).isNotNull();
				String capitalized = Character.toUpperCase(tier.charAt(0)) + tier.substring(1);
				String expected = capitalized + "-tier CAT Requirements reviewer, read-only: checks a plan or change " +
					"against the request, design or plan it implements." + REVIEWS_FIRST;
				String tierSentence = "";
				if (harness.equals("claude"))
					tierSentence = chooseTier("requirements");
				requireThat(description(definition, harness + "-" + name), harness + "-" + name + ".description").
					isEqualTo(expected + tierSentence);
			}
		}
	}

	/**
	 * Verifies that each harness describes its assertion evaluator agents, in every tier, as the assertion evaluator of
	 * one trial against one assertion, and that each wrapper names its tier.
	 *
	 * @throws IOException        if an agent definition cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void assertionEvaluatorsAreDescribedByTier() throws IOException, URISyntaxException
	{
		// Requirement: R-L32
		for (String harness : List.of("claude", "codex"))
		{
			Map<String, String> agents = agents(harness);
			for (String tier : List.of("low", "medium", "high", "xhigh"))
			{
				String name = "assertion-evaluator-" + tier;
				String definition = agents.get(name);
				requireThat(definition, harness + "-" + name).isNotNull();
				String capitalized = Character.toUpperCase(tier.charAt(0)) + tier.substring(1);
				requireThat(description(definition, harness + "-" + name), harness + "-" + name + ".description").
					isEqualTo(capitalized + "-tier CAT assertion evaluator of one trial against one assertion.");
				requireThat(definition, harness + "-" + name).contains("Assertion evaluator tier: " + tier + ".");
			}
		}
	}

	/**
	 * Verifies that each harness describes the tiers of its assertion linter and of its trial failure classifier as
	 * the role of their tier, describes the prompt approach ranker, the contract author and the prompt author as their
	 * role, and ships those three with no tier suffix.
	 *
	 * @throws IOException        if an agent definition cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void roleAgentsAreDescribed() throws IOException, URISyntaxException
	{
		// Requirement: R-E27
		for (String harness : List.of("claude", "codex"))
		{
			Map<String, String> agents = agents(harness);
			for (String role : List.of("assertion-linter", "trial-failure-classifier"))
			{
				for (String tier : List.of("low", "medium", "high"))
				{
					String name = role + "-" + tier;
					String definition = agents.get(name);
					requireThat(definition, harness + "-" + name).isNotNull();
					String capitalized = Character.toUpperCase(tier.charAt(0)) + tier.substring(1);
					requireThat(description(definition, harness + "-" + name), harness + "-" + name + ".description").
						isEqualTo(capitalized + "-tier CAT " + role.replace('-', ' ') + ".");
				}
			}
			for (String role : ROLES_WITHOUT_TIERS)
			{
				requireThat(agents.get(role), harness + "-" + role).isNotNull();
				requireThat(description(agents.get(role), harness + "-" + role), harness + "-" + role + ".description").
					isEqualTo("CAT " + role.replace('-', ' ') + ".");
				for (String tier : List.of("low", "medium", "high", "xhigh"))
					requireThat(agents.keySet(), harness + "-" + role + "-" + tier).doesNotContain(role + "-" + tier);
			}
		}
	}

	/**
	 * Verifies that neither harness ships an agent whose file name starts with the removed family's prefix, that no
	 * shared body of the removed family exists, and that the body that every {@code requirements-<tier>} wrapper
	 * includes holds the sentence on the checks that apply to a plan only.
	 *
	 * @throws IOException        if an agent definition or a body cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void requirementsReviewsPlans() throws IOException, URISyntaxException
	{
		String planChecks = "When the input is a plan, also check that no step is missing, that each step comes after " +
			"the steps it depends on, and that each step can be done with the code and tools available.";
		for (String harness : List.of("claude", "codex"))
		{
			Map<String, String> agents = agents(harness);
			for (String name : agents.keySet())
				requireThat(name, harness + "-" + name).doesNotStartWith(REMOVED_FAMILY + "-");
			for (String tier : List.of("low", "medium", "high"))
			{
				String context = harness + "-requirements-" + tier;
				String definition = agents.get("requirements-" + tier);
				requireThat(definition, context).isNotNull();
				Matcher body = BODY.matcher(definition);
				requireThat(body.find(), context + ".hasBody").isTrue();
				String resource = "agents/common/" + body.group(1) + ".md";
				try (InputStream in = AgentDescriptionsTest.class.getClassLoader().getResourceAsStream(resource))
				{
					requireThat(in, resource).isNotNull();
					String text = new String(in.readAllBytes(), StandardCharsets.UTF_8).replaceAll("\\s+", " ");
					requireThat(text, resource).contains(planChecks);
				}
			}
		}
		requireThat(AgentDescriptionsTest.class.getClassLoader().getResource("agents/common/" + REMOVED_FAMILY + ".md"),
			"feasibilityBody").isNull();
	}

	/**
	 * Verifies that each harness ships the planner, executor and assertion evaluator tiers, each including its shared
	 * body, that no agent file name starts with {@code plan-}, and that each Codex agent's name is {@code cat-} and its
	 * file name, with that file name as its nickname.
	 *
	 * @throws IOException        if an agent definition cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void agentsHaveRoleNames() throws IOException, URISyntaxException
	{
		Map<String, List<String>> tiers = Map.of("planner", List.of("low", "medium", "high"),
			"executor", List.of("low", "medium", "high", "xhigh"),
			"assertion-evaluator", List.of("low", "medium", "high", "xhigh"));
		for (String harness : List.of("claude", "codex"))
		{
			Map<String, String> agents = agents(harness);
			for (Map.Entry<String, List<String>> role : tiers.entrySet())
			{
				for (String tier : role.getValue())
				{
					String name = role.getKey() + "-" + tier;
					String context = harness + "-" + name;
					String definition = agents.get(name);
					requireThat(definition, context).isNotNull();
					requireThat(definition, context).contains("common/" + role.getKey() + ".md");
					if (harness.equals("codex"))
					{
						requireThat(definition, context).contains("name = \"cat-" + name + "\"").
							contains("nickname_candidates = [\"" + name + "\"]");
					}
				}
			}
			for (String name : agents.keySet())
				requireThat(name, harness + "-" + name).doesNotStartWith("plan-");
		}
	}

	/**
	 * Verifies that each shared body of the planner, executor and assertion evaluator agents starts with its title.
	 *
	 * @throws IOException if a body cannot be read
	 */
	@Test
	public void sharedBodiesAreTitled() throws IOException
	{
		// Requirement: R-I102
		Map<String, String> titles = Map.of("planner", "# Planner\n", "executor", "# Executor\n",
			"assertion-evaluator", "# Assertion evaluator\n");
		for (Map.Entry<String, String> title : titles.entrySet())
		{
			String resource = "agents/common/" + title.getKey() + ".md";
			try (InputStream in = AgentDescriptionsTest.class.getClassLoader().getResourceAsStream(resource))
			{
				requireThat(in, resource).isNotNull();
				requireThat(new String(in.readAllBytes(), StandardCharsets.UTF_8), resource).
					startsWith(title.getValue());
			}
		}
	}

	/**
	 * Verifies that, in both harnesses, an agent is described as a reviewer exactly when its shared body reviews: the
	 * stakeholder bodies. The optimizer's role agents include no shared body, so they are left out.
	 *
	 * @throws IOException        if an agent definition cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void onlyReviewersSayReviewer() throws IOException, URISyntaxException
	{
		for (String harness : List.of("claude", "codex"))
		{
			Map<String, String> agents = agents(harness);
			requireThat(agents.keySet(), harness + ".agents").contains("planner-high").
				contains("requirements-high").contains("security-high").contains("research-high").
				contains("executor-xhigh");
			for (Map.Entry<String, String> agent : agents.entrySet())
			{
				// The optimizer's role agents run no shared body: the optimizer reads only their model and effort
				if (isRoleAgent(agent.getKey()))
					continue;
				String context = harness + "-" + agent.getKey();
				Matcher body = BODY.matcher(agent.getValue());
				requireThat(body.find(), context + ".hasBody").isTrue();
				boolean reviews = body.group(1).startsWith("stakeholder-");
				requireThat(description(agent.getValue(), context).contains("reviewer"), context + ".reviewer").
					withContext(body.group(1), "body").isEqualTo(reviews);
			}
		}
	}

	/**
	 * Verifies that, in both harnesses, each tier of the executor agents and of the reviewer agents says when to launch
	 * it: an executor for the writing and running, after the review of a job that fixes what it reviews, and a reviewer
	 * first, read-only, for the review. A Claude agent's description also names the rule whose questions choose its
	 * tier, which a parent must read before it launches one.
	 *
	 * @throws IOException        if an agent definition cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void agentsSayWhenToLaunch() throws IOException, URISyntaxException
	{
		for (String harness : List.of("claude", "codex"))
		{
			Map<String, String> agents = agents(harness);
			for (String tier : List.of("low", "medium", "high", "xhigh"))
			{
				String name = "executor-" + tier;
				String context = harness + "-" + name;
				String tierSentence = "";
				if (harness.equals("claude"))
					tierSentence = chooseTier("executor");
				requireThat(description(agents.get(name), context), context + ".description").
					endsWith(WRITES_AND_RUNS + tierSentence);
			}
			for (String family : REVIEWER_FAMILIES)
			{
				for (String tier : List.of("low", "medium", "high"))
				{
					String name = family + "-" + tier;
					String context = harness + "-" + name;
					String tierSentence = "";
					if (harness.equals("claude"))
						tierSentence = chooseTier(family);
					requireThat(description(agents.get(name), context), context + ".description").contains("read-only").
						endsWith(REVIEWS_FIRST + tierSentence);
				}
			}
		}
	}

	/**
	 * Verifies that the rule each tiered Claude agent family names for choosing its tier exists, that the description
	 * of every tier of such a family ends with the sentence that names it, and that no other agent's description of
	 * either harness names a tier rule, because no delegation rule routes the optimizer's role agents and the Codex
	 * agents have their own routing.
	 *
	 * @throws IOException        if an agent definition cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	@Test
	public void onlyRoutedFamiliesNameTheirTierRule() throws IOException, URISyntaxException
	{
		for (String rule : TIER_QUESTIONS.values())
			requireThat(AgentDescriptionsTest.class.getClassLoader().getResource(rule), rule).isNotNull();
		for (String harness : List.of("claude", "codex"))
		{
			for (Map.Entry<String, String> agent : agents(harness).entrySet())
			{
				String name = agent.getKey();
				String context = harness + "-" + name + ".description";
				String description = description(agent.getValue(), harness + "-" + name);
				String family = name.substring(0, name.lastIndexOf('-'));
				if (harness.equals("claude") && TIER_QUESTIONS.containsKey(family))
					requireThat(description, context).endsWith(chooseTier(family));
				else
					requireThat(description, context).doesNotContain(CHOOSE_TIER_PREFIX);
			}
		}
	}

	/**
	 * Returns the sentence that ends the description of a Claude agent of a family that has a tier rule.
	 *
	 * @param family the agent family, such as {@code executor} for {@code executor-high}
	 * @return the sentence, starting with a space, that tells a parent to lazy load the family's tier rule before it
	 *   chooses an agent of the family
	 * @throws NullPointerException if no tier rule is routed to {@code family}
	 */
	private static String chooseTier(String family)
	{
		String rule = TIER_QUESTIONS.get(family);
		requireThat(rule, family + ".tierRule").isNotNull();
		String article = "a";
		if (FAMILIES_WITH_AN.contains(family))
			article = "an";
		return CHOOSE_TIER_PREFIX + article + " " + family + "-* agent, lazy load `${CAT_PLUGIN_ROOT}/" + rule + "`.";
	}

	/**
	 * Returns the tier rule of each Claude agent family that has one.
	 *
	 * @return each family mapped to the path, on the class path, of the rule whose questions choose its tier
	 */
	private static Map<String, String> tierQuestions()
	{
		Map<String, String> rules = new TreeMap<>();
		rules.put("executor", DELEGATION_RULES + "executor-tier-questions.md");
		rules.put("research", DELEGATION_RULES + "research-tier-questions.md");
		rules.put("planner", DELEGATION_RULES + "planner-tier-questions.md");
		for (String family : REVIEWER_FAMILIES)
			rules.put(family, DELEGATION_RULES + "reviewer-tier-questions.md");
		return rules;
	}

	/**
	 * Indicates whether an agent is one of the optimizer's role agents.
	 *
	 * @param name the agent's name
	 * @return {@code true} if the agent is a tier of the assertion linter or of the trial failure classifier, or is the
	 *   prompt approach ranker, the contract author or the prompt author
	 */
	private static boolean isRoleAgent(String name)
	{
		return ROLES_WITHOUT_TIERS.contains(name) ||
			ROLE_FAMILIES.stream().anyMatch(family -> name.startsWith(family + "-"));
	}

	/**
	 * Returns the description of an agent definition.
	 *
	 * @param definition the agent's wrapper
	 * @param context    the agent, for the failure message
	 * @return the description
	 */
	private static String description(String definition, String context)
	{
		Matcher matcher = DESCRIPTION.matcher(definition);
		requireThat(matcher.find(), context + ".hasDescription").isTrue();
		return matcher.group(1);
	}

	/**
	 * Returns every agent wrapper that one harness's plugin ships. The plugins of both harnesses hold their wrappers in
	 * the same {@code agents} folder on the class path, so a wrapper belongs to the harness whose extension it has.
	 *
	 * @param harness {@code claude} or {@code codex}
	 * @return each agent's name mapped to its wrapper's text
	 * @throws IOException        if the class path cannot be read
	 * @throws URISyntaxException if the class path returns a malformed resource location
	 */
	private static Map<String, String> agents(String harness) throws IOException, URISyntaxException
	{
		Map<String, String> agents = new TreeMap<>();
		String extension = ".toml";
		if (harness.equals("claude"))
			extension = ".md";
		List<URL> roots = Collections.list(AgentDescriptionsTest.class.getClassLoader().getResources("agents"));
		requireThat(roots, "agents").isNotEmpty();
		for (URL url : roots)
		{
			URI root = url.toURI();
			if (!root.getScheme().equals("jar"))
			{
				read(Path.of(root), extension, agents);
				continue;
			}
			String location = root.getSchemeSpecificPart();
			try (FileSystem contents = FileSystems.newFileSystem(Path.of(new URI(location.substring(0,
				location.indexOf("!/"))))))
			{
				read(contents.getPath("/agents"), extension, agents);
			}
		}
		requireThat(agents, harness + ".agents").isNotEmpty();
		return agents;
	}

	/**
	 * Reads the agent wrappers of one folder.
	 *
	 * @param folder    the folder
	 * @param extension the extension of the wrappers to read
	 * @param agents    receives each agent's name mapped to its wrapper's text
	 * @throws IOException if the folder cannot be read
	 */
	private static void read(Path folder, String extension, Map<String, String> agents) throws IOException
	{
		try (Stream<Path> files = Files.list(folder))
		{
			for (Path file : files.filter(Files::isRegularFile).toList())
			{
				String fileName = file.getFileName().toString();
				if (!fileName.endsWith(extension))
					continue;
				agents.put(fileName.substring(0, fileName.length() - extension.length()), Files.readString(file));
			}
		}
	}
}
