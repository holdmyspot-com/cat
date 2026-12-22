package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.that;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardCopyOption.ATOMIC_MOVE;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Loads CAT project rules for a harness, placing each declared prerequisite before the rule that needs it.
 * <p>
 * In the context of a bundled rule, each {@link #PLUGIN_ROOT_DIRECTIVE} becomes the absolute, normalized CAT
 * installation directory that the caller supplied, and each {@link #POSIX_PLUGIN_PATH_DIRECTIVE} or
 * {@link #POWERSHELL_PLUGIN_PATH_DIRECTIVE} becomes a path below it, quoted for its shell. In the context of a bundled
 * rule that the loader injects for a project, each {@link #PROJECT_ROOT_DIRECTIVE} becomes the absolute, normalized
 * project directory that the caller supplied, and each {@link #USER_RULES_DIRECTIVE} becomes the user rule directory
 * that the loader reads. The harness skill environment, which states those directories, precedes every other rule.
 * <p>
 * A project or user rule that the injected context sends an agent to lazy load is a source file, so an agent that
 * reads it sees the frontmatter, include directives and design goals that only the rule's developers need. A caller
 * that supplies a rule-copies folder to a {@code load} method receives a copy of each such rule, rendered the way the
 * loader renders an injected rule, and the context names the copies in place of the rule files: in the instruction
 * that loads a path-scoped rule, in the lazy-loading routes of the rules that declare prerequisites, and in each
 * backticked reference to such a rule. A rule that the loader reads for its own purposes, such as the sources that
 * {@link #sourcesForMainAgent(Path, Path, Path, String)} lists, keeps the rule's own path.
 * <p>
 * The copies never cost a session its rules. When a copy cannot be rendered or written, such as for a rule that uses an
 * unknown rule variable, the context names that rule itself, the other rules keep their copies, and the loader reports
 * the rule file and the cause in one line on the error stream that the constructor received. When the rule-copies
 * folder cannot be created or written, the context names every rule itself, with one such line.
 */
public final class ProjectRuleLoader
{
	/**
	 * The directive that a bundled rule writes where the injected context must state CAT's installation directory.
	 * <p>
	 * The loader replaces it in rendered bodies from the plugin's rule tree, including the source-only Markdown they
	 * include. Project and user rules receive it unchanged.
	 */
	public static final String PLUGIN_ROOT_DIRECTIVE = "<!-- cat:plugin-root -->";
	/**
	 * The directive that a bundled rule writes where a POSIX shell command names a path below CAT's installation
	 * directory, followed by the path's {@code /}-prefixed names. The loader replaces both with the path, quoted so that
	 * the shell passes it unchanged whatever characters, such as a {@code '} or a space, the directory's path holds.
	 */
	public static final String POSIX_PLUGIN_PATH_DIRECTIVE = "<!-- cat:plugin-root posix -->";
	/**
	 * The directive that a bundled rule writes where a PowerShell command names a path below CAT's installation
	 * directory, followed by the path's {@code /}-prefixed names. The loader replaces both with the path, quoted so that
	 * PowerShell passes it unchanged whatever characters, such as a {@code '} or a space, the directory's path holds.
	 */
	public static final String POWERSHELL_PLUGIN_PATH_DIRECTIVE = "<!-- cat:plugin-root powershell -->";
	/**
	 * The directive that a bundled rule writes where the injected context must state the project directory whose rules
	 * the loader injects, so that the agent need not derive that directory from its own working directory, which can
	 * change during a session.
	 * <p>
	 * The loader replaces it in the injected context of the plugin's rules. Project and user rules, and a rule that
	 * {@link #loadRule(Path, Path)} renders without a project, receive it unchanged.
	 */
	public static final String PROJECT_ROOT_DIRECTIVE = "<!-- cat:project-root -->";
	/**
	 * The directive that a bundled rule writes where the injected context must state the user rule directory that the
	 * loader reads, so that a user rule can name another user rule from that directory.
	 * <p>
	 * The loader replaces it in the injected context of the plugin's rules. When the session has no user rule
	 * directory, the loader removes each paragraph that holds it, so that the context states no directory. Project and
	 * user rules, and a rule that {@link #loadRule(Path, Path)} renders, receive it unchanged.
	 */
	public static final String USER_RULES_DIRECTIVE = "<!-- cat:user-rules -->";

	/**
	 * The notation that path-routing context and project rules write for the project directory. The injected CAT
	 * environment rule tells the agent which directory it stands for.
	 */
	private static final String PROJECT_ROOT_REFERENCE = "${CAT_PROJECT_ROOT}";
	/**
	 * The notation that user rules write for the user rule directory. The injected CAT environment rule tells the agent
	 * which directory it stands for.
	 */
	private static final String USER_RULES_REFERENCE = "${CAT_USER_RULES}";
	/**
	 * The filename of the bundled harness rule that defines the {@code CAT_} names, such as CAT's installation
	 * directory. The loader injects it before every other rule, so each name is defined before a rule refers to it.
	 */
	private static final String ENVIRONMENT_RULE = "cat-env.md";
	/**
	 * The filename of the bundled harness rule that tells the agent how to read a file whole. The loader injects it
	 * right after the environment rule, before every rule that asks the agent to read a file, such as a lazy-load
	 * directive.
	 */
	private static final String READ_FILE_RULE = "read-file.md";
	/**
	 * The folder that replaces {@link MarkdownIncludes#PLATFORM_PLACEHOLDER} in an include target on Windows, where a
	 * harness runs commands in PowerShell.
	 */
	private static final String WINDOWS_FRAGMENTS = "windows";
	/**
	 * The folder that replaces {@link MarkdownIncludes#PLATFORM_PLACEHOLDER} in an include target on every other
	 * platform, where a harness runs commands in a POSIX shell.
	 */
	private static final String POSIX_FRAGMENTS = "posix";
	/**
	 * The filenames of a rule source's routing index, which is injected before the other rules of its directory. The
	 * second is the index's former name, which existing user and project rule trees still use.
	 */
	private static final Set<String> ROUTING_RULE_FILENAMES = Set.of("rule-routing.md", "default-rules.md");
	static final int MAXIMUM_RULE_BYTES = 1_048_576;
	private static final Pattern LAZY_RULE_REFERENCE = Pattern.compile("`([^`]+\\.md)`");
	/**
	 * The start of a bundled rule's reference to another bundled rule through the installation directory that the
	 * injected CAT environment rule states.
	 */
	private static final String PLUGIN_RULES_REFERENCE = "${CAT_PLUGIN_ROOT}/rules/";
	/**
	 * The notation that a bundled rule's text writes for the installation directory, which a caller-rendered rule
	 * replaces with that directory.
	 */
	private static final String PLUGIN_ROOT_REFERENCE = "${CAT_PLUGIN_ROOT}";
	/**
	 * One name of a slash-separated path that follows a stand-in for the installation directory. A name ends before
	 * whitespace, Markdown or sentence punctuation, and characters that no platform allows in a name.
	 */
	private static final String FOLLOWING_NAME = "[^/\\s`'\"<>()\\[\\]{},;:*?|]*[^/\\s`'\"<>()\\[\\]{},;:*?|.]";
	private static final Pattern PLUGIN_ROOT_DIRECTIVE_PATH = Pattern.compile(Pattern.quote(PLUGIN_ROOT_DIRECTIVE) +
		"((?:/" + FOLLOWING_NAME + ")*)");
	private static final Pattern POSIX_PLUGIN_PATH_DIRECTIVE_PATH = Pattern.compile(
		Pattern.quote(POSIX_PLUGIN_PATH_DIRECTIVE) + "((?:/" + FOLLOWING_NAME + ")*)");
	private static final Pattern POWERSHELL_PLUGIN_PATH_DIRECTIVE_PATH = Pattern.compile(
		Pattern.quote(POWERSHELL_PLUGIN_PATH_DIRECTIVE) + "((?:/" + FOLLOWING_NAME + ")*)");
	private static final Pattern PLUGIN_ROOT_REFERENCE_PATH = Pattern.compile(Pattern.quote(PLUGIN_ROOT_REFERENCE) +
		"((?:/" + FOLLOWING_NAME + ")*)");
	private static final String RULES_DIRECTORY = ".cat/rules";
	/**
	 * The folder, in the rule-copies folder, that holds the copies of the project's rules.
	 */
	private static final String PROJECT_COPIES = "project";
	/**
	 * The folder, in the rule-copies folder, that holds the copies of the user's rules.
	 */
	private static final String USER_COPIES = "user";
	private static final Set<String> FRONTMATTER_KEYS = Set.of("agents", "depends-on", "paths");

	/**
	 * Matches portable rule variables, leaving directory and session references to their existing resolvers.
	 */
	private static final Pattern RULE_VARIABLE = Pattern.compile("\\$\\{CAT_RULE_([^}]+)}");

	private final YAMLMapper yamlMapper;
	private final Platform platform;
	private final Map<String, RuleVariableResolver> variables;
	private final PrintStream error;

	/**
	 * Creates a loader backed by a YAML mapper that loads the rules for the current platform. It writes the failures to
	 * provide a rule copy to {@link System#err}, as the three-argument constructor describes.
	 *
	 * @param yamlMapper a non-null YAML parser
	 * @throws NullPointerException if {@code yamlMapper} is null
	 */
	public ProjectRuleLoader(YAMLMapper yamlMapper)
	{
		this(yamlMapper, Platform.current());
	}

	/**
	 * Creates a loader backed by a YAML mapper. It writes the failures to provide a rule copy to {@link System#err}, as
	 * the three-argument constructor describes.
	 *
	 * @param yamlMapper a non-null YAML parser
	 * @param platform   the platform whose fragments the rules' includes name
	 * @throws NullPointerException if any argument is null
	 */
	public ProjectRuleLoader(YAMLMapper yamlMapper, Platform platform)
	{
		this(yamlMapper, platform, Map.of());
	}

	/**
	 * Creates a loader with integration-supplied portable rule variables.
	 * <p>
	 * Rendered rule bodies substitute the values. Session context also defines variables used by bundled lazy rules,
	 * so an agent reading those files directly can interpret their references. Resolvers run only for used variables.
	 * <p>
	 * The loader writes one line to {@link System#err} for each failure to render or write the copy of a project or user
	 * rule, and one line for a failure to create or write the rule-copies folder. It loads the rest of the rules.
	 *
	 * @param yamlMapper a non-null YAML parser
	 * @param platform   the platform whose fragments the rules' includes name
	 * @param variables  variable names without the {@code CAT_RULE_} prefix, mapped to their value suppliers;
	 *                   names must match {@code [A-Z][A-Z0-9_]*}
	 * @throws NullPointerException     if any argument, variable name, or resolver is null
	 * @throws IllegalArgumentException if a variable name is invalid
	 */
	public ProjectRuleLoader(YAMLMapper yamlMapper, Platform platform, Map<String, RuleVariableResolver> variables)
	{
		this(yamlMapper, platform, variables, System.err);
	}

	/**
	 * Creates a loader with integration-supplied portable rule variables that reports a rule copy that it cannot
	 * provide to a caller-supplied stream.
	 * <p>
	 * A failure to render or write the copy of one project or user rule leaves the context naming that rule itself, and
	 * a failure to create or write the rule-copies folder leaves the context naming every rule itself. In both cases the
	 * loader reports the failure as one line and loads the rest.
	 *
	 * @param yamlMapper a non-null YAML parser
	 * @param platform   the platform whose fragments the rules' includes name
	 * @param variables  variable names without the {@code CAT_RULE_} prefix, mapped to their value suppliers;
	 *                   names must match {@code [A-Z][A-Z0-9_]*}
	 * @param error      the stream that receives one line for each failure to provide a rule copy
	 * @throws NullPointerException     if any argument, variable name, or resolver is null
	 * @throws IllegalArgumentException if a variable name is invalid
	 */
	public ProjectRuleLoader(YAMLMapper yamlMapper, Platform platform, Map<String, RuleVariableResolver> variables,
		PrintStream error)
	{
		requireThat(yamlMapper, "yamlMapper").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(variables, "variables").isNotNull();
		requireThat(error, "error").isNotNull();
		for (String name : variables.keySet())
		{
			requireThat(name, "name").isNotNull();
			if (!name.matches("[A-Z][A-Z0-9_]*"))
				throw new IllegalArgumentException("Invalid CAT rule variable name: " + name);
		}
		this.yamlMapper = yamlMapper;
		this.platform = platform;
		this.variables = Map.copyOf(variables);
		this.error = error;
	}

	/**
	 * Returns the directory beneath a project or home directory that holds its CAT rules.
	 *
	 * @param root a non-null project or home directory
	 * @return the rule directory
	 * @throws NullPointerException if {@code root} is null
	 */
	public static Path rulesDirectory(Path root)
	{
		requireThat(root, "root").isNotNull();
		return root.resolve(RULES_DIRECTORY);
	}

	/**
	 * Renders a path trigger whose globs apply only within the project that {@code ${CAT_PROJECT_ROOT}} names.
	 *
	 * @param rule the rule path, absolute or containing an installation directive
	 * @param globs the project-relative path patterns
	 * @return the one-sentence lazy-loading instruction
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code rule} is blank
	 */
	public static String pathScopedInstruction(String rule, List<String> globs)
	{
		requireThat(rule, "rule").isNotBlank();
		requireThat(globs, "globs").isNotNull();
		return "Load `" + rule + "` only when you read or edit a file inside the project `" + PROJECT_ROOT_REFERENCE +
			"` whose path relative to it matches " + globs + ".";
	}

	/**
	 * Renders an explicitly selected installed rule as a complete body with absolute plugin references.
	 *
	 * @param pluginRoot a non-null CAT installation directory
	 * @param rule a non-null rule path relative to the installation's {@code rules} directory
	 * @return the frontmatter-free rule body with direct includes expanded
	 * @throws NullPointerException if either argument is null
	 * @throws IllegalArgumentException if {@code rule} is absolute
	 * @throws IOException if the rule leaves the rule directory, is unavailable, or has invalid content
	 */
	public String loadRule(Path pluginRoot, Path rule) throws IOException
	{
		requireThat(pluginRoot, "pluginRoot").isNotNull();
		requireThat(rule, "rule").isNotNull();
		requireThat(PortablePaths.isRooted(rule), "isRooted(rule)").isFalse();
		Path absoluteRoot = pluginRoot.toAbsolutePath().normalize();
		Path ruleRoot = absoluteRoot.resolve("rules");
		Path file = ruleRoot.resolve(rule).normalize();
		if (!file.startsWith(ruleRoot))
			throw new IOException("CAT rule leaves its installed rule directory: " + file);
		String content = readRule(absoluteRoot, file, RuleRoot.PLUGIN);
		Frontmatter frontmatter = frontmatter(content, file.toString());
		return replaceDirectory(renderBody(absoluteRoot, frontmatter, content, file, ruleRoot, RuleRoot.PLUGIN, null),
			PLUGIN_ROOT_REFERENCE_PATH, absoluteRoot);
	}

	/**
	 * Loads all direct rules addressed to a harness's primary agent and their declared prerequisites.
	 *
	 * @param pluginRoot a non-null CAT installation directory
	 * @param projectRoot a non-null directory whose {@code .cat/rules} subdirectories are loaded
	 * @param harness a non-blank lowercase harness identifier
	 * @return the generated context
	 * @throws NullPointerException if {@code pluginRoot}, {@code projectRoot}, or {@code harness} are null
	 * @throws IllegalArgumentException if {@code harness} is blank or invalid
	 * @throws IOException if a rule directory or file is not a real directory or regular file, or its content is invalid
	 */
	public String loadForMainAgent(Path pluginRoot, Path projectRoot, String harness) throws IOException
	{
		return load(pluginRoot, null, projectRoot, harness, RuleAudience.primary(), null);
	}

	/**
	 * Loads all direct rules addressed to a harness's primary agent and their declared prerequisites.
	 *
	 * @param pluginRoot a non-null CAT installation directory
	 * @param userRulesRoot the optional non-repository rule directory owned by the current user
	 * @param projectRoot a non-null directory whose {@code .cat/rules} subdirectories are loaded
	 * @param harness a non-blank lowercase harness identifier
	 * @return the generated context
	 * @throws NullPointerException if {@code pluginRoot}, {@code projectRoot}, or {@code harness} are null
	 * @throws IllegalArgumentException if {@code harness} is blank or invalid
	 * @throws IOException if a rule directory or file is not a real directory or regular file, or its content is invalid
	 */
	public String loadForMainAgent(Path pluginRoot, Path userRulesRoot, Path projectRoot, String harness)
		throws IOException
	{
		return loadForMainAgent(pluginRoot, userRulesRoot, projectRoot, harness, null);
	}

	/**
	 * Loads all direct rules addressed to a harness's primary agent and their declared prerequisites.
	 *
	 * @param pluginRoot a non-null CAT installation directory
	 * @param userRulesRoot the optional non-repository rule directory owned by the current user
	 * @param projectRoot a non-null directory whose {@code .cat/rules} subdirectories are loaded
	 * @param harness a non-blank lowercase harness identifier
	 * @param ruleCopies the optional folder that receives the copies of the project and user rules that the context sends
	 *   an agent to lazy load
	 * @return the generated context
	 * @throws NullPointerException if {@code pluginRoot}, {@code projectRoot}, or {@code harness} are null
	 * @throws IllegalArgumentException if {@code harness} is blank or invalid
	 * @throws IOException if a rule directory or file is not a real directory or regular file, or its content is invalid
	 */
	public String loadForMainAgent(Path pluginRoot, Path userRulesRoot, Path projectRoot, String harness,
		Path ruleCopies) throws IOException
	{
		return load(pluginRoot, userRulesRoot, projectRoot, harness, RuleAudience.primary(), ruleCopies);
	}

	/**
	 * Loads the rules for a harness's primary agent, with the harness rule on reading a file whole kept apart from the
	 * others, for a session that delivers the others in a file. Without that rule, the reading guidance is empty and the
	 * other rules are every rule, so the session can deliver them inline instead.
	 *
	 * @param pluginRoot a non-null CAT installation directory
	 * @param userRulesRoot the optional non-repository rule directory owned by the current user
	 * @param projectRoot a non-null directory whose {@code .cat/rules} subdirectories are loaded
	 * @param harness a non-blank lowercase harness identifier
	 * @return the rule on reading a file whole, or an empty value when the plugin lacks it, and every other rule in
	 *         injection order
	 * @throws NullPointerException if {@code pluginRoot}, {@code projectRoot}, or {@code harness} are null
	 * @throws IllegalArgumentException if {@code harness} is blank or invalid
	 * @throws IOException if a rule directory or file is not a real directory or regular file, or its content is invalid
	 */
	public SessionRules loadSessionForMainAgent(Path pluginRoot, Path userRulesRoot, Path projectRoot, String harness)
		throws IOException
	{
		return loadSessionForMainAgent(pluginRoot, userRulesRoot, projectRoot, harness, null);
	}

	/**
	 * Loads the rules for a harness's primary agent, with the harness rule on reading a file whole kept apart from the
	 * others, for a session that delivers the others in a file. Without that rule, the reading guidance is empty and the
	 * other rules are every rule, so the session can deliver them inline instead.
	 *
	 * @param pluginRoot a non-null CAT installation directory
	 * @param userRulesRoot the optional non-repository rule directory owned by the current user
	 * @param projectRoot a non-null directory whose {@code .cat/rules} subdirectories are loaded
	 * @param harness a non-blank lowercase harness identifier
	 * @param ruleCopies the optional folder that receives the copies of the project and user rules that the context sends
	 *   an agent to lazy load
	 * @return the rule on reading a file whole, or an empty value when the plugin lacks it, and every other rule in
	 *         injection order
	 * @throws NullPointerException if {@code pluginRoot}, {@code projectRoot}, or {@code harness} are null
	 * @throws IllegalArgumentException if {@code harness} is blank or invalid
	 * @throws IOException if a rule directory or file is not a real directory or regular file, or its content is invalid
	 */
	public SessionRules loadSessionForMainAgent(Path pluginRoot, Path userRulesRoot, Path projectRoot, String harness,
		Path ruleCopies) throws IOException
	{
		return loadSession(pluginRoot, userRulesRoot, projectRoot, harness, RuleAudience.primary(), ruleCopies);
	}

	/**
	 * Loads the rules for one harness subagent, with the harness rule on reading a file whole kept apart from the
	 * others, for a subagent that receives the others in a file. Without that rule, the reading guidance is empty and
	 * the other rules are every rule, so the subagent can receive them inline instead.
	 *
	 * @param pluginRoot a non-null CAT installation directory
	 * @param userRulesRoot the optional non-repository rule directory owned by the current user
	 * @param projectRoot a non-null directory whose {@code .cat/rules} subdirectories are loaded
	 * @param harness a non-blank lowercase harness identifier
	 * @param agentType the harness subagent type, or blank when the host did not provide one
	 * @return the rule on reading a file whole, or an empty value when the plugin lacks it, and every other rule in
	 *         injection order
	 * @throws NullPointerException if {@code pluginRoot}, {@code projectRoot}, {@code harness}, or {@code agentType}
	 *         are null
	 * @throws IllegalArgumentException if {@code harness} is blank or invalid
	 * @throws IOException if a rule directory or file is not a real directory or regular file, or its content is invalid
	 */
	public SessionRules loadSessionForSubagent(Path pluginRoot, Path userRulesRoot, Path projectRoot, String harness,
		String agentType) throws IOException
	{
		return loadSessionForSubagent(pluginRoot, userRulesRoot, projectRoot, harness, agentType, null);
	}

	/**
	 * Loads the rules for one harness subagent, with the harness rule on reading a file whole kept apart from the
	 * others, for a subagent that receives the others in a file. Without that rule, the reading guidance is empty and
	 * the other rules are every rule, so the subagent can receive them inline instead.
	 *
	 * @param pluginRoot a non-null CAT installation directory
	 * @param userRulesRoot the optional non-repository rule directory owned by the current user
	 * @param projectRoot a non-null directory whose {@code .cat/rules} subdirectories are loaded
	 * @param harness a non-blank lowercase harness identifier
	 * @param agentType the harness subagent type, or blank when the host did not provide one
	 * @param ruleCopies the optional folder that receives the copies of the project and user rules that the context sends
	 *   an agent to lazy load
	 * @return the rule on reading a file whole, or an empty value when the plugin lacks it, and every other rule in
	 *         injection order
	 * @throws NullPointerException if {@code pluginRoot}, {@code projectRoot}, {@code harness}, or {@code agentType}
	 *         are null
	 * @throws IllegalArgumentException if {@code harness} is blank or invalid
	 * @throws IOException if a rule directory or file is not a real directory or regular file, or its content is invalid
	 */
	public SessionRules loadSessionForSubagent(Path pluginRoot, Path userRulesRoot, Path projectRoot, String harness,
		String agentType, Path ruleCopies) throws IOException
	{
		requireThat(agentType, "agentType").isNotNull();
		return loadSession(pluginRoot, userRulesRoot, projectRoot, harness, RuleAudience.subagent(agentType),
			ruleCopies);
	}

	/**
	 * Loads the rules for one recipient, with the harness rule on reading a file whole kept apart from the others.
	 *
	 * @param pluginRoot a non-null CAT installation directory
	 * @param userRulesRoot the optional non-repository rule directory owned by the current user
	 * @param projectRoot a non-null directory whose {@code .cat/rules} subdirectories are loaded
	 * @param harness a non-blank lowercase harness identifier
	 * @param audience the rule recipient
	 * @param ruleCopies the optional folder that receives the rule copies
	 * @return the rule on reading a file whole, or an empty value when the plugin lacks it, and every other rule in
	 *         injection order
	 * @throws IOException if a rule directory or file is not a real directory or regular file, or its content is invalid
	 */
	private SessionRules loadSession(Path pluginRoot, Path userRulesRoot, Path projectRoot, String harness,
		RuleAudience audience, Path ruleCopies) throws IOException
	{
		return loadWithCopies(ruleCopies, userRulesRoot, projectRoot, copies ->
		{
			List<Rule> rules = orderedRules(pluginRoot, userRulesRoot, projectRoot, harness, audience, copies);
			String readFilePath = "rules/" + harness + "/" + READ_FILE_RULE;
			Rule readFile = null;
			for (Rule rule : rules)
			{
				if (rule.root() == RuleRoot.PLUGIN && rule.path().equals(readFilePath))
				{
					readFile = rule;
					break;
				}
			}
			if (readFile == null)
				return new SessionRules("", context(rules, pluginRoot, userRulesRoot, projectRoot, audience, copies));
			rules.remove(readFile);
			return new SessionRules(readFile.context().strip(),
				context(rules, pluginRoot, userRulesRoot, projectRoot, audience, copies));
		});
	}

	/**
	 * Renders a load's context and writes the copies that the context names.
	 * <p>
	 * A copy that cannot be rendered or written is not a failure of the load: the loader reports it, and the context
	 * names the copy's rule itself. A context rendered before a copy failed names that copy, so the loader renders the
	 * context again, naming each rule whose copy failed itself, until no further copy fails. When the rule-copies folder
	 * cannot be created or written, the loader renders the context once more, naming every rule itself.
	 *
	 * @param <T>           the type of the rendered context
	 * @param ruleCopies    the optional folder that receives the copies
	 * @param userRulesRoot the optional non-repository rule directory owned by the current user
	 * @param projectRoot   a non-null directory whose {@code .cat/rules} subdirectories are loaded
	 * @param context       renders the context, given the writer of the copies that it names, or {@code null} if it names
	 *   the rules themselves
	 * @return the rendered context
	 * @throws IOException if {@code context} throws it
	 */
	private <T> T loadWithCopies(Path ruleCopies, Path userRulesRoot, Path projectRoot,
		ContextRenderer<T> context) throws IOException
	{
		if (ruleCopies == null)
			return context.render(null);
		Set<Path> unavailable = new HashSet<>();
		RuleCopyWriter copies;
		T result;
		do
		{
			copies = new RuleCopyWriter(ruleCopies, userRulesRoot, projectRoot, unavailable);
			result = context.render(copies);
			copies.writeQueued();
		}
		while (copies.hasNewFailure() && !copies.isFolderUnusable());
		if (copies.isFolderUnusable())
			return context.render(null);
		return result;
	}

	/**
	 * Lists every file that the rules for a harness's primary agent give it: each rule that the loader injects or
	 * routes to, in injection order, followed by each file that a listed file includes, each file that it refers to whose
	 * {@code agents} frontmatter addresses the primary agent, and each prerequisite of a listed included rule, in the
	 * order found. A reference counts only when it names a file inside the referring file's rule root, or inside the
	 * bundled rule directory through {@code ${CAT_PLUGIN_ROOT}/rules/}.
	 *
	 * @param pluginRoot a non-null CAT installation directory
	 * @param userRulesRoot the optional non-repository rule directory owned by the current user
	 * @param projectRoot a non-null directory whose {@code .cat/rules} subdirectories are loaded
	 * @param harness a non-blank lowercase harness identifier
	 * @return the files, once each
	 * @throws NullPointerException if {@code pluginRoot}, {@code projectRoot}, or {@code harness} are null
	 * @throws IllegalArgumentException if {@code harness} is blank or invalid
	 * @throws IOException if a rule directory or file is not a real directory or regular file, or its content is invalid,
	 *         or a referenced file's {@code agents} frontmatter is invalid
	 */
	public List<RuleSource> sourcesForMainAgent(Path pluginRoot, Path userRulesRoot, Path projectRoot, String harness)
		throws IOException
	{
		requireThat(pluginRoot, "pluginRoot").isNotNull();
		requireThat(projectRoot, "projectRoot").isNotNull();
		RuleAudience audience = RuleAudience.primary();
		Map<Path, RuleSource> sources = new LinkedHashMap<>();
		Deque<Path> unread = new ArrayDeque<>();
		for (Rule rule : orderedRules(pluginRoot, userRulesRoot, projectRoot, harness, audience, null))
		{
			RuleSource.Kind kind;
			if (rule.direct())
				kind = RuleSource.Kind.INJECTED;
			else
				kind = RuleSource.Kind.ROUTED;
			addSource(new RuleSource(absolute(rule.file()), kind, Optional.empty()), sources, unread);
		}

		Path pluginRules = absolute(pluginRoot).resolve("rules");
		Path projectRules = absolute(rulesDirectory(projectRoot));
		while (!unread.isEmpty())
		{
			Path file = unread.remove();
			Path ruleRoot;
			RuleRoot root;
			if (file.startsWith(pluginRules))
			{
				ruleRoot = pluginRules;
				root = RuleRoot.PLUGIN;
			}
			else if (userRulesRoot != null && file.startsWith(absolute(userRulesRoot)))
			{
				ruleRoot = absolute(userRulesRoot);
				root = RuleRoot.USER;
			}
			else
			{
				ruleRoot = projectRules;
				root = RuleRoot.PROJECT;
			}
			addReferences(file, ruleRoot, root, absolute(projectRoot), pluginRules, audience, sources, unread);
		}
		return List.copyOf(sources.values());
	}

	/**
	 * Lists the files that one listed file includes, refers to or needs. A referenced file whose {@code agents}
	 * frontmatter does not address {@code audience} is not listed.
	 *
	 * @param file the listed file
	 * @param ruleRoot the rule root that holds {@code file} and bounds its references
	 * @param root the source kind of {@code ruleRoot}
	 * @param project the absolute project directory, which a project rule's reference names as
	 *   {@code ${CAT_PROJECT_ROOT}}. A user rule's reference names its rule root as {@code ${CAT_USER_RULES}}.
	 * @param pluginRules the absolute bundled rule directory, which any rule's reference names as
	 *   {@code ${CAT_PLUGIN_ROOT}/rules}
	 * @param audience the recipient whose rules are listed
	 * @param sources the listed files, which this method adds to
	 * @param unread the listed files whose references are not listed yet, which this method adds to
	 * @throws IOException if the file or a file that it references cannot be read, an include is unsafe, or the
	 *   metadata of either file is invalid
	 */
	private void addReferences(Path file, Path ruleRoot, RuleRoot root, Path project, Path pluginRules,
		RuleAudience audience, Map<Path, RuleSource> sources, Deque<Path> unread) throws IOException
	{
		String content = readRule(ruleRoot, file, root);
		Frontmatter frontmatter = frontmatter(content, file.toString());
		String body = content;
		if (frontmatter != null)
			body = frontmatter.body();
		body = SourceOnlyContent.remove(body, file.toString());
		Optional<Path> referrer = Optional.of(file);

		Matcher directive = MarkdownIncludes.DIRECTIVE.matcher(body);
		while (directive.find())
		{
			Path included = resolveInclude(file, directive.group(1), ruleRoot);
			addSource(new RuleSource(absolute(included), RuleSource.Kind.INCLUDED, referrer), sources, unread);
		}

		Matcher reference = LAZY_RULE_REFERENCE.matcher(body);
		while (reference.find())
		{
			String text = reference.group(1);
			Path bound = ruleRoot;
			RuleRoot referencedRoot = root;
			if (text.startsWith(PLUGIN_RULES_REFERENCE))
			{
				text = pluginRules + text.substring(PLUGIN_RULES_REFERENCE.length() - 1);
				bound = pluginRules;
				referencedRoot = RuleRoot.PLUGIN;
			}
			else
				text = expandRootNotation(text, ruleRoot, root, project);
			Path declared;
			try
			{
				declared = Path.of(text);
			}
			catch (InvalidPathException _)
			{
				continue;
			}
			Path resolved = file.getParent().resolve(declared).normalize();
			if (!resolved.startsWith(bound) || !Files.isRegularFile(resolved, NOFOLLOW_LINKS))
				continue;
			String referencedContent = readRule(bound, resolved, referencedRoot);
			Frontmatter referencedFrontmatter = frontmatter(referencedContent, resolved.toString());
			if (matches(referencedFrontmatter, resolved.toString(), audience))
				addSource(new RuleSource(resolved, RuleSource.Kind.REFERENCED, referrer), sources, unread);
		}

		Path include = ruleRoot.resolve("include");
		if (root == RuleRoot.PLUGIN || !file.startsWith(include) || !matches(frontmatter, file.toString(), audience))
			return;
		for (String dependency : dependencies(frontmatter, file.toString()))
		{
			Path resolved = file.getParent().resolve(dependency).normalize();
			if (resolved.startsWith(include) && Files.isRegularFile(resolved, NOFOLLOW_LINKS))
				addSource(new RuleSource(resolved, RuleSource.Kind.PREREQUISITE, referrer), sources, unread);
		}
	}

	/**
	 * Returns the file that a reference in a rule names through the root notation of the referring rule's own source,
	 * in the form that resolves against the referring rule's directory.
	 *
	 * @param text the reference
	 * @param ruleRoot the rule root that holds the referring rule
	 * @param root the source kind of {@code ruleRoot}
	 * @param project the absolute project directory
	 * @return the reference with its root notation replaced by the directory it names, or {@code text} unchanged when
	 *   it starts with no notation that the referring rule's source kind uses
	 */
	private static String expandRootNotation(String text, Path ruleRoot, RuleRoot root, Path project)
	{
		if (root == RuleRoot.PROJECT && text.startsWith(PROJECT_ROOT_REFERENCE + "/"))
			return project + text.substring(PROJECT_ROOT_REFERENCE.length());
		if (root == RuleRoot.USER && text.startsWith(USER_RULES_REFERENCE + "/"))
			return ruleRoot + text.substring(USER_RULES_REFERENCE.length());
		return text;
	}

	/**
	 * Lists a file unless it is already listed.
	 *
	 * @param source the file and how it reaches the agent
	 * @param sources the listed files, which this method adds to
	 * @param unread the listed files whose references are not listed yet, which this method adds to
	 */
	private static void addSource(RuleSource source, Map<Path, RuleSource> sources, Deque<Path> unread)
	{
		if (sources.putIfAbsent(source.file(), source) == null)
			unread.add(source.file());
	}

	/**
	 * Returns a path as an absolute, normalized path.
	 *
	 * @param path the path
	 * @return the absolute path
	 */
	private static Path absolute(Path path)
	{
		return path.toAbsolutePath().normalize();
	}

	/**
	 * Loads all direct rules addressed to one harness subagent and their declared prerequisites.
	 *
	 * @param pluginRoot a non-null CAT installation directory
	 * @param projectRoot a non-null directory whose {@code .cat/rules} subdirectories are loaded
	 * @param harness a non-blank lowercase harness identifier
	 * @param agentType the harness subagent type, or blank when the host did not provide one
	 * @return the generated context
	 * @throws NullPointerException if {@code pluginRoot}, {@code projectRoot}, {@code harness}, or {@code agentType}
	 *         are null
	 * @throws IllegalArgumentException if {@code harness} is blank or invalid
	 * @throws IOException if a rule directory or file is not a real directory or regular file, or its content is invalid
	 */
	public String loadForSubagent(Path pluginRoot, Path projectRoot, String harness, String agentType) throws IOException
	{
		requireThat(agentType, "agentType").isNotNull();
		return load(pluginRoot, null, projectRoot, harness, RuleAudience.subagent(agentType), null);
	}

	/**
	 * Loads all direct rules addressed to one harness subagent and their declared prerequisites.
	 *
	 * @param pluginRoot a non-null CAT installation directory
	 * @param userRulesRoot the optional non-repository rule directory owned by the current user
	 * @param projectRoot a non-null directory whose {@code .cat/rules} subdirectories are loaded
	 * @param harness a non-blank lowercase harness identifier
	 * @param agentType the harness subagent type, or blank when the host did not provide one
	 * @return the generated context
	 * @throws NullPointerException if {@code pluginRoot}, {@code projectRoot}, {@code harness}, or {@code agentType}
	 *         are null
	 * @throws IllegalArgumentException if {@code harness} is blank or invalid
	 * @throws IOException if a rule directory or file is not a real directory or regular file, or its content is invalid
	 */
	public String loadForSubagent(Path pluginRoot, Path userRulesRoot, Path projectRoot, String harness,
		String agentType) throws IOException
	{
		return loadForSubagent(pluginRoot, userRulesRoot, projectRoot, harness, agentType, null);
	}

	/**
	 * Loads all direct rules addressed to one harness subagent and their declared prerequisites.
	 *
	 * @param pluginRoot a non-null CAT installation directory
	 * @param userRulesRoot the optional non-repository rule directory owned by the current user
	 * @param projectRoot a non-null directory whose {@code .cat/rules} subdirectories are loaded
	 * @param harness a non-blank lowercase harness identifier
	 * @param agentType the harness subagent type, or blank when the host did not provide one
	 * @param ruleCopies the optional folder that receives the copies of the project and user rules that the context sends
	 *   an agent to lazy load
	 * @return the generated context
	 * @throws NullPointerException if {@code pluginRoot}, {@code projectRoot}, {@code harness}, or {@code agentType}
	 *         are null
	 * @throws IllegalArgumentException if {@code harness} is blank or invalid
	 * @throws IOException if a rule directory or file is not a real directory or regular file, or its content is invalid
	 */
	public String loadForSubagent(Path pluginRoot, Path userRulesRoot, Path projectRoot, String harness,
		String agentType, Path ruleCopies) throws IOException
	{
		requireThat(agentType, "agentType").isNotNull();
		return load(pluginRoot, userRulesRoot, projectRoot, harness, RuleAudience.subagent(agentType), ruleCopies);
	}

	/**
	 * Loads all direct rules addressed to one recipient and their declared prerequisites.
	 *
	 * @param pluginRoot a non-null CAT installation directory
	 * @param userRulesRoot the optional non-repository rule directory owned by the current user
	 * @param projectRoot a non-null directory whose {@code .cat/rules} subdirectories are loaded
	 * @param harness a non-blank lowercase harness identifier
	 * @param audience the rule recipient
	 * @param ruleCopies the optional folder that receives the rule copies
	 * @return the generated context
	 * @throws IOException if a rule directory or file is not a real directory or regular file, or its content is invalid
	 */
	private String load(Path pluginRoot, Path userRulesRoot, Path projectRoot, String harness, RuleAudience audience,
		Path ruleCopies) throws IOException
	{
		return loadWithCopies(ruleCopies, userRulesRoot, projectRoot, copies ->
		{
			List<Rule> rules = orderedRules(pluginRoot, userRulesRoot, projectRoot, harness, audience, copies);
			return context(rules, pluginRoot, userRulesRoot, projectRoot, audience, copies);
		});
	}

	/**
	 * Loads all direct rules addressed to one recipient and their declared prerequisites, in injection order.
	 *
	 * @param pluginRoot a non-null CAT installation directory
	 * @param userRulesRoot the optional non-repository rule directory owned by the current user
	 * @param projectRoot a non-null directory whose {@code .cat/rules} subdirectories are loaded
	 * @param harness a non-blank lowercase harness identifier
	 * @param audience the rule recipient
	 * @param copies the writer that receives the rules that the rendered context sends an agent to lazy load, or
	 *   {@code null} if the context names those rules themselves
	 * @return a modifiable list of the rules
	 * @throws IOException if a rule directory or file is not a real directory or regular file, or its content is invalid
	 */
	private List<Rule> orderedRules(Path pluginRoot, Path userRulesRoot, Path projectRoot, String harness,
		RuleAudience audience, RuleCopyWriter copies) throws IOException
	{
		requireThat(harness, "harness").isNotBlank();
		if (!harness.matches("[a-z][a-z0-9-]*"))
			throw new IllegalArgumentException("Invalid CAT harness: " + harness);
		List<Rule> rules = new ArrayList<>();
		Path pluginRules = pluginRoot.resolve("rules");
		loadDirectory(pluginRoot, pluginRules.resolve("common"), pluginRules, RuleRoot.PLUGIN, audience,
			rules, copies);
		loadDirectory(pluginRoot, pluginRules.resolve(harness), pluginRules, RuleRoot.PLUGIN, audience, rules,
			copies);
		String project = projectRoot.toAbsolutePath().normalize().toString();
		Optional<Path> userRules = existingUserRules(userRulesRoot);
		rules.replaceAll(rule -> new Rule(rule.path(), rule.displayPath(), rule.file(), rule.root(), rule.direct(),
			rule.dependencies(), stateUserRules(rule.context().replace(PROJECT_ROOT_DIRECTIVE, project), userRules)));
		if (userRulesRoot != null)
		{
			loadDirectory(userRulesRoot, userRulesRoot.resolve("common"), userRulesRoot, RuleRoot.USER,
				audience, rules, copies);
			loadDirectory(userRulesRoot, userRulesRoot.resolve(harness), userRulesRoot, RuleRoot.USER,
				audience, rules, copies);
		}
		Path projectRules = rulesDirectory(projectRoot);
		loadDirectory(projectRoot, projectRules.resolve("common"), projectRules, RuleRoot.PROJECT,
			audience, rules, copies);
		loadDirectory(projectRoot, projectRules.resolve(harness), projectRules, RuleRoot.PROJECT,
			audience, rules, copies);
		List<Rule> ordered = ordered(rules);
		List<String> leading = List.of("rules/" + harness + "/" + ENVIRONMENT_RULE,
			"rules/" + harness + "/" + READ_FILE_RULE);
		ordered.sort(Comparator.comparingInt(rule -> leadingRank(rule, leading)));
		return ordered;
	}

	/**
	 * Returns the user rule directory that a session loads.
	 *
	 * @param userRulesRoot the optional non-repository rule directory owned by the current user
	 * @return the absolute, normalized directory, or empty if {@code userRulesRoot} is null or names no directory
	 */
	private static Optional<Path> existingUserRules(Path userRulesRoot)
	{
		if (userRulesRoot == null || !Files.isDirectory(userRulesRoot))
			return Optional.empty();
		return Optional.of(absolute(userRulesRoot));
	}

	/**
	 * Replaces each {@link #USER_RULES_DIRECTIVE} in a bundled rule's context with the user rule directory, or removes
	 * each paragraph that holds one when the session has no user rule directory.
	 *
	 * @param context the rule's rendered context
	 * @param userRules the user rule directory that the session loads, or empty if it has none
	 * @return the context that states the directory, or that omits every statement of it
	 */
	private static String stateUserRules(String context, Optional<Path> userRules)
	{
		if (userRules.isPresent())
			return context.replace(USER_RULES_DIRECTIVE, userRules.get().toString());
		String result = context;
		int directive = result.indexOf(USER_RULES_DIRECTIVE);
		while (directive != -1)
		{
			int start = result.lastIndexOf("\n\n", directive);
			int end = result.indexOf("\n\n", directive);
			if (end == -1)
				end = result.length();
			// Remove the paragraph with one of the separators around it, which leaves the text on both sides one
			// paragraph apart
			if (start == -1)
			{
				start = 0;
				end = Math.min(end + 2, result.length());
			}
			result = result.substring(0, start) + result.substring(end);
			directive = result.indexOf(USER_RULES_DIRECTIVE);
		}
		return result;
	}

	/**
	 * Renders the context for ordered rules, followed by the lazy-loading routes of the user's and the project's
	 * included rules.
	 *
	 * @param rules         the rules in injection order
	 * @param pluginRoot    the plugin directory whose lazy rules may reference portable variables
	 * @param userRulesRoot the optional non-repository rule directory owned by the current user
	 * @param projectRoot   a non-null directory whose {@code .cat/rules} subdirectories are loaded
	 * @param audience      the rule recipient
	 * @param copies        the writer that receives the rules that the context sends an agent to lazy load, or
	 *   {@code null} if the context names those rules themselves
	 * @return the generated context
	 * @throws IOException if declared lazy-rule metadata is invalid or names an unavailable file
	 */
	private String context(List<Rule> rules, Path pluginRoot, Path userRulesRoot, Path projectRoot,
		RuleAudience audience, RuleCopyWriter copies) throws IOException
	{
		Path projectRules = rulesDirectory(projectRoot);
		List<String> context = new ArrayList<>(rules.stream().map(Rule::context).toList());
		String definitions = lazyVariableDefinitions(pluginRoot);
		if (!definitions.isEmpty())
			context.add(definitions);
		if (userRulesRoot != null)
		{
			String userLazyDependencies = lazyDependencies(userRulesRoot, userRulesRoot, RuleRoot.USER, audience,
				copies);
			if (!userLazyDependencies.isBlank())
				context.add(userLazyDependencies);
		}
		String lazyDependencies = lazyDependencies(projectRoot, projectRules, RuleRoot.PROJECT, audience, copies);
		if (!lazyDependencies.isBlank())
			context.add(lazyDependencies);
		return String.join("\n\n---\n", context);
	}

	/**
	 * Defines variables that a bundled lazy rule will require when read directly.
	 *
	 * @param pluginRoot the plugin directory
	 * @return the session definitions, or an empty string when none are needed or no integration supplies variables
	 * @throws IOException if a lazy rule is invalid or a referenced variable is unknown or unavailable
	 */
	private String lazyVariableDefinitions(Path pluginRoot) throws IOException
	{
		Path include = pluginRoot.resolve("rules/include");
		if (variables.isEmpty() || !Files.isDirectory(include, NOFOLLOW_LINKS))
			return "";
		Map<String, String> resolved = new LinkedHashMap<>();
		try (Stream<Path> files = Files.walk(include))
		{
			for (Path file : files.filter(path -> path.getFileName().toString().endsWith(".md")).sorted().toList())
			{
				String body = SourceOnlyContent.remove(readRule(pluginRoot, file, RuleRoot.PLUGIN), file.toString());
				resolveVariables(body, file, resolved);
			}
		}
		if (resolved.isEmpty())
			return "";
		StringJoiner definitions = new StringJoiner("\n\n", "# CAT Rule Variables\n\n", "");
		for (Map.Entry<String, String> entry : resolved.entrySet())
		{
			definitions.add("`${CAT_RULE_" + entry.getKey() + "}` stands for " + entry.getValue() +
				". Use this value wherever a rule references it; it is a context variable, not a shell variable.");
		}
		return definitions.toString();
	}

	/**
	 * Substitutes integration-supplied values and records each value for subsequent references.
	 *
	 * @param content  the rule body
	 * @param file     the rule file named in a diagnostic
	 * @param resolved values already resolved during this rendering
	 * @return the body with every portable rule variable substituted
	 * @throws IOException if a variable is unknown or its resolver cannot supply a non-blank value
	 */
	private String resolveVariables(String content, Path file, Map<String, String> resolved) throws IOException
	{
		Matcher matcher = RULE_VARIABLE.matcher(content);
		StringBuffer result = new StringBuffer(content.length());
		while (matcher.find())
		{
			String name = matcher.group(1);
			String value = resolved.get(name);
			if (value == null)
			{
				RuleVariableResolver resolver = variables.get(name);
				if (resolver == null)
					throw new IOException("Unknown CAT rule variable " + name + " in " + file);
				value = resolver.resolve();
				if (value == null || value.isBlank())
					throw new IOException("CAT rule variable " + name + " has no value in " + file);
				resolved.put(name, value);
			}
			matcher.appendReplacement(result, Matcher.quoteReplacement(value));
		}
		matcher.appendTail(result);
		return result.toString();
	}

	/**
	 * Returns where a rule goes among the rules that the loader injects first.
	 *
	 * @param rule    the rule
	 * @param leading the plugin rule paths that go first, in their injection order
	 * @return the index of the rule's path in {@code leading} when the rule is a plugin rule, otherwise the size of
	 *         {@code leading}, which places the rule after them
	 */
	private static int leadingRank(Rule rule, List<String> leading)
	{
		if (rule.root() != RuleRoot.PLUGIN)
			return leading.size();
		int index = leading.indexOf(rule.path());
		if (index == -1)
			return leading.size();
		return index;
	}

	/**
	 * Renders dependency-first lazy-loading instructions for one non-bundled rule source's included rules.
	 *
	 * @param ownerRoot the directory that owns the source
	 * @param ruleRoot the root that bounds the source's rule tree
	 * @param root the source kind
	 * @param audience the recipient whose routes are loaded
	 * @param copies the writer whose copies of the rules the routes name, or {@code null} if the routes name the rules
	 *   themselves
	 * @return direct context for lazy dependency routes, or an empty string when none exist
	 * @throws IOException if declared lazy-rule metadata is invalid or names an unavailable file
	 */
	private String lazyDependencies(Path ownerRoot, Path ruleRoot, RuleRoot root, RuleAudience audience,
		RuleCopyWriter copies) throws IOException
	{
		Path include = ruleRoot.resolve("include");
		if (!Files.isDirectory(include, NOFOLLOW_LINKS))
			return "";
		List<String> routes = new ArrayList<>();
		try (Stream<Path> files = Files.walk(include))
		{
			for (Path file : files.filter(path -> path.getFileName().toString().endsWith(".md")).sorted().toList())
			{
				String path = rulePath(ownerRoot, file, ruleRoot, root);
				Frontmatter frontmatter = frontmatter(Files.readString(file, UTF_8), path);
				if (!matches(frontmatter, path, audience))
					continue;
				List<String> dependencies = dependencies(frontmatter, path);
				List<String> lazy = new ArrayList<>();
				for (String dependency : dependencies)
				{
					Path resolved = file.getParent().resolve(dependency).normalize();
					if (!Files.isRegularFile(resolved, NOFOLLOW_LINKS))
						throw new IOException("Lazy rule dependency is not available: " +
							displayPath(ownerRoot, file, root) + " depends on " + dependency);
					if (resolved.startsWith(include))
						lazy.add(lazyName(ownerRoot, resolved, root, copies));
				}
				if (!lazy.isEmpty())
				{
					routes.add("When lazy loading `" + lazyName(ownerRoot, file, root, copies) +
						"`, first lazy load `" + String.join("` and `", lazy) + "`.");
				}
			}
		}
		if (routes.isEmpty())
			return "";
		return "# CAT Lazy Rule Dependencies\n\n" +
			"Before lazy loading a listed rule, first lazy load its listed prerequisites.\n\n" +
			String.join("\n", routes);
	}

	/**
	 * Returns the name that a lazy-loading route uses for a non-bundled rule.
	 *
	 * @param ownerRoot the directory that owns the rule's source
	 * @param file the rule file
	 * @param root the source kind
	 * @param copies the writer whose copy of the rule the route names, or {@code null} if the route names the rule itself
	 * @return the absolute path of the rule's copy, which the writer queues for writing, or the rule's reader-visible
	 *   path if {@code copies} is null or the rule's copy failed
	 */
	private static String lazyName(Path ownerRoot, Path file, RuleRoot root, RuleCopyWriter copies)
	{
		if (copies != null)
		{
			Optional<Path> copy = copies.copyOf(file, root);
			if (copy.isPresent())
				return copy.get().toString();
		}
		return displayPath(ownerRoot, file, root);
	}

	/**
	 * Loads one direct rule directory.
	 *
	 * @param ownerRoot a non-null rule-source owner directory
	 * @param directory a non-null rule directory
	 * @param ruleRoot the source root that bounds included rules
	 * @param root the source kind that contains {@code directory}
	 * @param audience the recipient whose rules are loaded
	 * @param rules a non-null list of discovered rules
	 * @param copies the writer whose copies of the rules the context names, or {@code null} if the context names the
	 *   rules themselves
	 * @throws IOException if the directory is not a real directory or one of its rules is invalid
	 */
	private void loadDirectory(Path ownerRoot, Path directory, Path ruleRoot, RuleRoot root,
		RuleAudience audience, List<Rule> rules, RuleCopyWriter copies) throws IOException
	{
		for (Path file : ruleFiles(ownerRoot, directory, root))
		{
			Rule rule = render(ownerRoot, file, ruleRoot, root, audience, copies);
			if (rule != null)
				rules.add(rule);
		}
	}

	/**
	 * Lists the rule files of one direct rule directory, in injection order.
	 *
	 * @param ownerRoot a non-null rule-source owner directory
	 * @param directory a non-null rule directory
	 * @param root the source kind that contains {@code directory}
	 * @return the Markdown files directly inside the directory, or none if the directory does not exist
	 * @throws IOException if the directory is not a real directory
	 */
	private List<Path> ruleFiles(Path ownerRoot, Path directory, RuleRoot root) throws IOException
	{
		if (!Files.exists(directory, NOFOLLOW_LINKS))
			return List.of();
		if (Files.isSymbolicLink(directory))
		{
			throw new IOException("CAT rule directory is a symbolic link: " + displayPath(ownerRoot, directory, root) +
				". Replace the symbolic link with a real directory inside the rule root.");
		}
		if (!Files.isDirectory(directory, NOFOLLOW_LINKS))
		{
			throw new IOException("CAT rule directory is not a directory: " + displayPath(ownerRoot, directory, root) +
				". Replace it with a directory containing CAT rule files inside the rule root.");
		}
		try (Stream<Path> entries = Files.list(directory))
		{
			return entries.filter(path -> path.getFileName().toString().endsWith(".md")).sorted(ruleFileOrder()).
				toList();
		}
	}

	/**
	 * Returns the order in which the rules of one directory are injected.
	 *
	 * @return the order of rule files
	 */
	private Comparator<Path> ruleFileOrder()
	{
		return Comparator.comparing(this::ruleOrder).thenComparing(path -> path.getFileName().toString());
	}

	/**
	 * Orders the routing index before supporting guidance so lazy routes are visible before a harness plans work.
	 *
	 * @param path a direct rule path
	 * @return the rule's stable sort key
	 */
	private String ruleOrder(Path path)
	{
		assert path != null;
		if (ROUTING_RULE_FILENAMES.contains(path.getFileName().toString()))
			return "";
		return path.getFileName().toString();
	}

	/**
	 * Renders one rule as immediate or lazy context.
	 *
	 * @param ownerRoot a non-null rule-source owner directory. For a bundled rule, it is the CAT installation directory
	 *   that replaces each {@link #PLUGIN_ROOT_DIRECTIVE} in the rule's context.
	 * @param file a non-null rule file
	 * @param ruleRoot the source root that bounds included rules
	 * @param root the source kind that contains {@code file}
	 * @param audience the recipient whose rules are loaded
	 * @param copies the writer whose copies of the rules the context names, or {@code null} if the context names the
	 *   rules themselves
	 * @return the rule's dependency metadata and context block
	 * @throws IOException if the rule is not a regular file, is too large, or has invalid content
	 */
	private Rule render(Path ownerRoot, Path file, Path ruleRoot, RuleRoot root, RuleAudience audience,
		RuleCopyWriter copies) throws IOException
	{
		String content = readRule(ownerRoot, file, root);
		String path = rulePath(ownerRoot, file, ruleRoot, root);
		Frontmatter frontmatter = frontmatter(content, path);
		if (!matches(frontmatter, path, audience))
			return null;
		JsonNode paths = null;
		if (frontmatter != null)
			paths = frontmatter.metadata().get("paths");
		if (paths == null)
		{
			String injected = renderBody(ownerRoot, frontmatter, content, file, ruleRoot, root, copies);
			return new Rule(path, displayPath(ownerRoot, file, root), file, root, true, dependencies(frontmatter, path),
				injected);
		}
		if (!paths.isArray())
			throw new IOException("Invalid paths frontmatter: " + path);
		if (!dependencies(frontmatter, path).isEmpty())
			throw new IOException("Path-scoped rule cannot declare depends-on: " + path);
		List<String> globs = new ArrayList<>();
		for (JsonNode glob : paths)
		{
			if (!glob.isString() || glob.asString().isBlank())
				throw new IOException("Invalid paths frontmatter: " + path);
			globs.add(glob.asString());
		}
		String loadedRule = file.toAbsolutePath().normalize().toString();
		if (copies != null && root != RuleRoot.PLUGIN)
			loadedRule = copies.copyOf(file, root).map(Path::toString).orElse(loadedRule);
		return new Rule(path, displayPath(ownerRoot, file, root), file, root, false, List.of(),
			pathScopedInstruction(loadedRule, globs));
	}

	/**
	 * Reads a bounded regular rule file.
	 *
	 * @param ownerRoot the rule-source owner directory
	 * @param file the rule file
	 * @param root the source kind
	 * @return the UTF-8 rule content
	 * @throws IOException if the file is unavailable, symbolic, or too large
	 */
	private static String readRule(Path ownerRoot, Path file, RuleRoot root) throws IOException
	{
		if (Files.isSymbolicLink(file))
		{
			throw new IOException("CAT rule must be a regular file, not a symbolic link: " +
				displayPath(ownerRoot, file, root) +
				". Replace the symbolic link with a regular Markdown rule file inside the rule root.");
		}
		if (!Files.isRegularFile(file, NOFOLLOW_LINKS))
		{
			throw new IOException("CAT rule must be a regular file: " + displayPath(ownerRoot, file, root) +
				". Replace it with a regular Markdown rule file inside the rule root.");
		}
		if (Files.size(file) > MAXIMUM_RULE_BYTES)
			throw new IOException("CAT rule is too large: " + displayPath(ownerRoot, file, root));
		return Files.readString(file, UTF_8);
	}

	/**
	 * Renders a rule's body using the same includes and references as injected session context.
	 *
	 * @param ownerRoot the rule-source owner directory
	 * @param frontmatter the optional parsed metadata
	 * @param content the complete source text
	 * @param file the rule file
	 * @param ruleRoot the source root that bounds included rules
	 * @param root the source kind
	 * @param copies the writer whose copies of the rules that the body names replace those rules' own paths, or
	 *   {@code null} if the body names the rules themselves
	 * @return the rendered rule body
	 * @throws IOException if direct includes cannot be expanded
	 */
	private String renderBody(Path ownerRoot, Frontmatter frontmatter, String content, Path file, Path ruleRoot,
		RuleRoot root, RuleCopyWriter copies) throws IOException
	{
		String body = content;
		if (frontmatter != null)
			body = frontmatter.body();
		String injected = injectedBody(null,
			expandDirectIncludes(body, file, ruleRoot, root, new HashSet<>(), copies), file, ruleRoot, root, copies);
		if (root == RuleRoot.PLUGIN)
		{
			Path pluginRoot = ownerRoot.toAbsolutePath().normalize();
			injected = replaceDirectory(injected, POSIX_PLUGIN_PATH_DIRECTIVE_PATH, pluginRoot, ShellQuoting::posix);
			injected = replaceDirectory(injected, POWERSHELL_PLUGIN_PATH_DIRECTIVE_PATH, pluginRoot,
				ShellQuoting::powerShell);
			injected = replaceDirectory(injected, PLUGIN_ROOT_DIRECTIVE_PATH, pluginRoot);
		}
		return resolveVariables(injected, file, new LinkedHashMap<>());
	}

	/**
	 * Replaces each stand-in for a directory, together with the slash-separated names that follow it, with the path
	 * that they name in the platform's form. A bundled rule is written once for every platform, while a path that
	 * starts at a root names a file on one machine, so it keeps that machine's form.
	 *
	 * @param text the rendered text
	 * @param standIn matches the stand-in, capturing the {@code /}-prefixed names that follow it
	 * @param directory the absolute directory that the stand-in names
	 * @return the text with each stand-in replaced
	 */
	private static String replaceDirectory(String text, Pattern standIn, Path directory)
	{
		return replaceDirectory(text, standIn, directory, UnaryOperator.identity());
	}

	/**
	 * Replaces each stand-in for a directory, together with the slash-separated names that follow it, with the path
	 * that they name in the platform's form, written the way that {@code format} writes it. A stand-in whose names are
	 * not a valid path on the running operating system, such as one with a NUL character, stays as written.
	 *
	 * @param text the rendered text
	 * @param standIn matches the stand-in, capturing the {@code /}-prefixed names that follow it
	 * @param directory the absolute directory that the stand-in names
	 * @param format returns the text that replaces a path, such as the path quoted for a shell
	 * @return the text with each stand-in replaced
	 */
	private static String replaceDirectory(String text, Pattern standIn, Path directory, UnaryOperator<String> format)
	{
		Matcher matcher = standIn.matcher(text);
		StringBuilder result = new StringBuilder(text.length());
		while (matcher.find())
		{
			Path path = directory;
			try
			{
				for (String name : matcher.group(1).split("/"))
				{
					if (!name.isEmpty())
						path = path.resolve(name);
				}
			}
			catch (InvalidPathException _)
			{
				continue;
			}
			matcher.appendReplacement(result, Matcher.quoteReplacement(format.apply(path.toString())));
		}
		matcher.appendTail(result);
		return result.toString();
	}

	/**
	 * Returns a dependency-first ordering that otherwise preserves directory and filename order.
	 *
	 * @param rules the discovered rules
	 * @return the rules in injection order
	 * @throws IOException if a dependency is missing or cyclic
	 */
	private static List<Rule> ordered(List<Rule> rules) throws IOException
	{
		Map<String, Rule> byPath = new HashMap<>();
		for (Rule rule : rules)
		{
			if (rule.direct())
				byPath.put(rule.path(), rule);
		}

		List<Rule> result = new ArrayList<>();
		Set<String> visiting = new HashSet<>();
		Set<String> visited = new HashSet<>();
		for (Rule rule : rules)
			addWithDependencies(rule, byPath, visiting, visited, result);
		return result;
	}

	/**
	 * Adds a rule after recursively adding every declared dependency.
	 *
	 * @param rule the rule to add
	 * @param byPath rules indexed by their source paths
	 * @param visiting paths in the current dependency chain
	 * @param visited paths already added to {@code result}
	 * @param result ordered rules
	 * @throws IOException if a dependency is missing or cyclic
	 */
	private static void addWithDependencies(Rule rule, Map<String, Rule> byPath, Set<String> visiting,
		Set<String> visited, List<Rule> result) throws IOException
	{
		if (visited.contains(rule.path()))
			return;
		if (!visiting.add(rule.path()))
			throw new IOException("Cyclic rule dependency: " + rule.displayPath());
		for (String dependency : rule.dependencies())
		{
			String dependencyPath = resolveDependency(rule, dependency);
			Rule prerequisite = byPath.get(dependencyPath);
			if (prerequisite == null)
			{
				throw new IOException("Rule dependency is not available: " + rule.displayPath() + " depends on " +
					dependency);
			}
			addWithDependencies(prerequisite, byPath, visiting, visited, result);
		}
		visiting.remove(rule.path());
		visited.add(rule.path());
		result.add(rule);
	}

	/**
	 * Resolves one dependency relative to its declaring rule without allowing it to leave that rule's source root.
	 *
	 * @param rule the rule that declares the dependency
	 * @param dependency the declared relative dependency path
	 * @return the source-root-relative dependency path
	 * @throws IOException if the dependency is absolute or leaves the declaring rule's source root
	 */
	private static String resolveDependency(Rule rule, String dependency) throws IOException
	{
		Path declaredPath = Path.of(dependency);
		if (PortablePaths.isRooted(declaredPath))
			throw new IOException("Rule dependency must be relative: " + rule.displayPath() + " depends on " + dependency);
		Path resolvedPath = Path.of(rule.path()).getParent().resolve(declaredPath).normalize();
		String resolved = resolvedPath.toString().replace(resolvedPath.getFileSystem().getSeparator(), "/");
		if (!resolved.equals(rule.root().path()) && !resolved.startsWith(rule.root().path() + "/"))
		{
			throw new IOException("Rule dependency leaves its source root: " + rule.displayPath() + " depends on " +
				dependency);
		}
		return resolved;
	}

	/**
	 * Reads optional {@code depends-on} metadata.
	 *
	 * @param frontmatter parsed rule frontmatter, if present
	 * @param path the rule source path
	 * @return declared prerequisite source paths
	 * @throws IOException if the metadata is malformed
	 */
	private static List<String> dependencies(Frontmatter frontmatter, String path) throws IOException
	{
		if (frontmatter == null)
			return List.of();
		JsonNode dependencies = frontmatter.metadata().get("depends-on");
		if (dependencies == null)
			return List.of();
		if (!dependencies.isArray())
			throw new IOException("Invalid depends-on frontmatter: " + path);
		List<String> result = new ArrayList<>();
		for (JsonNode dependency : dependencies)
		{
			if (!dependency.isString() || dependency.asString().isBlank())
				throw new IOException("Invalid depends-on frontmatter: " + path);
			result.add(dependency.asString());
		}
		return List.copyOf(result);
	}

	/**
	 * Indicates whether rule frontmatter addresses the current recipient.
	 *
	 * @param frontmatter parsed rule frontmatter, if present
	 * @param path the rule source path
	 * @param audience the current recipient
	 * @return {@code true} if the rule applies
	 * @throws IOException if {@code agents} metadata is malformed
	 */
	private static boolean matches(Frontmatter frontmatter, String path, RuleAudience audience) throws IOException
	{
		if (frontmatter == null)
			return true;
		JsonNode agents = frontmatter.metadata().get("agents");
		if (agents == null)
			return true;
		if (!agents.isArray() || agents.isEmpty())
			throw new IOException("Invalid agents frontmatter: " + path);
		boolean allSubagents = false;
		boolean namedSubagent = false;
		boolean namesRecipient = false;
		// The loop reads every entry even after one names the recipient: returning there would accept an invalid list
		// for that recipient and refuse it for the others.
		for (JsonNode agent : agents)
		{
			if (!agent.isString() || agent.asString().isBlank())
				throw new IOException("Invalid agents frontmatter: " + path);
			String name = agent.asString().strip();
			if (name.equals("main"))
			{
				if (audience.main())
					namesRecipient = true;
				continue;
			}
			if (name.equals("subagents"))
			{
				allSubagents = true;
				continue;
			}
			namedSubagent = true;
			if (!audience.main() && name.equals(audience.agentType()))
				namesRecipient = true;
		}
		if (allSubagents && namedSubagent)
			throw new IOException("Invalid agents frontmatter: " + path +
				" must not combine subagents with named subagent types");
		boolean addressesAllSubagents = !audience.main() && allSubagents;
		return namesRecipient || addressesAllSubagents;
	}

	/**
	 * Removes source-only design goals and comments, and trailing line breaks, from injected rule content. Project
	 * rules reach this point without passing through the plugin build, which removes them from plugin rules.
	 *
	 * @param frontmatter parsed rule frontmatter, if present
	 * @param content a non-null rule body
	 * @param file the direct rule's source file
	 * @param ruleRoot the rule tree that bounds available lazy rules
	 * @param root the source kind of {@code ruleRoot}
	 * @param copies the writer whose copies of the project and user rules that the content names replace those rules' own
	 *   paths, or {@code null} if the content names the rules themselves
	 * @return the rule content to inject
	 * @throws IOException if the content contains a comment that never ends
	 */
	private static String injectedBody(Frontmatter frontmatter, String content, Path file, Path ruleRoot,
		RuleRoot root, RuleCopyWriter copies) throws IOException
	{
		String body = content;
		if (frontmatter != null)
			body = frontmatter.body();
		String withoutDesignGoals = SourceOnlyContent.remove(body, file.toString());
		int end = withoutDesignGoals.length();
		while (end > 0 && (withoutDesignGoals.charAt(end - 1) == '\n' || withoutDesignGoals.charAt(end - 1) == '\r'))
			--end;
		return resolveLazyRuleReferences(withoutDesignGoals.substring(0, end), file, ruleRoot, root, copies);
	}

	/**
	 * Expands source-only Markdown bodies referenced by a direct rule.
	 * <p>
	 * This is performed at runtime because project rules can contain {@code cat:include} directives and do not exist when
	 * the plugin artifact is built.
	 *
	 * @param content the direct rule body without its frontmatter
	 * @param file the file that contains {@code content}
	 * @param ruleRoot the source-root boundary for included files
	 * @param root the source kind of {@code ruleRoot}
	 * @param expanding files in the active include chain
	 * @param copies the writer whose copies of the project and user rules that the included Markdown names replace those
	 *   rules' own paths, or {@code null} if it names the rules themselves
	 * @return the expanded rule body
	 * @throws IOException if an include is ambiguous, unsafe, cyclic, or unreadable
	 */
	private String expandDirectIncludes(String content, Path file, Path ruleRoot, RuleRoot root, Set<Path> expanding,
		RuleCopyWriter copies) throws IOException
	{
		Path normalized = file.normalize();
		if (!expanding.add(normalized))
			throw new IOException("Cyclic direct rule include: " + normalized);
		Matcher matcher = MarkdownIncludes.DIRECTIVE.matcher(content);
		StringBuffer result = new StringBuffer(content.length());
		while (matcher.find())
		{
			Path included = resolveInclude(file, matcher.group(1), ruleRoot);
			if (Files.size(included) > MAXIMUM_RULE_BYTES)
				throw new IOException("Direct rule include is too large: " + included);
			String includedContent = Files.readString(included, UTF_8);
			Frontmatter includedFrontmatter = frontmatter(includedContent, included.toString());
			if (includedFrontmatter != null)
			{
				throw new IOException("Direct rule include must name source-only Markdown without frontmatter: " +
					included);
			}
			String expanded = expandDirectIncludes(includedContent, included, ruleRoot, root, expanding, copies);
			expanded = injectedBody(null, expanded, included, ruleRoot, root, copies);
			matcher.appendReplacement(result, Matcher.quoteReplacement(expanded));
		}
		matcher.appendTail(result);
		expanding.remove(normalized);
		return result.toString();
	}

	/**
	 * Resolves the target of a direct rule's include, naming the current platform's folder in place of
	 * {@link MarkdownIncludes#PLATFORM_PLACEHOLDER}.
	 *
	 * @param file the file that declares the include
	 * @param target the include's relative target path
	 * @param ruleRoot the source-root boundary for included files
	 * @return the regular included file
	 * @throws IOException if the target is unavailable, symbolic, or outside {@code ruleRoot}
	 */
	private Path resolveInclude(Path file, String target, Path ruleRoot) throws IOException
	{
		String fragments;
		if (platform.isWindows())
			fragments = WINDOWS_FRAGMENTS;
		else
			fragments = POSIX_FRAGMENTS;
		return MarkdownIncludes.resolve(file, target.replace(MarkdownIncludes.PLATFORM_PLACEHOLDER, fragments),
			"Direct rule include", ruleRoot);
	}

	/**
	 * Replaces a direct rule's references to included rules with paths that remain usable after its source location is
	 * removed from injected context.
	 * <p>
	 * A bundled rule's reference is rendered below {@code ${CAT_PLUGIN_ROOT}/rules}, because the injected skill
	 * environment states the plugin directory once. A project or user rule's reference to a project or user rule of its
	 * own rule root is rendered as the absolute path of that rule's copy, which {@code copies} queues for writing; when
	 * {@code copies} is null, it is rendered as the absolute path of the rule itself. A reference that is not a valid
	 * path on the running operating system, such as one with a NUL character, or with a {@code <}, which Windows
	 * rejects, stays as written.
	 *
	 * @param content the injected direct-rule content
	 * @param file the direct rule's source file
	 * @param ruleRoot the rule tree that bounds available lazy rules
	 * @param root the source kind of {@code ruleRoot}
	 * @param copies the writer that copies the project and user rules that {@code content} names, or {@code null}
	 *   if {@code content} names those rules themselves. A rule whose copy failed is named itself.
	 * @return context with resolvable lazy-rule paths
	 */
	private static String resolveLazyRuleReferences(String content, Path file, Path ruleRoot, RuleRoot root,
		RuleCopyWriter copies)
	{
		Matcher matcher = LAZY_RULE_REFERENCE.matcher(content);
		StringBuffer result = new StringBuffer(content.length());
		while (matcher.find())
		{
			if (copies != null && root != RuleRoot.PLUGIN)
			{
				Optional<Path> rule = copies.ruleNamedBy(matcher.group(1), file, root);
				if (rule.isEmpty())
					continue;
				Optional<Path> copy = copies.copyOf(rule.get(), root);
				if (copy.isPresent())
				{
					matcher.appendReplacement(result, Matcher.quoteReplacement("`" + copy.get() + "`"));
					continue;
				}
			}
			Path declared;
			try
			{
				declared = Path.of(matcher.group(1));
			}
			catch (InvalidPathException _)
			{
				continue;
			}
			if (PortablePaths.isRooted(declared))
				continue;
			Path resolved = file.getParent().resolve(declared).normalize();
			if (!resolved.startsWith(ruleRoot) || !Files.isRegularFile(resolved, NOFOLLOW_LINKS))
				continue;
			matcher.appendReplacement(result, Matcher.quoteReplacement("`" + lazyRuleReference(resolved, ruleRoot, root) +
				"`"));
		}
		matcher.appendTail(result);
		return result.toString();
	}

	/**
	 * Renders the path of an included rule for injected context.
	 *
	 * @param rule the normalized included rule
	 * @param ruleRoot the rule tree that contains {@code rule}
	 * @param root the source kind of {@code ruleRoot}
	 * @return {@code ${CAT_PLUGIN_ROOT}/rules/} followed by the rule's slash-separated path below {@code ruleRoot} for a
	 *   bundled rule, otherwise the rule's absolute path
	 */
	private static String lazyRuleReference(Path rule, Path ruleRoot, RuleRoot root)
	{
		if (root != RuleRoot.PLUGIN)
			return rule.toString();
		StringJoiner reference = new StringJoiner("/", "${CAT_PLUGIN_ROOT}/rules/", "");
		for (Path name : ruleRoot.normalize().relativize(rule))
			reference.add(name.toString());
		return reference.toString();
	}

	/**
	 * Parses optional YAML frontmatter.
	 *
	 * @param content non-null rule content
	 * @param path a non-blank project-relative rule path
	 * @return the frontmatter and body, or {@code null}
	 * @throws IOException if the frontmatter is malformed
	 */
	private Frontmatter frontmatter(String content, String path) throws IOException
	{
		assert that(path, "path").isNotBlank().elseThrow();
		if (!content.startsWith("---\n") && !content.startsWith("---\r\n"))
			return null;
		String lineEnding = "\n";
		if (content.startsWith("---\r\n"))
			lineEnding = "\r\n";
		int frontmatterStart = 3 + lineEnding.length();
		String delimiter = lineEnding + "---" + lineEnding;
		int end = content.indexOf(delimiter, frontmatterStart);
		if (end < 0)
			throw new IOException("Unterminated frontmatter: " + path);
		try
		{
			JsonNode result = yamlMapper.readTree(content.substring(frontmatterStart, end));
			if (result == null || !result.isObject())
				throw new IOException("Invalid frontmatter: " + path);
			for (Map.Entry<String, JsonNode> property : result.properties())
			{
				if (!FRONTMATTER_KEYS.contains(property.getKey()))
				{
					throw new IOException("Unknown frontmatter key " + property.getKey() + " in " + path +
						"; rule frontmatter supports agents, depends-on and paths");
				}
			}
			return new Frontmatter(result, content.substring(end + delimiter.length()));
		}
		catch (IllegalArgumentException e)
		{
			throw new IOException("Invalid frontmatter: " + path, e);
		}
	}

	/**
	 * Returns a slash-separated path relative to one source root.
	 *
	 * @param root a non-null source root
	 * @param path a non-null path below the source root
	 * @return the source-root-relative path
	 */
	private static String relative(Path root, Path path)
	{
		return root.relativize(path).toString().replace(path.getFileSystem().getSeparator(), "/");
	}

	/**
	 * Returns the internal source-root-relative identity of a rule.
	 *
	 * @param ownerRoot the directory that owns this rule source
	 * @param file the rule file
	 * @param ruleRoot the root that bounds this source's rule tree
	 * @param root the source kind
	 * @return a source-unique rule identity
	 */
	private static String rulePath(Path ownerRoot, Path file, Path ruleRoot, RuleRoot root)
	{
		assert ownerRoot != null;
		assert ruleRoot != null;
		assert root != null;
		assert file != null;
		if (root == RuleRoot.USER)
			return root.path() + "/" + relative(ruleRoot, file);
		return relative(ownerRoot, file);
	}

	/**
	 * Returns the path a recipient can use to read a rule.
	 *
	 * @param ownerRoot the directory that owns this rule source
	 * @param file the rule file
	 * @param root the source kind
	 * @return a reader-visible path
	 */
	private static String displayPath(Path ownerRoot, Path file, RuleRoot root)
	{
		assert ownerRoot != null;
		assert root != null;
		assert file != null;
		if (root == RuleRoot.USER)
			return file.toAbsolutePath().normalize().toString();
		return relative(ownerRoot, file);
	}

	/**
	 * Writes the copies of the project and user rules that the context of one load sends an agent to lazy load. A copy
	 * lies below the folder's {@code project} or {@code user} folder, at the rule's path relative to its rule root.
	 * <p>
	 * A lazy-loaded project or user rule is a source file that holds content only for CAT's developers, such as
	 * frontmatter, include directives, design goals and rule variables. The copy of a rule holds what
	 * {@link #renderBody} renders for it, which is what the context holds for a rule that it injects. A reference in
	 * the copy to another project or user rule names that rule's copy, the same as the context's references do, and the
	 * references stay as written for bundled rules, for files outside the rule roots, and for the other rule root.
	 * <p>
	 * Rendering a rule queues the rule behind each copy that it names, and {@link #writeQueued()} renders and writes the
	 * queued rules, one after another, until a copy names no rule that is not queued yet.
	 * <p>
	 * <b>Failures:</b> A copy that cannot be rendered or written, such as one whose rule uses an unknown rule variable,
	 * uses a variable whose resolver throws an unchecked exception, or whose file cannot be created, is reported on the
	 * loader's error stream in one line and is unavailable from then on: {@link #copyOf} returns nothing for its rule,
	 * so the context and the other copies name the rule itself. A copy that failed after the context named it makes the
	 * loader render the context again with this writer's unavailable rules. When the rule-copies folder itself cannot be
	 * created or written, {@link #writeQueued()} reports that in one line and stops, and {@link #isFolderUnusable()}
	 * returns {@code true}. Each failure has its own line: a rule whose copy failed and then a folder that cannot be
	 * written give two lines, because the rule's cause and the folder's cause differ.
	 * <p>
	 * <b>Stale copies:</b> A load writes each copy when it runs, which is when a session or a subagent starts, and never
	 * deletes one, because the agents of a session share the folder and a subagent's start must not remove a copy that
	 * another agent reads. A load rewrites the copy of a rule that changed since an earlier load, and leaves a copy whose
	 * content is current untouched. A copy is not updated when its original changes in the middle of a session, because
	 * the project allows no hook that reacts to a tool call, which is when a change could be noticed.
	 * <p>
	 * <b>Thread Safety:</b> This class is not thread-safe. A load uses one writer on one thread.
	 */
	private final class RuleCopyWriter
	{
		private final Path folder;
		private final Path projectRoot;
		private final Path projectRules;
		private final Path userRules;
		private final Map<Path, Path> copyByOriginal = new HashMap<>();
		private final Deque<RuleToCopy> queued = new ArrayDeque<>();
		private final Set<Path> unavailable;
		private boolean newFailure;
		private boolean folderUnusable;

		/**
		 * Creates a writer.
		 *
		 * @param folder        the folder that receives the copies
		 * @param userRulesRoot the optional non-repository rule directory owned by the current user
		 * @param projectRoot   the directory whose {@code .cat/rules} subdirectories are loaded
		 * @param unavailable   the rules whose copies failed in an earlier writer of the same load, which this writer adds
		 *   to when a copy fails
		 */
		private RuleCopyWriter(Path folder, Path userRulesRoot, Path projectRoot, Set<Path> unavailable)
		{
			this.folder = absolute(folder);
			this.projectRoot = absolute(projectRoot);
			this.projectRules = absolute(rulesDirectory(projectRoot));
			if (userRulesRoot == null)
				this.userRules = null;
			else
				this.userRules = absolute(userRulesRoot);
			this.unavailable = unavailable;
		}

		/**
		 * Returns the copy of a rule and queues the rule for writing, unless it is queued already.
		 *
		 * @param original the rule file
		 * @param root     the source kind of the rule, which is not the bundled one
		 * @return the absolute path of the rule's copy, or empty if the rule's copy failed
		 */
		private Optional<Path> copyOf(Path original, RuleRoot root)
		{
			Path file = absolute(original);
			if (unavailable.contains(file))
				return Optional.empty();
			Path copy = copyByOriginal.get(file);
			if (copy == null)
			{
				String sourceFolder;
				if (root == RuleRoot.USER)
					sourceFolder = USER_COPIES;
				else
					sourceFolder = PROJECT_COPIES;
				copy = folder.resolve(sourceFolder).resolve(ruleRoot(root).relativize(file).toString());
				copyByOriginal.put(file, copy);
				queued.add(new RuleToCopy(file, root));
			}
			return Optional.of(copy);
		}

		/**
		 * Returns the rule that a backticked reference names.
		 * <p>
		 * A reference names a rule when it ends in {@code .md} and, written as the referring rule's source writes it,
		 * leads to a regular file inside the referring rule's own rule root: relative to the referring file, or
		 * through {@code ${CAT_PROJECT_ROOT}} from a project rule, or through {@code ${CAT_USER_RULES}} from a user rule.
		 *
		 * @param reference the text between the backticks
		 * @param file      the rule file that holds the reference
		 * @param root      the source kind of {@code file}, which is not the bundled one
		 * @return the absolute, normalized rule file, or empty if the reference names no such rule
		 */
		private Optional<Path> ruleNamedBy(String reference, Path file, RuleRoot root)
		{
			Path ruleRoot = ruleRoot(root);
			String text = expandRootNotation(reference, ruleRoot, root, projectRoot);
			Path declared;
			try
			{
				declared = Path.of(text);
			}
			catch (InvalidPathException _)
			{
				return Optional.empty();
			}
			if (text.equals(reference) && PortablePaths.isRooted(declared))
				return Optional.empty();
			Path resolved = absolute(file).getParent().resolve(declared).normalize();
			if (!resolved.startsWith(ruleRoot) || !Files.isRegularFile(resolved, NOFOLLOW_LINKS))
				return Optional.empty();
			return Optional.of(resolved);
		}

		/**
		 * Renders and writes each queued rule, including the rules that the writing queues. A rule whose copy cannot be
		 * rendered or written, whether the cause is an {@link IOException} or an unchecked exception such as the one that
		 * a rule variable's resolver throws, becomes unavailable and is reported; the writer goes on with the next rule.
		 * It stops, after reporting that, once the rule-copies folder proves unusable. A rule whose copy failed and the
		 * folder's failure are two failures, so the report holds one line for each.
		 */
		private void writeQueued()
		{
			while (!queued.isEmpty() && !folderUnusable)
			{
				RuleToCopy rule = queued.remove();
				String body;
				try
				{
					body = render(rule);
				}
				catch (IOException | RuntimeException e)
				{
					fail(rule, e);
					continue;
				}
				Path copy = copyByOriginal.get(rule.file());
				try
				{
					writeCopy(copy, body);
				}
				catch (IOException | RuntimeException e)
				{
					Optional<IOException> folderFailure = folderFailure();
					if (folderFailure.isPresent())
					{
						folderUnusable = true;
						error.println("CAT: Cannot write the rule copies to " + folder +
							", so the context names the rules themselves: " + describe(folderFailure.get()));
					}
					else
						fail(rule, e);
				}
			}
		}

		/**
		 * Renders the copy of a queued rule.
		 *
		 * @param rule the rule
		 * @return the content of the rule's copy
		 * @throws IOException if the rule is not a regular file, is too large, or has invalid content
		 */
		private String render(RuleToCopy rule) throws IOException
		{
			Path ruleRoot = ruleRoot(rule.root());
			Path ownerRoot;
			if (rule.root() == RuleRoot.USER)
				ownerRoot = userRules;
			else
				ownerRoot = projectRoot;
			String content = readRule(ownerRoot, rule.file(), rule.root());
			Frontmatter frontmatter = frontmatter(content, rulePath(ownerRoot, rule.file(), ruleRoot, rule.root()));
			return renderBody(ownerRoot, frontmatter, content, rule.file(), ruleRoot, rule.root(), this);
		}

		/**
		 * Makes a rule's copy unavailable and reports why.
		 *
		 * @param rule    the rule whose copy failed
		 * @param failure the failure
		 */
		private void fail(RuleToCopy rule, Exception failure)
		{
			unavailable.add(rule.file());
			newFailure = true;
			error.println("CAT: Cannot copy the rule " + rule.file() + ", so the context names the rule itself: " +
				describe(failure));
		}

		/**
		 * Checks whether the rule-copies folder can be created and written.
		 *
		 * @return the failure that shows it cannot, or empty if a file can be created in the folder
		 */
		private Optional<IOException> folderFailure()
		{
			try
			{
				Files.createDirectories(folder);
				Files.delete(Files.createTempFile(folder, "probe-", ".tmp"));
				return Optional.empty();
			}
			catch (IOException e)
			{
				return Optional.of(e);
			}
		}

		/**
		 * Indicates whether a copy failed while this writer wrote the queued rules.
		 *
		 * @return {@code true} if a copy became unavailable, after the context that this writer's load rendered had named
		 *   it
		 */
		private boolean hasNewFailure()
		{
			return newFailure;
		}

		/**
		 * Indicates whether the rule-copies folder cannot be created or written.
		 *
		 * @return {@code true} if {@link #writeQueued()} found the folder unusable
		 */
		private boolean isFolderUnusable()
		{
			return folderUnusable;
		}

		/**
		 * Returns the rule root that holds the rules of one source kind.
		 *
		 * @param root the source kind, which is not the bundled one
		 * @return the absolute rule root
		 */
		private Path ruleRoot(RuleRoot root)
		{
			if (root == RuleRoot.USER)
				return userRules;
			return projectRules;
		}
	}

	/**
	 * Describes a failure on one line.
	 *
	 * @param failure the failure
	 * @return the failure's type and message, with each line break replaced by a space
	 */
	private static String describe(Exception failure)
	{
		return (failure.getClass().getSimpleName() + ": " + failure.getMessage()).replaceAll("\\R+", " ");
	}

	/**
	 * Renders the context of a load from the writer of the rule copies that the context names.
	 *
	 * @param <T> the type of the rendered context
	 */
	@FunctionalInterface
	private interface ContextRenderer<T>
	{
		/**
		 * Renders the context.
		 *
		 * @param copies the writer whose copies of the project and user rules the context names, or {@code null} if the
		 *   context names those rules themselves
		 * @return the rendered context
		 * @throws IOException if a rule that the context injects is invalid
		 */
		T render(RuleCopyWriter copies) throws IOException;
	}

	/**
	 * Writes a copy of a rule to a temporary file in the copy's folder and then moves it over the copy, so that an agent
	 * that reads the copy while the loader writes it reads the old content or the new content, never a part of it. A
	 * copy that already holds the content stays as it is.
	 *
	 * @param copy    the copy's file
	 * @param content the rendered rule
	 * @throws IOException if the copy cannot be written
	 */
	private static void writeCopy(Path copy, String content) throws IOException
	{
		byte[] bytes = content.getBytes(UTF_8);
		if (Files.isRegularFile(copy, NOFOLLOW_LINKS) && Files.size(copy) == bytes.length &&
			Arrays.equals(Files.readAllBytes(copy), bytes))
		{
			return;
		}
		Path folder = copy.getParent();
		Files.createDirectories(folder);
		Path temporary = folder.resolve(copy.getFileName() + "." + UUID.randomUUID() + ".tmp");
		try
		{
			Files.write(temporary, bytes, CREATE_NEW);
			Files.move(temporary, copy, ATOMIC_MOVE);
		}
		finally
		{
			Files.deleteIfExists(temporary);
		}
	}

	private record Frontmatter(JsonNode metadata, String body)
	{
	}

	/**
	 * A project or user rule that a load's writer has yet to copy.
	 *
	 * @param file the absolute, normalized rule file
	 * @param root the source kind of the rule
	 */
	private record RuleToCopy(Path file, RuleRoot root)
	{
	}

	/**
	 * Identifies the agent context that receives a rule.
	 *
	 * @param main indicates whether the recipient is the primary session agent
	 * @param agentType the host-provided subagent type, blank for the primary session agent
	 */
	private record RuleAudience(boolean main, String agentType)
	{
		/**
		 * Returns the primary-session recipient.
		 *
		 * @return the primary-session recipient
		 */
		private static RuleAudience primary()
		{
			return new RuleAudience(true, "");
		}

		/**
		 * Returns one named subagent recipient.
		 *
		 * @param agentType the host-provided subagent type
		 * @return the named subagent recipient
		 */
		private static RuleAudience subagent(String agentType)
		{
			return new RuleAudience(false, agentType);
		}
	}

	private enum RuleRoot
	{
		PLUGIN("rules"),
		USER("user-rules"),
		PROJECT(RULES_DIRECTORY);

		private final String path;

		/**
		 * Creates a rule source root.
		 *
		 * @param path the root's rendered path
		 */
		RuleRoot(String path)
		{
			this.path = path;
		}

		/**
		 * Returns this root's rendered path.
		 *
		 * @return the rendered path
		 */
		private String path()
		{
			return path;
		}
	}

	private record Rule(String path, String displayPath, Path file, RuleRoot root, boolean direct,
		List<String> dependencies, String context)
	{
	}
}
