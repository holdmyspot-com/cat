package com.holdmyspot.cat.distribution.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.installer.activation.HarnessIntegration;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that the installer commands that CAT's update and uninstall rules name fit the permission entries that install
 * adds for each harness: an agent that follows the update rule may run each of its commands, and no session runs an
 * uninstall command that the uninstall rule gives the user.
 */
public final class LifecycleRulesTest
{
	/**
	 * The rule that updates CAT, as the class path names it.
	 */
	private static final String UPDATE_RULE = "rules/include/common/cat-update.md";
	/**
	 * The rule that gives the user the command that removes CAT, as the class path names it.
	 */
	private static final String UNINSTALL_RULE = "rules/include/common/cat-uninstall.md";
	/**
	 * A launcher command that a rule names, with its arguments.
	 */
	private static final Pattern LAUNCHER_COMMAND = Pattern.compile("`<launcher> ([^`]+)`");
	/**
	 * A Codex execution-policy rule and its command prefix.
	 */
	private static final Pattern PREFIX_RULE = Pattern.compile("prefix_rule\\(pattern=(\\[[^]]*]), decision=");
	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public LifecycleRulesTest()
	{
	}

	/**
	 * Supplies each harness whose permission entries to install.
	 *
	 * @return the harness's name
	 */
	@DataProvider
	public Object[][] harnesses()
	{
		return new Object[][]{{"claude"}, {"codex"}};
	}

	/**
	 * Verifies that every installer command that the update rule tells an agent to run matches a permission entry that
	 * install adds for the harness, except a Codex {@code install} command, which matches none because Codex exempts
	 * only the exact latest-update script, so that the harness lets the agent run it. The uninstall commands that the
	 * uninstall rule gives the user match no entry, so that no session runs them outside the sandbox or without asking.
	 *
	 * @param harness the harness whose permission entries to install
	 * @throws IOException if a rule cannot be read or the permission entries cannot be installed
	 */
	@Test(dataProvider = "harnesses")
	public void ruleCommandsMatchPermissionEntries(String harness) throws IOException
	{
		// Requirement: R-I215
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path home = cleanup.add(Files.createTempDirectory("cat-lifecycle-permissions-"));
			// The rules name the launcher as the platform that runs the test does
			Path launcher = home.resolve("plugins/cat/1.0+b0123456789ab/bin/installer");
			String launcherCommand = launcher.toString();
			if (Platform.current().isWindows())
			{
				launcher = launcher.resolveSibling("installer.ps1");
				launcherCommand = "powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File \"" +
					launcher + "\"";
			}
			HarnessIntegration integration = ServiceLoader.load(HarnessIntegration.class).stream().
				map(ServiceLoader.Provider::get).filter(provider -> provider.harness().equals(harness)).findFirst().
				orElseThrow();
			Map<String, String> environment = Map.of("SystemRoot", launcher.getRoot().resolve("bound-system").toString(),
				"PATH", launcher.getRoot().resolve("bound-tools").toString(), "PATHEXT", ".EXE;.CMD");
			Map<String, List<String>> entries = integration.installPermissions(environment, home, launcher,
				new FileReplacer(Platform.current(), () ->
				{
				}, Clock.systemUTC()), recorded ->
				{
				});

			List<String> commands = ruleCommands(UPDATE_RULE, launcherCommand, harness);
			requireThat(commands, "commands").isNotEmpty();
			List<String> exclusions = entries.getOrDefault("settings.json#sandbox.excludedCommands", List.of());
			// Requirement: R-I81
			List<String> uninstallCommands = ruleCommands(UNINSTALL_RULE, launcherCommand, harness);
			requireThat(uninstallCommands, "uninstallCommands").isEqualTo(List.of(
				launcherCommand + " uninstall --harness " + harness,
				launcherCommand + " uninstall --harness " + harness + " --delete-data"));
			for (String command : uninstallCommands)
			{
				for (String suffix : List.of("", " --json"))
				{
					requireThat(exclusions.stream().anyMatch(exclusion -> matches(exclusion, command + suffix)),
						"uninstallExcluded").withContext(command + suffix, "command").isFalse();
					requireThat(isPermitted(command + suffix, entries), "uninstallPermitted").
						withContext(command + suffix, "command").withContext(entries, "entries").isFalse();
				}
			}
			// The agent parses the result, so every command ends with --json, after the operation, where the
			// permission entries still match it
			for (String command : commands)
			{
				requireThat(command, "command").endsWith(" --json").doesNotContain(" --json install").
					doesNotContain(" --json status");
			}
			for (String command : commands)
			{
				if (harness.equals("claude"))
				{
					// A command that the rule runs must be excluded from the sandbox, or the sandbox may block it
					requireThat(exclusions.stream().anyMatch(exclusion -> matches(exclusion, command)),
						"isExcluded").withContext(command, "command").withContext(exclusions, "exclusions").isTrue();
				}
				String operation = command.substring(launcherCommand.length() + 1).split(" ")[0];
				if (harness.equals("codex") && operation.equals("install"))
				{
					// Codex exempts only the exact latest-update script; an install command that the rule names runs
					// with ordinary authorization
					requireThat(isPermitted(command, entries), "isPermitted").withContext(command, "command").
						withContext(entries, "entries").isFalse();
				}
				else
				{
					requireThat(isPermitted(command, entries), "isPermitted").withContext(command, "command").
						withContext(entries, "entries").isTrue();
				}
			}
		}
	}

	/**
	 * Verifies that the update rule names no installer command that holds {@code --switch-environment}, so that no
	 * permission entry lets an agent make the current environment the one that uses the harness home without the
	 * user's approval.
	 *
	 * @throws IOException if the rule cannot be read
	 */
	@Test
	public void updateRuleNamesNoSwitchCommand() throws IOException
	{
		// Requirement: R-I106
		// Requirement: R-I215
		requireThat(ruleCommands(UPDATE_RULE, "<launcher>", "claude").stream().
			anyMatch(command -> command.contains("--switch-environment")), "namesSwitchCommand").isFalse();
	}

	/**
	 * Returns the installer commands that a rule names, as the platform that runs the test spells them.
	 *
	 * @param rule            the class-path name of the rule
	 * @param launcherCommand the text that runs the installer launcher
	 * @param harness         the harness identifier that replaces {@code <h>}
	 * @return the commands, in the order that the rule names them
	 * @throws IOException if the rule cannot be read
	 */
	private static List<String> ruleCommands(String rule, String launcherCommand, String harness) throws IOException
	{
		List<String> commands = new ArrayList<>();
		Matcher matcher = LAUNCHER_COMMAND.matcher(read(rule));
		while (matcher.find())
		{
			String command = launcherCommand + " " + matcher.group(1).replace("<h>", harness).replace("<tag>", "v1.1");
			if (!commands.contains(command))
				commands.add(command);
		}
		return commands;
	}

	/**
	 * Reads the one class-path copy of a rule.
	 *
	 * @param rule the class-path name of the rule
	 * @return the rule's text
	 * @throws IOException if the class path holds no copy or more than one, or the rule cannot be read
	 */
	private static String read(String rule) throws IOException
	{
		List<URL> locations = new ArrayList<>(Collections.list(
			LifecycleRulesTest.class.getClassLoader().getResources(rule)));
		requireThat(locations, rule).size().isEqualTo(1);
		try (InputStream in = locations.getFirst().openStream())
		{
			return new String(in.readAllBytes(), UTF_8);
		}
	}

	/**
	 * Returns whether a permission entry that a harness integration installed matches a command.
	 *
	 * @param command the command, with single spaces between its tokens
	 * @param entries the installed entries, as {@link HarnessIntegration#installPermissions} returns them
	 * @return true if Claude Code would run the command outside its sandbox or allow it without a prompt, or a Codex
	 * 	rule's prefix matches it
	 * @throws IOException if a Codex rule's pattern is malformed
	 */
	private static boolean isPermitted(String command, Map<String, List<String>> entries) throws IOException
	{
		for (Map.Entry<String, List<String>> setting : entries.entrySet())
		{
			for (String entry : setting.getValue())
			{
				boolean permitted = switch (setting.getKey())
				{
					case "settings.json#sandbox.excludedCommands" -> matches(entry, command);
					case "settings.json#permissions.allow" -> allows(entry, command);
					case "rules/cat-installer.rules#" -> hasPrefixRule(entry, command);
					default -> throw new AssertionError("Unknown permission setting: " + setting.getKey());
				};
				if (permitted)
					return true;
			}
		}
		return false;
	}

	/**
	 * Returns whether a Claude Code permission rule allows a command.
	 *
	 * @param rule    the rule, {@code Bash(<command>)} or {@code Bash(<prefix> *)}
	 * @param command the command
	 * @return true if the rule names the command or a prefix of it followed by more arguments
	 */
	private static boolean allows(String rule, String command)
	{
		return matches(rule.substring("Bash(".length(), rule.length() - 1), command);
	}

	/**
	 * Returns whether a Claude Code command pattern matches a command.
	 *
	 * @param pattern the pattern, a command or {@code <prefix> *}, in whose prefix a backslash makes the character
	 *                that follows it literal
	 * @param command the command
	 * @return true if the pattern names the command or a prefix of it followed by more arguments
	 */
	private static boolean matches(String pattern, String command)
	{
		if (pattern.endsWith(" *"))
		{
			String prefix = pattern.substring(0, pattern.length() - 1).replaceAll("\\\\(.)", "$1");
			return command.startsWith(prefix) && command.length() > prefix.length();
		}
		return pattern.equals(command);
	}

	/**
	 * Returns whether a Codex execution-policy file holds a rule whose prefix matches a command.
	 *
	 * @param rules   the file's content
	 * @param command the command
	 * @return true if the tokens of a rule's pattern start the command's tokens, without the double quotes that the
	 * 	shell removes
	 * @throws IOException if a rule's pattern is malformed
	 */
	private static boolean hasPrefixRule(String rules, String command) throws IOException
	{
		List<String> tokens = new ArrayList<>();
		for (String token : command.split(" "))
		{
			if (token.length() >= 2 && token.startsWith("\"") && token.endsWith("\""))
				tokens.add(token.substring(1, token.length() - 1));
			else
				tokens.add(token);
		}
		Matcher matcher = PREFIX_RULE.matcher(rules);
		while (matcher.find())
		{
			List<String> pattern = new ArrayList<>();
			for (JsonNode token : MAPPER.readTree(matcher.group(1)))
				pattern.add(token.stringValue());
			if (tokens.size() >= pattern.size() && tokens.subList(0, pattern.size()).equals(pattern))
				return true;
		}
		return false;
	}
}
