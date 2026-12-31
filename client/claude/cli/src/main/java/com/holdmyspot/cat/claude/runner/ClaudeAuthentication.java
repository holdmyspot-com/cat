package com.holdmyspot.cat.claude.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.holdmyspot.cat.claude.credential.ClaudeCredentialFile;
import com.holdmyspot.cat.claude.credential.CredentialRefusedException;
import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessRunnerOptions;
import com.holdmyspot.cat.common.runner.SecretFile;
import com.holdmyspot.cat.common.runner.SessionCommandLimits;
import com.holdmyspot.cat.common.runner.SourceHome;
import com.holdmyspot.cat.common.runner.policy.ApprovedKeyHelperPrograms;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.CommandPaths;
import com.holdmyspot.cat.common.runner.policy.ParentPolicy;
import com.holdmyspot.cat.common.runner.policy.PolicyRefusal;
import com.holdmyspot.cat.common.runner.policy.RealPaths;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import com.holdmyspot.cat.common.runner.policy.ShellCommand;
import com.holdmyspot.cat.common.runner.policy.SubfolderFileCheck;
import com.holdmyspot.cat.common.runner.policy.UnsandboxedCommandCheck;
import com.holdmyspot.cat.common.runner.policy.WildcardNames;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The Claude authentication that a nested session takes from a source home, as the user's own Claude Code in that home
 * would authenticate. Its parts are the {@code apiKeyHelper} and the {@code env} entries {@code ANTHROPIC_BASE_URL},
 * {@code ANTHROPIC_AUTH_TOKEN}, {@code ANTHROPIC_API_KEY} and {@code CLAUDE_CODE_OAUTH_TOKEN} of the
 * {@code settings.json} of the source home's Claude folder, and CAT's credential file, as {@link ClaudeCredentialFile}
 * reads it. The runner chooses the one credential that the session receives by Claude Code's own order, with CAT's
 * credential file in the place of the stored login: {@code ANTHROPIC_AUTH_TOKEN}, then {@code ANTHROPIC_API_KEY},
 * then {@code apiKeyHelper}, then {@code CLAUDE_CODE_OAUTH_TOKEN}, then CAT's credential file.
 * <p>
 * A chosen token reaches the session's Claude Code only through the session's key file, which the one
 * {@code apiKeyHelper} of the session's settings prints with {@code cat}; no token is in the Claude process's
 * environment, in a settings file or on a command line, so the commands and hooks that Claude Code starts inherit none.
 * A chosen helper is copied into the session's settings, wrapped to run with the source home as its home folder. The
 * base URL goes into the Claude process's environment. A login that Claude Code's {@code /login} stores is never
 * shared, copied or read: the session's Claude Code keeps its own login store, the session's new and empty Claude
 * folder, so sessions never refresh, write or replace the user's login. Nothing else of the source home reaches the
 * session.
 * <p>
 * Claude Code runs the session's {@code apiKeyHelper} outside every sandbox, so every launch passes its authentication
 * through {@link #withTrustedHelper} before the session's settings receive the helper. When a session that the check
 * covers has a sandbox, the helper runs {@code cat}, or {@code env} and {@code sh}, by the absolute paths that the
 * runner's {@code PATH} leads to, so that a program of the same name in a folder that a launch adds to the session's
 * {@code PATH} does not replace them.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class ClaudeAuthentication
{
	/**
	 * The name of the Claude folder in a home folder.
	 */
	public static final String FOLDER = ".claude";
	/**
	 * The variable with which Claude Code moves its folder away from the home folder.
	 */
	public static final String FOLDER_VARIABLE = "CLAUDE_CONFIG_DIR";
	/**
	 * The variables that select a session's credential or the login store that its Claude Code reads. Only the source
	 * home's files decide the credential, and the session's Claude Code keeps its own login store: the session's Claude
	 * process receives none of the runner's own values.
	 */
	public static final Set<String> CREDENTIAL_VARIABLES = Set.of("ANTHROPIC_API_KEY", "ANTHROPIC_AUTH_TOKEN",
		"ANTHROPIC_BASE_URL", "CLAUDE_CODE_OAUTH_TOKEN", "CLAUDE_SECURESTORAGE_CONFIG_DIR");
	/**
	 * The settings file of a Claude folder.
	 */
	private static final String SETTINGS = "settings.json";
	/**
	 * The setting that names a command that prints an API key.
	 */
	private static final String HELPER = "apiKeyHelper";
	/**
	 * The settings that name a command for a credential: one that prints a key, a credential or request headers, or that
	 * renews a login. Claude Code runs each command itself, outside every sandbox.
	 */
	private static final List<String> CREDENTIAL_COMMANDS = List.of(HELPER, "awsAuthRefresh", "awsCredentialExport",
		"gcpAuthRefresh", "otelHeadersHelper", "proxyAuthHelper", "customHeadersHelper");
	/**
	 * The entries of {@link #CREDENTIAL_COMMANDS} whose value Claude Code documents as a shell command or as a program's
	 * path, which may hold a space.
	 */
	private static final Set<String> PATH_SETTINGS = Set.of("otelHeadersHelper", "customHeadersHelper");
	/**
	 * The {@code env} entry that sets how long Claude Code keeps the key that {@link #HELPER} printed.
	 */
	private static final String HELPER_LIFETIME = "CLAUDE_CODE_API_KEY_HELPER_TTL_MS";
	/**
	 * The {@code env} entry that names the base URL to which Claude Code sends its requests.
	 */
	private static final String BASE_URL = "ANTHROPIC_BASE_URL";
	/**
	 * The {@code env} entry of a bearer token, which Claude Code ranks first.
	 */
	private static final String AUTH_TOKEN = "ANTHROPIC_AUTH_TOKEN";
	/**
	 * The {@code env} entry of an API key, which Claude Code ranks after {@link #AUTH_TOKEN}.
	 */
	private static final String API_KEY = "ANTHROPIC_API_KEY";
	/**
	 * The {@code env} entry of a subscription's OAuth token, which Claude Code ranks after {@link #HELPER}.
	 */
	private static final String OAUTH_TOKEN = "CLAUDE_CODE_OAUTH_TOKEN";
	/**
	 * The {@code env} entries of a token. A settings file that sets one holds a secret.
	 */
	private static final List<String> TOKEN_VARIABLES = List.of(AUTH_TOKEN, API_KEY, OAUTH_TOKEN);
	/**
	 * The {@code env} entries that select a credential that the runner does not copy, a cloud provider or a profile.
	 * A source that sets one is refused: the session would otherwise bill another credential than the user's own Claude
	 * Code.
	 */
	private static final List<String> UNCOPIED_CREDENTIALS = List.of("CLAUDE_CODE_USE_BEDROCK",
		"CLAUDE_CODE_USE_VERTEX", "CLAUDE_CODE_USE_FOUNDRY", "ANTHROPIC_PROFILE");
	/**
	 * The {@code claude-credential} launcher, relative to the plugin folder, which saves CAT's credential file.
	 */
	private static final Path CREDENTIAL_LAUNCHER = Path.of("bin/claude-credential");
	/**
	 * The name of the key file in a session's Claude folder.
	 */
	private static final String KEY_FILE = "cat-api-key";
	/**
	 * The name that the record of a harness home's authentication gives its one part, the login that the folder holds.
	 */
	private static final String HARNESS_HOME_PART = "harness-home";
	/**
	 * The size of the largest settings file that is read.
	 */
	private static final int MAXIMUM_SETTINGS_BYTES = 1_048_576;
	/**
	 * What a user does about a helper that CAT does not accept, as the start of the last sentence of a refusal. It tells
	 * the user to name each file that holds a secret as an argument of the script, because CAT neither checks a file that
	 * only the script names nor keeps a sandboxed session from reading it.
	 */
	private static final String SCRIPT_RECOVERY = "Move the logic into one script file, name that file by its absolute " +
		"path, and pass it each file that holds a secret as an argument";
	private final SourceHome source;
	private final Path settings;
	private final String baseUrl;
	/**
	 * The name of the part that Claude Code's order selects.
	 */
	private final String selected;
	/**
	 * The selected token, which only the session's key file receives, or {@code null} if the source's helper is
	 * selected.
	 */
	private final String token;
	/**
	 * The commands that a check covers and that the session's settings receive: the source's {@code apiKeyHelper} when
	 * Claude Code's order selects it, or the {@link #CREDENTIAL_COMMANDS} of a harness home's settings once taken for a
	 * check. A harness home for which this is empty leaves its commands to Claude Code.
	 */
	private final List<CredentialCommand> commands;
	/**
	 * The {@link #CREDENTIAL_COMMANDS} of a harness home's own settings while no check covers them. The session's Claude
	 * Code then runs them from those settings, as the user's own Claude Code does.
	 */
	private final List<CredentialCommand> harnessCommands;
	/**
	 * The programs that the session's credential commands run.
	 */
	private final HelperPrograms programs;
	/**
	 * The runner's {@code PATH}, as a POSIX shell reads it, if a session that a check of the commands covers has a
	 * sandbox: the commands then run with it, and the session's settings name {@code cat}, {@code env} and {@code sh} by
	 * their absolute paths. {@code null} otherwise: the commands then run with the {@code PATH} of the session's Claude
	 * process, and the settings name these programs without a folder.
	 */
	private final String helperPath;
	private final String helperLifetime;
	private final String modelHost;
	private final List<Path> secretFiles;
	private final List<Path> sourceFiles;
	/**
	 * The files that the runner reads from a home that the launch names, whether or not they exist.
	 */
	private final List<Path> sourceHomeFiles;
	/**
	 * The files of the source home or the harness home that the session and every session that it requests must not
	 * read.
	 */
	private final List<Path> deniedFiles;
	/**
	 * The files that hold a secret which a command of {@link #commands} names by relative paths in the folders that
	 * {@link #withTrustedHelper} received. The session's project holds copies of them, which
	 * {@link #findRelativeSecrets} finds.
	 */
	private final List<Path> relativeSecrets;
	/**
	 * The files of the source home or the harness home that can hold a login, of which the session's project needs no
	 * copy: of a source home, those of both harnesses. A file that does not exist is listed too.
	 */
	private final List<Path> folderLoginFiles;

	/**
	 * Creates authentication.
	 *
	 * @param source           the source home
	 * @param settings         the settings file of the source home's Claude folder
	 * @param baseUrl          the source's {@code ANTHROPIC_BASE_URL}, or {@code null} if it sets none
	 * @param selected         the name of the part that Claude Code's order selects
	 * @param token            the selected token, or {@code null} if the source's helper is selected
	 * @param commands         the source's {@code apiKeyHelper} when it is selected, or no command
	 * @param harnessCommands  the credential commands of a harness home's settings
	 * @param helperLifetime   the source's {@code CLAUDE_CODE_API_KEY_HELPER_TTL_MS} when the helper is selected, or
	 *                         {@code null}
	 * @param programs         the programs of the session's credential commands
	 * @param modelHost        the host of the session's model provider
	 * @param secretFiles      the source files that hold a secret
	 * @param sourceFiles      the source files that the runner reads
	 * @param sourceHomeFiles  the files that the runner reads from a home that the launch names
	 * @param deniedFiles      the files that the session and every session that it requests must not read
	 * @param folderLoginFiles the files of the source home or the harness home, and of the runner's own home and
	 *                         harness folders, that can hold a login
	 */
	private ClaudeAuthentication(SourceHome source, Path settings, String baseUrl, String selected, String token,
		List<CredentialCommand> commands, List<CredentialCommand> harnessCommands, String helperLifetime,
		HelperPrograms programs, String modelHost, List<Path> secretFiles, List<Path> sourceFiles,
		List<Path> sourceHomeFiles, List<Path> deniedFiles, List<Path> folderLoginFiles)
	{
		this.source = source;
		this.settings = settings;
		this.baseUrl = baseUrl;
		this.selected = selected;
		this.token = token;
		this.commands = commands;
		this.harnessCommands = harnessCommands;
		this.helperLifetime = helperLifetime;
		this.programs = programs;
		this.helperPath = null;
		this.modelHost = modelHost;
		this.secretFiles = secretFiles;
		this.sourceFiles = sourceFiles;
		this.sourceHomeFiles = sourceHomeFiles;
		this.deniedFiles = deniedFiles;
		this.relativeSecrets = List.of();
		this.folderLoginFiles = folderLoginFiles;
	}

	/**
	 * Creates a copy of an authentication for a launch in which a session that a check of the helper covers has a
	 * sandbox.
	 *
	 * @param authentication the authentication
	 * @param helperPath     the runner's {@code PATH}, as a POSIX shell reads it
	 */
	private ClaudeAuthentication(ClaudeAuthentication authentication, String helperPath)
	{
		this.source = authentication.source;
		this.settings = authentication.settings;
		this.baseUrl = authentication.baseUrl;
		this.selected = authentication.selected;
		this.token = authentication.token;
		this.commands = authentication.commands;
		this.harnessCommands = authentication.harnessCommands;
		this.helperLifetime = authentication.helperLifetime;
		this.programs = authentication.programs;
		this.helperPath = helperPath;
		this.modelHost = authentication.modelHost;
		this.secretFiles = authentication.secretFiles;
		this.sourceFiles = authentication.sourceFiles;
		this.sourceHomeFiles = authentication.sourceHomeFiles;
		this.deniedFiles = authentication.deniedFiles;
		this.relativeSecrets = authentication.relativeSecrets;
		this.folderLoginFiles = authentication.folderLoginFiles;
	}

	/**
	 * Creates a copy of an authentication whose launch also reads the files that the helper names by relative paths.
	 *
	 * @param authentication  the authentication
	 * @param relativeFiles   the files
	 * @param relativeSecrets the files among them that the session must not read
	 */
	private ClaudeAuthentication(ClaudeAuthentication authentication, List<Path> relativeFiles,
		List<Path> relativeSecrets)
	{
		this.source = authentication.source;
		this.settings = authentication.settings;
		this.baseUrl = authentication.baseUrl;
		this.selected = authentication.selected;
		this.token = authentication.token;
		this.commands = authentication.commands;
		this.harnessCommands = authentication.harnessCommands;
		this.helperLifetime = authentication.helperLifetime;
		this.programs = authentication.programs;
		this.helperPath = authentication.helperPath;
		this.modelHost = authentication.modelHost;
		this.secretFiles = union(authentication.secretFiles, relativeSecrets);
		this.sourceFiles = union(authentication.sourceFiles, relativeFiles);
		this.sourceHomeFiles = authentication.sourceHomeFiles;
		this.deniedFiles = union(authentication.deniedFiles, relativeSecrets);
		this.relativeSecrets = relativeSecrets;
		this.folderLoginFiles = authentication.folderLoginFiles;
	}

	/**
	 * Creates a copy of a harness home's authentication that holds the credential commands of the folder's settings, to
	 * check them and to give them to the session.
	 *
	 * @param authentication the authentication of the harness home
	 * @param commandFiles   the files that the commands read for the session's credential
	 * @param commandSecrets the files among them that the session must not read
	 */
	private ClaudeAuthentication(ClaudeAuthentication authentication, Set<Path> commandFiles, Set<Path> commandSecrets)
	{
		this.source = authentication.source;
		this.settings = authentication.settings;
		this.baseUrl = authentication.baseUrl;
		this.selected = authentication.selected;
		this.token = authentication.token;
		this.commands = authentication.harnessCommands;
		this.harnessCommands = List.of();
		this.helperLifetime = authentication.helperLifetime;
		this.programs = authentication.programs;
		this.helperPath = authentication.helperPath;
		this.modelHost = authentication.modelHost;
		this.secretFiles = union(authentication.secretFiles, commandSecrets);
		this.sourceFiles = union(authentication.sourceFiles, commandFiles);
		this.sourceHomeFiles = authentication.sourceHomeFiles;
		this.deniedFiles = union(authentication.deniedFiles, commandSecrets);
		this.relativeSecrets = authentication.relativeSecrets;
		this.folderLoginFiles = authentication.folderLoginFiles;
	}

	/**
	 * Returns two lists of files as one.
	 *
	 * @param first  the first list
	 * @param second the second list
	 * @return each file of the lists once, those of {@code first} ahead of the others
	 */
	private static List<Path> union(List<Path> first, Collection<Path> second)
	{
		Set<Path> files = new LinkedHashSet<>(first);
		files.addAll(second);
		return List.copyOf(files);
	}

	/**
	 * Reads the authentication of a launch's source home. The source's Claude folder is {@code .claude} in a home that
	 * the launch names; otherwise it is the folder that the runner's {@code CLAUDE_CONFIG_DIR} names, or else
	 * {@code .claude} in the runner's home folder. CAT's credential file lies in the source home whatever
	 * {@code CLAUDE_CONFIG_DIR} names.
	 * <p>
	 * A source file holds a secret when it is CAT's credential file, the settings file when its {@code env} holds a
	 * token, or a file that the {@code apiKeyHelper} command names by an absolute path or a path under {@code ~/}, which
	 * names the source home. A program that the helper runs and that other users may use is not a source file that holds
	 * a secret, and neither is a file that another user owns and every user may read, as
	 * {@link SecretFile#isPublicFileOfAnotherUser(Path)} finds. {@link #withTrustedHelper} adds the files that the
	 * command names by relative paths.
	 * <p>
	 * Each source file that holds a secret must hold it safely, as {@link SecretFile} decides from its metadata, so that
	 * other users may not read it. A program or script file that the helper runs need not, unless it is CAT's credential
	 * file or a settings file that holds a token.
	 *
	 * @param json        reads the source's settings file
	 * @param options     the launch's choice of source home
	 * @param environment the runner's environment
	 * @param platform    the platform whose home variable names the runner's home folder
	 * @param plugin      the folder of the Claude Code plugin that holds the runner, whose launchers a refusal names
	 * @return the authentication
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if the source home does not exist; if its settings file cannot be parsed; if its
	 *                                 settings select a cloud provider or a profile; if it holds none of the parts, a
	 *                                 login that Claude Code's login command stores alone included; if CAT's
	 *                                 credential file is unusable, as {@link ClaudeCredentialFile#read} decides; if its
	 *                                 base URL names no host; if a source file that must hold its secret safely does not;
	 *                                 or if on Windows {@link CommandPaths#toOpenedName} or
	 *                                 {@link WildcardNames#requireNoMatchingFile} refuses a part of the helper's
	 *                                 command. The reason names the files or the setting and never quotes a secret.
	 * @throws IOException             if a source file cannot be read
	 */
	public static ClaudeAuthentication read(JsonMapper json, AuthenticationOptions options,
		Map<String, String> environment, Platform platform, Path plugin) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(options, "options").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(platform, "platform").isNotNull();
		requireThat(plugin, "plugin").isNotNull();
		SourceHome source = options.sourceHome(environment, platform);
		Path folder = source.folder(FOLDER, FOLDER_VARIABLE, environment);
		Path settings = folder.resolve(SETTINGS);
		JsonNode document = readSettings(json, settings);
		JsonNode env = document.path("env");
		for (String variable : UNCOPIED_CREDENTIALS)
		{
			if (!env.path(variable).isMissingNode() && !env.path(variable).isNull())
			{
				throw new SessionRefusedException("CAT does not start the session: " + settings + " sets env." + variable +
					", which selects a credential that CAT does not copy into a session, so the session would bill " +
					"another credential than the user's own Claude Code. Remove the setting, or name another source " +
					"home with " + AuthenticationOptions.HOME_OPTION + ".");
			}
		}
		Map<String, String> tokens = new LinkedHashMap<>();
		for (String variable : TOKEN_VARIABLES)
		{
			String value = text(env.path(variable));
			if (value != null)
				tokens.put(variable, value);
		}
		String baseUrl = text(env.path(BASE_URL));
		String helper = text(document.path(HELPER));
		String helperLifetime = null;
		if (helper != null)
			helperLifetime = text(env.path(HELPER_LIFETIME));
		Optional<ClaudeCredentialFile> credential;
		try
		{
			credential = ClaudeCredentialFile.read(json, source.directory());
		}
		catch (CredentialRefusedException e)
		{
			throw new SessionRefusedException("CAT does not start the session: " + e.getMessage(), e);
		}
		if (tokens.isEmpty() && helper == null && credential.isEmpty())
		{
			// The refusal gives the fixes without looking for a /login login, which the runner never reads
			throw new SessionRefusedException("CAT does not start the session: the source home " +
				source.directory() + " holds no Claude authentication. The runner read " + settings + ", which sets " +
				"neither " + HELPER + " nor env." + AUTH_TOKEN + ", env." + API_KEY + " or env." + OAUTH_TOKEN +
				", and found no CAT credential file " + ClaudeCredentialFile.path(source.directory()) + ". Sessions do " +
				"not use a login that Claude Code's /login stores. Run claude setup-token and save the token that it " +
				"prints, or save an Anthropic API key or a token that your Claude account issued for sessions, which " +
				"starts with sk-ant-usr, with " + plugin.resolve(CREDENTIAL_LAUNCHER) + " set " +
				AuthenticationOptions.HOME_OPTION + " " + source.directory() + "; or add one of those settings, or " +
				"name another source home with " + AuthenticationOptions.HOME_OPTION + ".");
		}
		String modelHost = modelHost(settings, baseUrl);
		List<Path> credentialFiles = new ArrayList<>();
		if (!tokens.isEmpty())
			credentialFiles.add(settings);
		credential.ifPresent(file -> credentialFiles.add(file.file()));
		List<Path> credentialSources = findCredentialSources(source, credentialFiles, helper, platform);
		List<Path> secretFiles = requireSafeSources(credentialSources, credentialFiles,
			findRunFiles(source, helper, platform));
		Set<Path> sourceFiles = new LinkedHashSet<>();
		if (Files.exists(settings))
			sourceFiles.add(settings);
		sourceFiles.addAll(credentialSources);
		List<Path> sourceHomeFiles = List.of();
		if (source.named())
		{
			// The settings and the credential file are listed even when absent: creating one chooses the credential
			Set<Path> named = new LinkedHashSet<>(List.of(settings, ClaudeCredentialFile.path(source.directory())));
			named.addAll(credentialSources);
			sourceHomeFiles = List.copyOf(named);
		}
		List<Path> folderLoginFiles = SessionCommandLimits.withRunnerLoginFiles(
			SessionCommandLimits.sourceHomeLoginFiles(source, environment, platform), environment, platform);
		Set<Path> deniedFiles = new LinkedHashSet<>(secretFiles);
		deniedFiles.addAll(findExisting(folderLoginFiles));
		String selected = select(tokens, helper);
		String token = tokens.get(selected);
		if (selected.equals(ClaudeCredentialFile.RELATIVE_NAME))
			token = credential.orElseThrow().token();
		List<CredentialCommand> selectedCommands = List.of();
		String selectedLifetime = null;
		if (selected.equals(HELPER))
		{
			selectedCommands = List.of(new CredentialCommand(HELPER, helper));
			selectedLifetime = helperLifetime;
		}
		return new ClaudeAuthentication(source, settings, baseUrl, selected, token, selectedCommands, List.of(),
			selectedLifetime, HelperPrograms.find(environment, platform), modelHost, secretFiles,
			List.copyOf(sourceFiles), sourceHomeFiles, List.copyOf(deniedFiles), folderLoginFiles);
	}

	/**
	 * Requires each file that a session's credential comes from to hold its secret safely.
	 *
	 * @param credentialSources the files that the runner reads or that the helper names
	 * @param credentialFiles   the files among them that hold the runner's own credential
	 * @param runFiles          the files among them that the helper runs as programs or scripts
	 * @return the files that the session must not read
	 * @throws SessionRefusedException if a file does not hold its secret safely
	 * @throws IOException             if a file cannot be read
	 */
	private static List<Path> requireSafeSources(List<Path> credentialSources, List<Path> credentialFiles,
		Set<Path> runFiles) throws IOException
	{
		List<Path> secrets = new ArrayList<>();
		for (Path file : credentialSources)
		{
			Optional<String> problem = Optional.empty();
			if (credentialFiles.contains(file))
				problem = SecretFile.problem(file, SecretFile.read(file));
			else if (!runFiles.contains(file))
				problem = SecretFile.problemAllowingOtherOwners(file);
			if (problem.isPresent())
				throw new SessionRefusedException("CAT does not start the session: " + problem.get());
			// Denying the session's commands a public file, such as a CA bundle, keeps no secret and breaks their TLS
			if (!SecretFile.isPublicFileOfAnotherUser(file))
				secrets.add(file);
		}
		return List.copyOf(secrets);
	}

	/**
	 * Returns the reason that an authentication's evidence names CAT's credential file when the file holds an Anthropic
	 * API key, which the release measurement refuses to run on.
	 *
	 * @param json     reads the credential file
	 * @param evidence the names of the settings and files that a session receives, and their source home
	 * @return the reason, which names the file and the source home and never quotes the key, or empty if the evidence
	 *   does not name CAT's credential file or the file holds a token that is not an API key, such as one that
	 *   {@code claude setup-token} printed
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the file cannot be read or is unusable
	 */
	public static Optional<String> apiKeyFileRefusal(JsonMapper json, AuthenticationEvidence evidence)
		throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(evidence, "evidence").isNotNull();
		if (!evidence.parts().contains(ClaudeCredentialFile.RELATIVE_NAME))
			return Optional.empty();
		try
		{
			Optional<ClaudeCredentialFile> credential = ClaudeCredentialFile.read(json, evidence.home());
			if (credential.isEmpty() || !credential.get().isApiKey())
				return Optional.empty();
		}
		catch (CredentialRefusedException e)
		{
			throw new IOException(e.getMessage(), e);
		}
		return Optional.of("The sessions would use the Anthropic API key in " + ClaudeCredentialFile.RELATIVE_NAME +
			" of " + evidence.home() + ", which is not a Claude login. The release measurement never runs on the " +
			"Claude API key. Run it again with " + AuthenticationOptions.HOME_OPTION + " naming a home whose Claude " +
			"login is a setup token.");
	}

	/**
	 * Returns the authentication of a session that runs in a harness home of the caller's choice. The session's Claude
	 * Code takes its login from that folder, as the user's own Claude Code does, so the runner copies and writes no
	 * credential: the authentication holds no token, because the runner does not read the folder's login. The folder's
	 * own settings decide the model host, as its {@code env.ANTHROPIC_BASE_URL} does for the user's Claude Code. Claude
	 * Code runs the credential commands of those settings itself, unless a requesting session or the session has a
	 * sandbox: {@link #withTrustedHelper} and the launch of such a session then check each command as a source's
	 * {@code apiKeyHelper}. The credential commands are those of {@code apiKeyHelper}, {@code awsAuthRefresh},
	 * {@code awsCredentialExport}, {@code gcpAuthRefresh}, {@code otelHeadersHelper}, {@code proxyAuthHelper} and
	 * {@code customHeadersHelper}. A value of {@code otelHeadersHelper} or {@code customHeadersHelper} that is, as a
	 * whole, the absolute path or path under {@code ~/} of a file runs that file.
	 * <p>
	 * The folder's login and settings files that exist, and those of the runner's own home and harness folders, as
	 * {@link SessionCommandLimits#withRunnerLoginFiles} names them, are denied to the session's commands and file tools,
	 * because the files that hold a login are not theirs to read.
	 *
	 * @param json         reads the folder's settings file
	 * @param harnessHome  the absolute folder that the session uses as its Claude configuration directory
	 * @param environment  the runner's environment, whose {@code PATH} finds the programs that the commands run
	 * @param platform     the platform that the session runs on
	 * @return the authentication
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if the folder's settings file cannot be parsed or its base URL names no host
	 * @throws IOException             if the folder's settings file cannot be read
	 */
	public static ClaudeAuthentication ofHarnessHome(JsonMapper json, Path harnessHome, Map<String, String> environment,
		Platform platform) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(harnessHome, "harnessHome").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(platform, "platform").isNotNull();
		Path settings = harnessHome.resolve(SETTINGS);
		JsonNode document = readSettings(json, settings);
		String baseUrl = text(document.path("env").path(BASE_URL));
		List<Path> folderLoginFiles = SessionCommandLimits.withRunnerLoginFiles(
			SessionCommandLimits.harnessFiles(Map.of(FOLDER_VARIABLE, harnessHome.toString()), platform), environment,
			platform);
		SourceHome source = new SourceHome(harnessHome, true);
		return new ClaudeAuthentication(source, settings, baseUrl, HARNESS_HOME_PART, null, List.of(),
			findCommands(document, source, platform), null, HelperPrograms.find(environment, platform),
			modelHost(settings, baseUrl), List.of(), List.of(), List.of(), findExisting(folderLoginFiles), folderLoginFiles);
	}

	/**
	 * Returns the files that exist, a symbolic link whose target does not exist included.
	 *
	 * @param files the files
	 * @return the files that exist, in the order of {@code files}
	 */
	private static List<Path> findExisting(List<Path> files)
	{
		assert files != null;
		return files.stream().filter(file -> Files.exists(file, NOFOLLOW_LINKS)).toList();
	}

	/**
	 * Returns the credential commands of a harness home's settings, each as the shell command that runs it.
	 *
	 * @param document the settings
	 * @param home     the harness home, which {@code ~/} names in a program's path
	 * @param platform the platform of the harness home
	 * @return the commands, in the order of {@link #CREDENTIAL_COMMANDS}
	 */
	private static List<CredentialCommand> findCommands(JsonNode document, SourceHome home, Platform platform)
	{
		List<CredentialCommand> commands = new ArrayList<>();
		for (String setting : CREDENTIAL_COMMANDS)
		{
			String command = text(document.path(setting));
			if (command == null)
				continue;
			// A shell would split an unquoted path at its spaces, while Claude Code takes the whole value as the path
			if (PATH_SETTINGS.contains(setting))
			{
				command = findNamedFile(command, home, platform).
					filter(Files::isRegularFile).
					map(file -> shellQuoted(file.toString())).
					orElse(command);
			}
			commands.add(new CredentialCommand(setting, command));
		}
		return List.copyOf(commands);
	}

	/**
	 * Returns the part that Claude Code's order selects among a source's parts.
	 *
	 * @param tokens the source's tokens, by variable
	 * @param helper the source's {@code apiKeyHelper}, or {@code null} if it sets none
	 * @return the name of the selected part: a token's variable, {@code apiKeyHelper} or the path of CAT's credential
	 *   file in the source home, which the caller selects only when the file exists
	 */
	private static String select(Map<String, String> tokens, String helper)
	{
		for (String variable : List.of(AUTH_TOKEN, API_KEY))
		{
			if (tokens.containsKey(variable))
				return variable;
		}
		if (helper != null)
			return HELPER;
		if (tokens.containsKey(OAUTH_TOKEN))
			return OAUTH_TOKEN;
		return ClaudeCredentialFile.RELATIVE_NAME;
	}

	/**
	 * Reads a source's settings file.
	 *
	 * @param json     the JSON mapper
	 * @param settings the file
	 * @return the file's JSON object, or a missing node if the file does not exist
	 * @throws SessionRefusedException if the file is not a JSON object
	 * @throws IOException             if the file cannot be read
	 */
	private static JsonNode readSettings(JsonMapper json, Path settings) throws IOException
	{
		if (!Files.exists(settings))
			return json.missingNode();
		JsonNode document;
		try
		{
			document = json.readTree(BoundedInput.readUtf8(settings, MAXIMUM_SETTINGS_BYTES, "Claude settings"));
		}
		catch (JacksonException _)
		{
			throw new SessionRefusedException("CAT does not start the session: the source's Claude settings file " +
				settings + " cannot be parsed, so CAT cannot tell which credential it selects. Correct the file.");
		}
		if (!document.isObject())
		{
			throw new SessionRefusedException("CAT does not start the session: the source's Claude settings file " +
				settings + " is not a JSON object. Correct the file.");
		}
		return document;
	}

	/**
	 * Returns a setting's text.
	 *
	 * @param value the setting
	 * @return its text, or {@code null} if it is not text or is blank
	 */
	private static String text(JsonNode value)
	{
		if (!value.isString() || value.stringValue().isBlank())
			return null;
		return value.stringValue();
	}

	/**
	 * Returns the host of a session's model provider.
	 *
	 * @param settings the source's settings file, which a refusal names
	 * @param baseUrl  the source's {@code ANTHROPIC_BASE_URL}, or {@code null} if it sets none
	 * @return the base URL's host, or Anthropic's API host without one
	 * @throws SessionRefusedException if the base URL names no host
	 */
	private static String modelHost(Path settings, String baseUrl) throws SessionRefusedException
	{
		Map<String, String> connection = Map.of();
		if (baseUrl != null)
			connection = Map.of(BASE_URL, baseUrl);
		try
		{
			return ClaudeConnectionSettings.modelHost(connection);
		}
		catch (IllegalArgumentException e)
		{
			throw new SessionRefusedException("CAT does not start the session: env." + BASE_URL + " in " + settings +
				" names no host. Name the gateway's URL there.", e);
		}
	}

	/**
	 * Returns the files that the session's credential comes from: those of a credential that the runner knows, and every
	 * file that the helper's command names, apart from a program that it runs and that other users may use, which holds
	 * no secret of the user's.
	 *
	 * @param source          the source home, which {@code ~/} names in the helper's command
	 * @param credentialFiles the settings file when it holds a token, and CAT's credential file when the source home has
	 *                        one
	 * @param helper          the source's {@code apiKeyHelper}, or {@code null} if it sets none
	 * @param platform        the platform of the source home
	 * @return the files, each once
	 * @throws SessionRefusedException if on Windows {@link CommandPaths#toOpenedName} or
	 *                                 {@link WildcardNames#requireNoMatchingFile} refuses a part of the helper's command
	 * @throws IOException             if the metadata of a program cannot be read
	 */
	private static List<Path> findCredentialSources(SourceHome source, List<Path> credentialFiles, String helper,
		Platform platform) throws IOException
	{
		Set<Path> files = new LinkedHashSet<>(credentialFiles);
		if (helper == null)
			return List.copyOf(files);

		Set<Path> publicPrograms = new HashSet<>();
		for (ShellCommand.ProgramWord word : ShellCommand.programWords(helper))
		{
			if (word.lookup() != ShellCommand.Lookup.PROGRAM || word.expands())
				continue;
			Optional<Path> program = findNamedFile(word.text(), source, platform);
			if (program.isPresent() && SecretFile.isOpenToOthers(program.get()))
				publicPrograms.add(program.get().normalize());
		}
		Set<String> codes = ShellCommand.findShellCodes(helper);
		List<String> names = CommandPaths.toOpenedNames(ShellCommand.fileNameCandidates(helper), codes, platform);
		// The helper reads a relative pattern from a folder of its run, which findRelativeFiles checks
		WildcardNames.requireNoMatchingFile(names, codes, List.of(), word -> findNamedFile(word, source, platform),
			platform);
		for (String candidate : names)
		{
			Optional<Path> named = findNamedFile(candidate, source, platform);
			if (named.isPresent() && Files.isRegularFile(named.get()) && !publicPrograms.contains(named.get().normalize()))
				files.add(named.get().normalize());
		}
		return List.copyOf(files);
	}

	/**
	 * Finds the programs and script files that the helper's command runs and names by an absolute path or by a path under
	 * {@code ~/}.
	 *
	 * @param source   the source home, which {@code ~/} names in the command
	 * @param helper   the source's {@code apiKeyHelper}, or {@code null} if it sets none
	 * @param platform the platform of the source home
	 * @return the files, normalized, which need not exist
	 */
	private static Set<Path> findRunFiles(SourceHome source, String helper, Platform platform)
	{
		Set<Path> files = new HashSet<>();
		if (helper == null)
			return files;
		for (ShellCommand.ProgramWord word : ShellCommand.programWords(helper))
		{
			if (word.expands())
				continue;
			findNamedFile(word.text(), source, platform).ifPresent(file -> files.add(file.normalize()));
		}
		return files;
	}

	/**
	 * Returns the file that a part of the helper's command names by an absolute path or by a path under {@code ~/}.
	 *
	 * @param word     the part of the command, without quotes
	 * @param source   the source home, which {@code ~/} names, or on Windows {@code ~\}, as
	 *                 {@link CommandPaths#findHomeRelative} reads it
	 * @param platform the platform of the source home; on Windows, a path with a drive letter is absolute, and so is one
	 *                 such as {@code /c/tools}, as the shell of Git for Windows reads it
	 * @return the file, which need not exist, or empty if the part names no file in one of these ways, which includes a
	 *   Windows path that starts with {@code /} and names no drive
	 */
	private static Optional<Path> findNamedFile(String word, SourceHome source, Platform platform)
	{
		try
		{
			Optional<String> belowHome = CommandPaths.findHomeRelative(word, platform);
			if (belowHome.isPresent())
				return Optional.of(source.directory().resolve(belowHome.get()));
			if (platform.isWindows() && isDriveAbsolute(word))
				return Optional.of(Path.of(word));
			if (!word.startsWith("/"))
				return Optional.empty();
			if (platform.isWindows())
				return CommandPaths.findDrivePath(word).map(Path::of);
			return Optional.of(Path.of(word));
		}
		catch (InvalidPathException _)
		{
			// A part of a command that the platform cannot read as a path names no file
			return Optional.empty();
		}
	}

	/**
	 * Indicates whether a word of a helper's command names an absolute path with a drive letter, such as
	 * {@code C:\keys\key} or {@code C:/keys/key}, which the shell of Git for Windows accepts.
	 *
	 * @param word a word of the command, without quotes
	 * @return {@code true} if the word begins with a drive letter, a colon and a separator
	 */
	private static boolean isDriveAbsolute(String word)
	{
		return word.length() > 2 && Character.isLetter(word.charAt(0)) && word.charAt(1) == ':' &&
			(word.charAt(2) == '\\' || word.charAt(2) == '/');
	}

	/**
	 * Returns the source home.
	 *
	 * @return the source home
	 */
	public SourceHome source()
	{
		return source;
	}

	/**
	 * Returns the variables that the session's Claude process receives for its credential: the source's base URL, which
	 * is not a secret. They hold no
	 * token: a selected token reaches Claude Code only through the session's key file, as {@link #writeKeyFile(Path)}
	 * writes it. They name no login store either, so the session's Claude Code keeps its login in its own Claude folder.
	 *
	 * @return the variables, which the caller may change
	 */
	public Map<String, String> environment()
	{
		Map<String, String> environment = new LinkedHashMap<>();
		if (baseUrl != null)
			environment.put(BASE_URL, baseUrl);
		return environment;
	}

	/**
	 * Returns the host of the session's model provider, the one host that the session needs for its model.
	 *
	 * @return the host of the source's base URL, in lower case, or Anthropic's API host without one
	 */
	public String modelHost()
	{
		return modelHost;
	}

	/**
	 * Indicates whether this is the authentication of a harness home of the caller's choice, which holds the login
	 * itself. Such an authentication writes no key file, and adds nothing to the session's settings
	 * except the folder's own credential commands when a check for a session with a sandbox covers them.
	 *
	 * @return {@code true} for a harness home
	 */
	public boolean isHarnessHome()
	{
		return selected.equals(HARNESS_HOME_PART);
	}

	/**
	 * Returns the files that hold a secret, which the session's commands and file tools, and those of every session that
	 * it requests, must not read: the source files that do and, in the result of {@link #withTrustedHelper}, the files
	 * of the folders that the session's project is a copy of that a checked command names by relative paths. The checked
	 * commands are a source's {@code apiKeyHelper} and, once taken for a check, the credential commands of a harness
	 * home.
	 *
	 * @return the files
	 */
	public List<Path> secretFiles()
	{
		return secretFiles;
	}

	/**
	 * Returns the source files that the runner reads, or that the session's Claude Code or a checked command read, for
	 * the session's credential: the settings file if it exists, each file that holds a secret, and each file that another
	 * user owns and every user may read that a checked command names. In the result of {@link #withTrustedHelper}, they
	 * include the files that a checked command names by relative paths in the folders that the session's project is a
	 * copy of.
	 *
	 * @return the files
	 */
	public List<Path> sourceFiles()
	{
		return sourceFiles;
	}

	/**
	 * Returns the files that the runner reads from a home that the launch names, whether or not they exist: the home's
	 * settings file, CAT's credential file in the home, each file that holds a secret, such as a file that the
	 * {@code apiKeyHelper} command names, and each file that another user owns and every user may read that the command
	 * names. A session that requests this one must not be able to change them.
	 *
	 * @return the files, or an empty list when the launch names no home, or a harness home
	 */
	public List<Path> sourceHomeFiles()
	{
		return sourceHomeFiles;
	}

	/**
	 * Adds the session's one {@code apiKeyHelper} to its settings. When Claude Code's order selects a token, the helper
	 * runs {@code cat} with the absolute path of the session's key file, so that the settings name the file and never
	 * the token. When it selects the source's helper, that helper is copied, wrapped so that it runs with the source
	 * home as its home folder, so that a {@code ~} in it names the same file as for the user, together with the helper's
	 * key lifetime when the source sets one.
	 * <p>
	 * When this authentication comes from {@link #withTrustedHelper} for a requester or a session with a sandbox, the
	 * helper names {@code cat}, {@code env} and {@code sh} by the absolute paths that the {@code PATH} of the runner that
	 * {@linkplain #read read} this authentication leads to, or by its bare name a program that this {@code PATH} leads
	 * to no file of by an absolute path, and the source's helper runs with the runner's {@code PATH}, which holds no
	 * folder that the launch adds. Otherwise the helper names these programs by their bare names, and the source's helper
	 * runs with the {@code PATH} of the session's Claude process.
	 * <p>
	 * For a harness home, this adds each credential command of the folder's own settings under its own setting,
	 * wrapped in the same way with the folder as its home folder, when the commands were checked for a requester or a
	 * session with a sandbox, and otherwise nothing.
	 *
	 * @param sessionSettings the session's settings
	 * @param claudeFolder    the session's Claude folder, which holds its key file
	 * @throws NullPointerException if any of the arguments are null
	 */
	public void addTo(ObjectNode sessionSettings, Path claudeFolder)
	{
		requireThat(sessionSettings, "sessionSettings").isNotNull();
		requireThat(claudeFolder, "claudeFolder").isNotNull();
		// A harness home's commands are added only once checked, which is what gives them the runner's search path
		if (isHarnessHome() && helperPath == null)
			return;
		if (token != null)
		{
			sessionSettings.put(HELPER, wrapperWord("cat", programs.cat()) + " " +
				shellQuoted(keyFile(claudeFolder).toAbsolutePath().toString()));
			return;
		}
		String searchPath = "";
		if (helperPath != null)
			searchPath = " PATH=" + shellQuoted(helperPath);
		String wrapper = wrapperWord("env", programs.env()) + " HOME=" + shellQuoted(source.directory().toString()) +
			searchPath + " " + wrapperWord("sh", programs.sh()) + " -c ";
		for (CredentialCommand command : commands)
			sessionSettings.put(command.setting(), wrapper + shellQuoted(command.text()));
		if (helperLifetime == null)
			return;
		JsonNode env = sessionSettings.path("env");
		ObjectNode entries;
		if (env instanceof ObjectNode object)
			entries = object;
		else
			entries = sessionSettings.putObject("env");
		entries.put(HELPER_LIFETIME, helperLifetime);
	}

	/**
	 * Returns a program that the session's {@code apiKeyHelper} runs by itself, around the source's helper or in place
	 * of it, as the first word of a POSIX shell command.
	 *
	 * @param name    the program's bare name
	 * @param program the file that the runner's {@code PATH} leads to from the name, or the bare name
	 * @return the file's absolute path in single quotes if a session that a check covers has a sandbox and the file is
	 *         known; otherwise the bare name, which the shell looks up on its {@code PATH}
	 */
	private String wrapperWord(String name, Path program)
	{
		// A sandboxed session's commands could put a program of the same name ahead of this one on the session's PATH
		if (helperPath != null && program.isAbsolute())
			return shellQuoted(program.toString());
		return name;
	}

	/**
	 * Quotes text as one word of a POSIX shell command.
	 *
	 * @param text the text
	 * @return the text in single quotes, with each single quote in it closed, escaped and reopened
	 */
	private static String shellQuoted(String text)
	{
		return "'" + text.replace("'", "'\\''") + "'";
	}

	/**
	 * Returns the key file of a session's Claude folder, which holds the token that Claude Code's order selects while
	 * the session's Claude process runs.
	 *
	 * @param claudeFolder the session's Claude folder
	 * @return the key file
	 * @throws NullPointerException if {@code claudeFolder} is null
	 */
	public static Path keyFile(Path claudeFolder)
	{
		requireThat(claudeFolder, "claudeFolder").isNotNull();
		return claudeFolder.resolve(KEY_FILE);
	}

	/**
	 * Writes the session's key file before its Claude process starts or resumes. The file is created new with access
	 * for its owner alone, set as it is created, and receives the selected token's bytes from memory. A key file that an
	 * earlier launch left is removed first, so a resume writes the resuming launch's token; when Claude Code's order
	 * selects the source's helper, no key file remains.
	 *
	 * @param claudeFolder the session's Claude folder, which exists
	 * @throws NullPointerException if {@code claudeFolder} is null
	 * @throws IOException          if the file cannot be removed, created or written; a file that was created is then
	 *                              removed
	 */
	public void writeKeyFile(Path claudeFolder) throws IOException
	{
		if (isHarnessHome())
			return;
		Path file = keyFile(claudeFolder);
		Files.deleteIfExists(file);
		if (token == null)
			return;
		SecretFile.create(file, token.getBytes(UTF_8));
	}

	/**
	 * Returns a launch's options with the files of {@link #secretFiles} among its denied reads, and with every file
	 * that can hold a login, whatever it holds, that exists in the harness home or in the source home, so that neither
	 * the session nor any session that it requests may read them. Of a source home, these are the files of both
	 * harnesses, as {@link SessionCommandLimits#sourceHomeLoginFiles} names them.
	 *
	 * @param options the launch's options
	 * @return the options
	 * @throws NullPointerException if {@code options} is null
	 */
	public HarnessRunnerOptions withDeniedReads(HarnessRunnerOptions options)
	{
		requireThat(options, "options").isNotNull();
		return options.withDeniedReads(deniedFiles);
	}

	/**
	 * Refuses a launch whose requesting session's own sandbox denies reading a file of {@link #sourceFiles}: a session
	 * may use only a credential that it may read, and a launch never extends its requester's reach. A denial that only
	 * the launch itself sets, such as the one of the project folder that the optimizer adds to every session, does not
	 * refuse the launch, because the requester may read the file and the session that is measured never reads it.
	 *
	 * @param bound the policy that bounds the session, which records the denials that the requesting session sets
	 * @throws NullPointerException    if {@code bound} is null
	 * @throws SessionRefusedException if the requesting session's sandbox denies reading a source file; the reason
	 *                                 names the file and the denial
	 * @throws IOException             if a symbolic link in a path cannot be read
	 */
	public void requireReadable(ChildPolicy bound) throws IOException
	{
		requireThat(bound, "bound").isNotNull();
		for (Path file : sourceFiles)
		{
			Optional<Path> denial = bound.parentReadDenial(file.toAbsolutePath());
			if (denial.isPresent())
			{
				String home = "source home";
				String otherHome = "another source home with " + AuthenticationOptions.HOME_OPTION;
				if (isHarnessHome())
				{
					home = "harness home";
					otherHome = "another harness home";
				}
				throw new SessionRefusedException("CAT does not start the session: the sandbox of the session that " +
					"requests it denies reading " + denial.get() + ", which holds " + file + ", a file that the session " +
					"reads for its credential from the " + home + " " + source.directory() + ". A launch never uses a " +
					"credential that its requester may not read. Let the requesting session's sandbox read " + file +
					", or name " + otherHome + ".");
			}
		}
	}

	/**
	 * Returns this authentication for a launch, after checking the session's {@code apiKeyHelper}, which Claude Code runs
	 * outside every sandbox. For a harness home, the rules below apply to each credential command of the folder's own
	 * settings, as {@link #ofHarnessHome} lists them, in place of a source's helper: under a requesting session with a
	 * sandbox, each is checked as a source's helper is, with the harness home as its home folder, and without one, the
	 * result is this authentication.
	 * <p>
	 * Under a requesting session with a sandbox, a source's helper must be one program followed by its arguments, without
	 * any construct of the shell that {@link ShellCommand#findShellConstruct} finds, and the program must be one that
	 * {@link ApprovedKeyHelperPrograms} passes with those arguments, such as {@code cat}, {@code op read} or a script
	 * file that the helper names by its path. On Windows, no argument may hold a path that starts with {@code /} and
	 * names no drive, except {@code /dev/null} as {@link UnsandboxedCommandCheck#requireNamedDrives} allows it, and no
	 * word may hold a path that starts with two separators, as {@link UnsandboxedCommandCheck#requireNoUncPaths} reads
	 * it.
	 * <p>
	 * For every launch, a source's helper must name no program or script file by a relative path, and the runner's
	 * {@code PATH}, on which the helpers' programs are found, must name no folder by a relative path or hold an empty
	 * entry.
	 * <p>
	 * For every launch, each existing file that an argument of a source's helper names by a relative path in a folder of
	 * {@code projectFolders} must hold its secret safely, as {@link SecretFile#problemAllowingOtherOwners(Path)} decides.
	 * The result's {@link #sourceFiles} hold it, and so do its {@link #secretFiles}, unless another user owns it and
	 * every user may read it. A path that leads out of its folder, such as {@code ../key}, is not read against it: in the
	 * folder where the helper runs, it names another file. On Windows, a drive-relative path of such a folder's drive,
	 * such as {@code C:keys\key}, is a relative path there, and one of another drive is refused, as
	 * {@link CommandPaths#requireSameDrive} decides.
	 * <p>
	 * Under a requesting session with a sandbox, no word that names a program or script file may hold an expansion, such
	 * as {@code $PWD} or a {@code ~} prefix other than {@code ~/}, and the session's commands must further be unable to
	 * change what the helper uses:
	 * {@code cat} for a token's helper; {@code env}, {@code sh}, the folders of the runner's {@code PATH}, the programs
	 * that the helper runs, every file that its command names by an absolute path or a path under {@code ~/}, and every
	 * existing file or folder that an argument names, as
	 * {@link UnsandboxedCommandCheck#requireUnchangeableArguments} reads it, for a source's helper. A relative name of an
	 * argument is one in each folder of {@code projectFolders}. A name that starts with a {@code ~} that the shell does
	 * not read as the home folder, as in {@code "~/key"}, is both a path under {@code ~/} and such a relative name,
	 * because the program may read the {@code ~} either way; the session's commands must also be unable to create the
	 * file of that relative name. The helper of the result then names {@code cat}, {@code env} and {@code sh} by their
	 * absolute paths, and a source's helper runs with the runner's {@code PATH}, without its entries that name no folder
	 * and without the folders that a launch adds. On Windows, neither the source home, a folder of
	 * {@code projectFolders} nor an entry of {@code PATH} may start with two separators, and no symbolic link may lead
	 * the source home or such a folder to a path that does, as {@link UnsandboxedCommandCheck#requireNoUncFolders} reads
	 * them.
	 *
	 * @param json           the parser of the file in which the user adds programs that a helper may run
	 * @param readings       what the commands of each session above the launched one may write
	 * @param projectFolders the absolute paths of the folders whose files the session's project holds, where the helper
	 *                       runs
	 * @return the authentication
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if the helper breaks one of the rules above; if a file that it names by a relative
	 *                                 path does not hold its secret safely or, under a requesting session with a sandbox,
	 *                                 lies in a subfolder of {@code projectFolders}; if a requesting session's commands
	 *                                 may change what the helper uses; if the {@code PATH} leads to no file of
	 *                                 {@code env}, {@code sh} or {@code cat} by an absolute path under a requesting
	 *                                 session with a sandbox; or if the helper reads with {@code .} or {@code source}
	 *                                 a bare name that no folder of the {@code PATH} holds or that zsh reads in the
	 *                                 session's project first; or if on Windows the helper names a drive-relative path of
	 *                                 another drive than a folder of {@code projectFolders}. The reason names the
	 *                                 settings file or the folder of {@code PATH}, and how to recover.
	 * @throws IOException             if a path cannot be read
	 */
	public ClaudeAuthentication withTrustedHelper(JsonMapper json, List<ParentPolicy> readings, List<Path> projectFolders)
		throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(readings, "readings").isNotNull();
		requireThat(projectFolders, "projectFolders").isNotNull();
		boolean sandboxedRequester = readings.stream().anyMatch(ParentPolicy::sandboxed);
		ClaudeAuthentication authentication = this;
		if (sandboxedRequester)
			authentication = withHarnessHelper();
		if (sandboxedRequester)
		{
			for (CredentialCommand command : authentication.commands)
			{
				// Ahead of every read below the source home or a project folder, which on a share the rules do not cover
				authentication.requireNoUncFolder(command, readings, projectFolders);
				authentication.requirePlainHelper(command, json, readings);
				authentication.requireNoSubfolderFile(command, projectFolders);
			}
		}
		ClaudeAuthentication checked = authentication.withUnchangeableHelper(readings, projectFolders,
			sandboxedRequester);
		if (authentication.commands.isEmpty())
			return checked;
		return checked.withRelativeFiles(projectFolders);
	}

	/**
	 * Returns this authentication checked as {@link #withTrustedHelper(JsonMapper, List, List)} checks it, after also
	 * checking the drives that the helper's arguments name from the new session's results folder. The helper runs in the
	 * session's project copy below that folder, which may lie on another drive than the home and the project folders.
	 *
	 * @param json           as {@link #withTrustedHelper(JsonMapper, List, List)} takes it
	 * @param readings       as {@link #withTrustedHelper(JsonMapper, List, List)} takes them
	 * @param projectFolders as {@link #withTrustedHelper(JsonMapper, List, List)} takes them
	 * @param resultsFolder  the absolute path of the folder that holds the new session's project copy
	 * @return the authentication
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException as {@link #withTrustedHelper(JsonMapper, List, List)} decides, or if on Windows the
	 *                                 helper names {@code /dev/null} and a requesting session's commands may create or
	 *                                 write {@code \dev\null} on the drive of {@code resultsFolder}
	 * @throws IOException             if a path cannot be read
	 */
	public ClaudeAuthentication withTrustedHelper(JsonMapper json, List<ParentPolicy> readings, List<Path> projectFolders,
		Path resultsFolder) throws IOException
	{
		requireThat(resultsFolder, "resultsFolder").isNotNull();
		ClaudeAuthentication checked = withTrustedHelper(json, readings, projectFolders);
		for (CredentialCommand command : checked.commands)
		{
			try
			{
				checked.newCheck(command.setting(), readings).requireNamedDrives(checked.findArgumentFileNames(command),
					List.of(resultsFolder), programs.platform());
			}
			catch (PolicyRefusal e)
			{
				throw checkRefusal(command.setting(), e);
			}
		}
		return checked;
	}

	/**
	 * Returns this authentication for a session with a sandbox, outside which its credential commands run. For a harness
	 * home whose settings name such commands, the result holds them, which the launch then checks and gives the session
	 * as it does a source's helper, and the files that they name.
	 *
	 * @param projectFolders as {@link #withTrustedHelper} takes them
	 * @return the authentication, which is this one for a source home and for a harness home without such a command
	 * @throws SessionRefusedException if a command names, by a relative path, a file in a subfolder of
	 *                                 {@code projectFolders}, or a file that it names does not hold its secret safely
	 * @throws IOException             if a file cannot be read
	 */
	ClaudeAuthentication withConfinedSessionHelper(List<Path> projectFolders) throws IOException
	{
		ClaudeAuthentication authentication = withHarnessHelper();
		for (CredentialCommand command : authentication.commands)
			authentication.requireNoSubfolderFile(command, projectFolders);
		if (authentication == this)
			return this;
		return authentication.withRelativeFiles(projectFolders);
	}

	/**
	 * Returns this authentication with the credential commands of a harness home's settings among those that a check
	 * covers.
	 *
	 * @return the authentication, which is this one if there is no such command to take
	 * @throws SessionRefusedException if a file that a command names does not hold its secret safely
	 * @throws IOException             if a file cannot be read
	 */
	private ClaudeAuthentication withHarnessHelper() throws IOException
	{
		if (harnessCommands.isEmpty())
			return this;
		Set<Path> files = new LinkedHashSet<>();
		Set<Path> secrets = new LinkedHashSet<>();
		for (CredentialCommand command : harnessCommands)
		{
			List<Path> commandFiles = findCredentialSources(source, List.of(), command.text(), programs.platform());
			secrets.addAll(requireSafeSources(commandFiles, List.of(),
				findRunFiles(source, command.text(), programs.platform())));
			files.addAll(commandFiles);
		}
		return new ClaudeAuthentication(this, files, secrets);
	}

	/**
	 * Returns this authentication after checking that the helper uses no relative path and nothing that the commands of
	 * some sessions may change. Unlike {@link #withTrustedHelper}, it accepts a helper of any form.
	 *
	 * @param readings            what the commands of each session that must not change what the helper uses may write:
	 *                            the sessions above the launched one, or the launched session itself
	 * @param projectFolders      as {@link #withTrustedHelper} takes them; none for a session without a project
	 * @param programsMustBeFound whether a sandboxed session also requires the {@code PATH} to lead to a file of
	 *                            {@code env} and {@code sh}, or of {@code cat} for a token's helper; without it, a name
	 *                            that no folder of the {@code PATH} holds passes unless a session's commands may create
	 *                            such a file
	 * @return the authentication
	 * @throws SessionRefusedException as {@link #withTrustedHelper} decides from the paths and files of the helper
	 * @throws IOException             if a path cannot be read
	 */
	ClaudeAuthentication withUnchangeableHelper(List<ParentPolicy> readings, List<Path> projectFolders,
		boolean programsMustBeFound) throws IOException
	{
		// The runner leaves a harness home's login to Claude Code unless it took the folder's commands to check them
		if (isHarnessHome() && commands.isEmpty())
			return this;

		if (commands.isEmpty())
			requireTrustedKeyReader(readings, projectFolders, programsMustBeFound);
		for (CredentialCommand command : commands)
			requireUnchangeableCommand(command, readings, projectFolders, programsMustBeFound);
		if (readings.stream().noneMatch(ParentPolicy::sandboxed))
			return this;
		return new ClaudeAuthentication(this, shellSearchPath());
	}

	/**
	 * Checks the program that prints a selected token's key file, which the session's {@code apiKeyHelper} runs, and the
	 * folders that it runs with.
	 *
	 * @param readings            as {@link #withUnchangeableHelper} takes them
	 * @param projectFolders      as {@link #withTrustedHelper} takes them
	 * @param programsMustBeFound as {@link #withUnchangeableHelper} takes it
	 * @throws SessionRefusedException if a folder, the {@code PATH} or the program does not pass the check
	 * @throws IOException             if a path cannot be read
	 */
	private void requireTrustedKeyReader(List<ParentPolicy> readings, List<Path> projectFolders,
		boolean programsMustBeFound) throws IOException
	{
		UnsandboxedCommandCheck check = newCheck(HELPER, readings);
		try
		{
			check.requireNoUncFolders(homeAndProjectFolders(projectFolders), programs.platform());
			check.requireAbsoluteSearchPath();
			requireTrustedWrapper("cat", check, programsMustBeFound);
		}
		catch (PolicyRefusal e)
		{
			throw checkRefusal(HELPER, e);
		}
	}

	/**
	 * Checks that a command uses no relative path and, when a session that the check covers has a sandbox, nothing that
	 * the sessions' commands may change.
	 *
	 * @param command             the command
	 * @param readings            as {@link #withUnchangeableHelper} takes them
	 * @param projectFolders      as {@link #withTrustedHelper} takes them
	 * @param programsMustBeFound as {@link #withUnchangeableHelper} takes it
	 * @throws SessionRefusedException if the command does not pass the check
	 * @throws IOException             if a path cannot be read
	 */
	private void requireUnchangeableCommand(CredentialCommand command, List<ParentPolicy> readings,
		List<Path> projectFolders, boolean programsMustBeFound) throws IOException
	{
		UnsandboxedCommandCheck check = newCheck(command.setting(), readings);
		try
		{
			// Ahead of the relative folders of PATH, so that a share's name is refused as one on every platform
			check.requireNoUncFolders(homeAndProjectFolders(projectFolders), programs.platform());
			check.requireAbsoluteSearchPath();
			List<ShellCommand.ProgramWord> words = ShellCommand.programWords(command.text());
			// Ahead of the relative paths, so that a share's name is refused as one on every platform
			check.requireNoUncPaths(words.stream().map(ShellCommand.ProgramWord::text).toList(), programs.platform());
			for (ShellCommand.ProgramWord word : words)
				requireNoRelativePath(command, word);
			if (readings.stream().noneMatch(ParentPolicy::sandboxed))
				return;

			check.requireTrustedSearchPath();
			requireTrustedWrapper("env", check, programsMustBeFound);
			requireTrustedWrapper("sh", check, programsMustBeFound);
			for (ShellCommand.ProgramWord word : words)
				requireTrustedProgram(command, word, check);
			// The check above takes the file that the shell of Git for Windows runs; cmd and PowerShell may take another
			check.requireUnchangeableWindowsShellPrograms(ShellCommand.findWindowsShellNames(command.text()),
				name -> findNamedFile(name, source, programs.platform()), programs.platform());
			requireUnchangeableNamedFiles(command, check);
			List<String> arguments = findArgumentFileNames(command);
			check.requireNamedDrives(arguments, homeAndProjectFolders(projectFolders), programs.platform());
			Function<String, Optional<Path>> findNamed = word -> findNamedFile(word, source, programs.platform());
			String recovery = SCRIPT_RECOVERY + ", then start a new session";
			check.requireUnchangeableArguments(arguments, projectFolders, findNamed, recovery);
			check.requireUnchangeablePatterns(arguments, ShellCommand.findShellCodes(command.text()), projectFolders,
				findNamed, programs.platform(), recovery);
		}
		catch (PolicyRefusal e)
		{
			throw checkRefusal(command.setting(), e);
		}
	}

	/**
	 * Refuses on Windows a source home, a project folder or an entry of {@code PATH} that leads to a share or a device,
	 * as {@link UnsandboxedCommandCheck#requireNoUncFolders} decides, when a session that the check covers has a sandbox.
	 *
	 * @param command        the command that reads paths in the source home and the project folders
	 * @param readings       as {@link #withUnchangeableHelper} takes them
	 * @param projectFolders as {@link #withTrustedHelper} takes them
	 * @throws SessionRefusedException if {@link UnsandboxedCommandCheck#requireNoUncFolders} refuses one
	 * @throws IOException             if a symbolic link in a folder's path cannot be read
	 */
	private void requireNoUncFolder(CredentialCommand command, List<ParentPolicy> readings, List<Path> projectFolders)
		throws IOException
	{
		try
		{
			newCheck(command.setting(), readings).requireNoUncFolders(homeAndProjectFolders(projectFolders),
				programs.platform());
		}
		catch (PolicyRefusal e)
		{
			throw checkRefusal(command.setting(), e);
		}
	}

	/**
	 * Returns the folders, apart from those of {@code PATH}, in which a credential command reads names: the source home,
	 * where a path that starts with {@code ~} leads, and the project folders.
	 *
	 * @param projectFolders as {@link #withTrustedHelper} takes them
	 * @return the source home followed by {@code projectFolders}
	 */
	private List<Path> homeAndProjectFolders(List<Path> projectFolders)
	{
		List<Path> folders = new ArrayList<>(List.of(source.directory()));
		folders.addAll(projectFolders);
		return folders;
	}

	/**
	 * Returns the check of one setting's command.
	 *
	 * @param setting  the setting that names the command
	 * @param readings as {@link #withUnchangeableHelper} takes them
	 * @return the check
	 */
	private UnsandboxedCommandCheck newCheck(String setting, List<ParentPolicy> readings)
	{
		return new UnsandboxedCommandCheck(programs.searchEnvironment(), readings, "the " + setting + " of " + settings);
	}

	/**
	 * Returns the refusal of a launch whose command does not pass its check.
	 *
	 * @param setting the setting that names the command
	 * @param refusal what the check found
	 * @return the refusal, which names the settings file and the setting
	 */
	private SessionRefusedException checkRefusal(String setting, PolicyRefusal refusal)
	{
		return new SessionRefusedException("CAT does not start the session, because of the " + setting + " of " +
			settings + ", which Claude Code runs outside every sandbox: " + refusal.getMessage(), refusal);
	}

	/**
	 * Returns every file that the session's commands and file tools must not read: the files of {@link #secretFiles()}
	 * and each file of the source home or the harness home that can hold a login and exists.
	 *
	 * @return the files
	 */
	List<Path> deniedFiles()
	{
		return deniedFiles;
	}

	/**
	 * Returns the files that can hold a login, whatever they hold, of which the session's project needs no copy: of a
	 * harness home, Claude Code's login and settings files; of a source home, the files of both harnesses, as
	 * {@link SessionCommandLimits#sourceHomeLoginFiles} names them. A file need not exist.
	 *
	 * @return the files
	 */
	List<Path> folderLoginFiles()
	{
		return folderLoginFiles;
	}

	/**
	 * Returns the key files that a checked command names by absolute paths or paths under {@code ~/}: the files that such
	 * a path leads to, apart from a program or script that the command runs and from a file that another user owns and
	 * every user may read. The command reads such a file where the path leads, so a session's project needs no copy of
	 * it. The list holds a file that a command also names by a relative path, as {@link #findRelativeSecrets} finds.
	 *
	 * @return the files, or an empty list without a checked command
	 * @throws IOException if the metadata of a file cannot be read
	 */
	List<Path> findAbsoluteKeys() throws IOException
	{
		Set<Path> keys = new LinkedHashSet<>();
		for (CredentialCommand command : commands)
		{
			Set<Path> runFiles = findRunFiles(source, command.text(), programs.platform());
			for (Path file : findCredentialSources(source, List.of(), command.text(), programs.platform()))
			{
				if (!runFiles.contains(file) && !SecretFile.isPublicFileOfAnotherUser(file))
					keys.add(file);
			}
		}
		return List.copyOf(keys);
	}

	/**
	 * Returns the files that the session must not read because a checked command names them by relative paths: those that
	 * {@link #withTrustedHelper} found in the folders that the session's project is a copy of, and those that the paths
	 * name in the folder where the command runs, apart from one that another user owns and every user may read.
	 *
	 * @param runFolder the folder where the commands run, or {@code null} if the session has no project
	 * @return the files
	 * @throws SessionRefusedException if a path leads out of {@code runFolder} to a file that does not hold its secret
	 *                                 safely, or on Windows is drive-relative on another drive than {@code runFolder}
	 * @throws IOException             if a file cannot be read
	 */
	List<Path> findRelativeSecrets(Path runFolder) throws IOException
	{
		Set<Path> files = new LinkedHashSet<>(relativeSecrets);
		if (runFolder != null)
		{
			Path folder = runFolder.toAbsolutePath().normalize();
			for (Path file : findRelativeFiles(folder))
			{
				// A file in the folder is a copy, whose original withTrustedHelper checked; ../key leads to another file
				if (!file.startsWith(folder))
					requireSafeSecret(file);
				if (!SecretFile.isPublicFileOfAnotherUser(file))
					files.add(file);
			}
		}
		return List.copyOf(files);
	}

	/**
	 * Refuses a launch whose copies leave out a file that a checked command reads by a relative path in a folder that
	 * the session's project is copied from, or a folder that holds such a file, because the command could not read its
	 * key there. The copies leave out each path that {@code --deny-read} names, and each login file that the launch of a
	 * requesting session denies.
	 *
	 * @param sourceFolders       the folders that the session's project is copied from
	 * @param namedReads          the files and folders that {@code --deny-read} names
	 * @param requesterLoginFiles the login and key files that the launch of a requesting session denies and that no
	 *                            {@code --deny-read} names
	 * @throws SessionRefusedException if a command reads such a file
	 * @throws IOException             if a file cannot be read, or a symbolic link in a path cannot be followed
	 */
	void requireKeysCopied(List<Path> sourceFolders, List<Path> namedReads, List<Path> requesterLoginFiles)
		throws IOException
	{
		for (Path sourceFolder : sourceFolders)
		{
			Path folder = sourceFolder.toAbsolutePath().normalize();
			for (Path file : findRelativeFiles(folder))
			{
				// ../key names a file outside the folder, which the copy does not hold
				if (!file.startsWith(folder))
					continue;
				for (Path denied : namedReads)
				{
					if (!leadsTo(denied, file))
						continue;
					throw new SessionRefusedException("CAT does not start the session: the apiKeyHelper reads its key from " +
						file + " by a path relative to the session's project, and --deny-read " + denied +
						" denies the session reading it. A session's copy of its project never holds a file that " +
						"--deny-read names, so the helper could not read it. Remove --deny-read " + denied +
						", or name the key by an absolute path outside the project.");
				}
				for (Path denied : requesterLoginFiles)
				{
					if (!leadsTo(denied, file))
						continue;
					throw new SessionRefusedException("CAT does not start the session: the apiKeyHelper reads its key from " +
						file + " by a path relative to the session's project, and CAT denies the session reading " + denied +
						", a login or key file of the session that requests this one. A session's copy of its project never " +
						"holds such a file, so the helper could not read it. Name the key by an absolute path outside the " +
						"project.");
				}
			}
		}
	}

	/**
	 * Indicates whether a denial covers a file, as either path is written or by the real path that it leads to.
	 *
	 * @param denied the denied file or folder
	 * @param file   the file
	 * @return {@code true} if it does
	 * @throws IOException if a symbolic link in a path cannot be followed
	 */
	private static boolean leadsTo(Path denied, Path file) throws IOException
	{
		List<Path> fileForms = List.of(file, RealPaths.resolve(file));
		return Stream.of(denied.toAbsolutePath().normalize(), RealPaths.resolve(denied)).
			anyMatch(form -> fileForms.stream().anyMatch(fileForm -> fileForm.startsWith(form)));
	}

	/**
	 * Returns this authentication with the files that the checked commands name by relative paths in the folders that the
	 * session's project is a copy of.
	 *
	 * @param projectFolders the absolute paths of the folders
	 * @return the authentication
	 * @throws SessionRefusedException if one of the files does not hold its secret safely
	 * @throws IOException             if a file cannot be read
	 */
	private ClaudeAuthentication withRelativeFiles(List<Path> projectFolders) throws IOException
	{
		Set<Path> files = new LinkedHashSet<>();
		Set<Path> secrets = new LinkedHashSet<>();
		for (Path folder : projectFolders)
		{
			for (Path file : findRelativeFiles(folder))
			{
				// The session's project holds only what lies in these folders, so ../key names another file there
				if (!file.startsWith(folder.normalize()))
					continue;
				requireSafeSecret(file);
				files.add(file);
				if (!SecretFile.isPublicFileOfAnotherUser(file))
					secrets.add(file);
			}
		}
		return new ClaudeAuthentication(this, List.copyOf(files), List.copyOf(secrets));
	}

	/**
	 * Finds the existing files that the checked commands' arguments name by relative paths, read against a folder. A
	 * part of an argument that starts with {@code ~} is not read as such a path: one whose {@code ~} may also name a
	 * folder is among the arguments' parts as {@code ./~/} too.
	 *
	 * @param folder the absolute folder
	 * @return the files, normalized
	 * @throws SessionRefusedException if {@link CommandPaths#requireSameDrive} refuses a name, or
	 *                                 {@link WildcardNames#requireNoMatchingFile} a pattern
	 * @throws IOException             if the file of the helper's program cannot be read
	 */
	private List<Path> findRelativeFiles(Path folder) throws IOException
	{
		List<String> names = new ArrayList<>();
		for (CredentialCommand command : commands)
		{
			List<String> commandNames = findArgumentFileNames(command);
			WildcardNames.requireNoMatchingFile(commandNames, ShellCommand.findShellCodes(command.text()),
				List.of(folder), word -> findNamedFile(word, source, programs.platform()), programs.platform());
			names.addAll(commandNames);
		}
		List<Path> files = new ArrayList<>();
		for (String name : names)
		{
			CommandPaths.requireSameDrive(name, folder, programs.platform());
			if (name.startsWith("~"))
				continue;
			try
			{
				Path path = Path.of(name);
				if (!CommandPaths.isReadFromFolder(path, folder))
					continue;
				Path file = folder.resolve(path);
				if (Files.isRegularFile(file))
					files.add(file.normalize());
			}
			catch (InvalidPathException _)
			{
				// A part of a command that the platform cannot read as a path names no file
			}
		}
		return files;
	}

	/**
	 * Refuses a command that names, by a relative path, a file in a subfolder of the project or workspace, as
	 * {@link SubfolderFileCheck} decides.
	 *
	 * @param command        the command
	 * @param projectFolders as {@link #withTrustedHelper} takes them
	 * @throws SessionRefusedException if the command names such a file
	 * @throws IOException             if a path cannot be read
	 */
	private void requireNoSubfolderFile(CredentialCommand command, List<Path> projectFolders) throws IOException
	{
		SubfolderFileCheck.requireNoneNamed("the " + command.setting() + " of " + settings,
			findArgumentFileNames(command), projectFolders, projectFolders);
	}

	/**
	 * Returns the parts of a command's arguments that may name a file: the parts that
	 * {@link ShellCommand#argumentCandidates(String)} reads, narrowed for a command that is one program followed by its
	 * arguments as {@link ApprovedKeyHelperPrograms#findFileNames} decides. Each part is read as
	 * {@link CommandPaths#toOpenedNames} reads it.
	 *
	 * @param command the command
	 * @return the parts
	 * @throws SessionRefusedException if {@link CommandPaths#toOpenedNames} refuses a part
	 * @throws IOException             if the file of the command's program cannot be read
	 */
	private List<String> findArgumentFileNames(CredentialCommand command) throws IOException
	{
		List<String> candidates = ShellCommand.argumentCandidates(command.text());
		// Only in a command without a construct of the shell are all the words those of one program
		if (ShellCommand.findShellConstruct(command.text()).isEmpty())
		{
			List<String> words = ShellCommand.wordTexts(command.text());
			candidates = ApprovedKeyHelperPrograms.findFileNames(programs.platform(), words,
				findProgramFile(words.getFirst()).orElse(null), candidates);
		}
		return CommandPaths.toOpenedNames(candidates, ShellCommand.findShellCodes(command.text()), programs.platform());
	}

	/**
	 * Refuses a file that the helper names by a relative path and that does not hold its secret safely, as
	 * {@link SecretFile#problemAllowingOtherOwners(Path)} decides.
	 *
	 * @param file the file
	 * @throws SessionRefusedException if the file does not hold its secret safely
	 * @throws IOException             if the file cannot be read
	 */
	private static void requireSafeSecret(Path file) throws IOException
	{
		Optional<String> problem = SecretFile.problemAllowingOtherOwners(file);
		if (problem.isPresent())
			throw new SessionRefusedException("CAT does not start the session: " + problem.get());
	}

	/**
	 * Checks a program that the session's helper setting names by itself, around the source's helper or in place of it.
	 *
	 * @param name        the program's name
	 * @param check       the check of the helper
	 * @param mustBeFound whether the {@code PATH} must lead to a file of the name
	 * @throws PolicyRefusal if a session's commands may change the file that the name leads to or create one ahead of
	 *                       it, or if the file must be found and the {@code PATH} leads to none
	 * @throws IOException   if the program cannot be resolved
	 */
	private static void requireTrustedWrapper(String name, UnsandboxedCommandCheck check, boolean mustBeFound)
		throws IOException, PolicyRefusal
	{
		if (mustBeFound)
			check.requireTrustedProgramOnPath(name);
		else
			check.requireTrustedBareName(name);
	}

	/**
	 * Checks that a command is one program followed by its arguments, and that the program is approved for a key helper
	 * with those arguments. CAT cannot tell from the text of any other command which files it runs.
	 *
	 * @param command  the command
	 * @param json     the parser of the file of added programs
	 * @param readings what the commands of each session above the launched one may write
	 * @throws SessionRefusedException if the command is no such command
	 * @throws IOException             if the program's file, a symbolic link or the file of added programs cannot be read
	 */
	private void requirePlainHelper(CredentialCommand command, JsonMapper json, List<ParentPolicy> readings)
		throws IOException, SessionRefusedException
	{
		Optional<String> construct = ShellCommand.findShellConstruct(command.text());
		if (construct.isPresent())
		{
			throw helperRefusal(command, "holds " + construct.get() +
				", which CAT does not accept from a sandboxed requester");
		}
		List<String> words = ShellCommand.wordTexts(command.text());
		ApprovedKeyHelperPrograms approved = new ApprovedKeyHelperPrograms(json, programs.searchEnvironment(),
			programs.platform());
		try
		{
			approved.requireApproved(words, findProgramFile(words.getFirst()).orElse(null), readings, SCRIPT_RECOVERY);
		}
		catch (PolicyRefusal e)
		{
			SessionRefusedException refusal = helperRefusal(command, e.reason(), e.fix());
			refusal.initCause(e);
			throw refusal;
		}
	}

	/**
	 * Finds the file of the helper's program: the one that runs for an absolute path or a path under {@code ~/}, as
	 * {@link #shellPrograms} lists them, or the one that the runner's {@code PATH} leads to from a name without a folder.
	 *
	 * @param program the word that names the program
	 * @return the file's absolute path, or empty if the word leads to none in one of these ways
	 */
	private Optional<Path> findProgramFile(String program)
	{
		if (program.isBlank())
			return Optional.empty();
		Optional<Path> named = findNamedFile(program, source, programs.platform());
		if (named.isPresent())
			return shellPrograms(named.get()).stream().filter(Files::isRegularFile).findFirst().or(() -> named);
		try
		{
			// A search that finds nothing returns the name itself
			Path found = Path.of(programs.platform().findProgram(program, programs.searchEnvironment()));
			return Optional.of(found).filter(Path::isAbsolute);
		}
		catch (InvalidPathException _)
		{
			// A word that the platform cannot read as a path names no file
			return Optional.empty();
		}
	}

	/**
	 * Returns the files that the shell that runs the helper looks for when a command names a program by its path. The
	 * shell of Git for Windows runs {@code print-key.exe} for {@code print-key} when no file has the exact path.
	 *
	 * @param program the program's absolute path, as the command names it
	 * @return the files, which need not exist, in the order in which the shell takes the first one that exists
	 */
	private List<Path> shellPrograms(Path program)
	{
		if (!programs.platform().isWindows())
			return List.of(program);
		return List.of(program, Path.of(program + ".exe"));
	}

	/**
	 * Returns the refusal of a command that CAT does not accept.
	 *
	 * @param command the command
	 * @param problem what the command holds or runs, as the predicate of a sentence whose subject is the command
	 * @return the refusal, which names the settings file, the setting and how to recover
	 */
	private SessionRefusedException helperRefusal(CredentialCommand command, String problem)
	{
		return helperRefusal(command, problem, SCRIPT_RECOVERY);
	}

	/**
	 * Returns the refusal of a command that CAT does not accept.
	 *
	 * @param command the command
	 * @param problem what the command holds or runs, as the predicate of a sentence whose subject is the command
	 * @param fix     what the user does to recover, as one or more sentences without the last one's final period
	 * @return the refusal, which names the settings file, the setting and how to recover
	 */
	private SessionRefusedException helperRefusal(CredentialCommand command, String problem, String fix)
	{
		return new SessionRefusedException("CAT does not start the session: the " + command.setting() + " of " + settings +
			", which Claude Code runs outside every sandbox, " + problem + ". " + fix +
			", then start the session again.");
	}

	/**
	 * Checks that a word of a command names no program or script file by a path relative to the session's project, whose
	 * commands may change the file. A word that holds an expansion, or that names a home folder, passes.
	 *
	 * @param command the command
	 * @param word    the word that names the program or script file
	 * @throws SessionRefusedException if the word is a relative path, which is also what a bare name is when the file is
	 *                                 read from the current folder
	 */
	private void requireNoRelativePath(CredentialCommand command, ShellCommand.ProgramWord word)
		throws SessionRefusedException
	{
		String text = word.text();
		// The shell knows what an expansion leads to only when the helper runs
		if (word.expands() || word.startsWithTilde() || text.isBlank() || isAbsolute(text))
			return;
		boolean isWindowsPath = programs.platform().isWindows() &&
			(text.contains("\\") || CommandPaths.isDriveRelative(text));
		boolean isPath = text.contains("/") || isWindowsPath;
		if (word.lookup() == ShellCommand.Lookup.CURRENT_FOLDER || isPath)
		{
			throw helperRefusal(command, "runs " + text +
				", a path relative to the session's project, which its commands may change");
		}
	}

	/**
	 * Indicates whether a word of the helper's command is an absolute path, as the shell that runs the helper reads it.
	 *
	 * @param word the word, without quotes
	 * @return {@code true} if it starts with {@code /} or, on Windows, with a drive letter, a colon and a separator
	 */
	private boolean isAbsolute(String word)
	{
		return word.startsWith("/") || (programs.platform().isWindows() && isDriveAbsolute(word));
	}

	/**
	 * Checks a program or script file that a command runs under a session with a sandbox. A word that holds an expansion,
	 * such as {@code $PWD/print-key} or {@code ~+/print-key}, is refused: CAT cannot tell which file it names.
	 *
	 * @param command the command
	 * @param word    the word that names the program or script file, which is no relative path
	 * @param check   the check of the command
	 * @throws PolicyRefusal           if a session's commands may change the file that the word names, or if no folder of
	 *                                 the {@code PATH} holds a bare name that {@code .} or {@code source} reads
	 * @throws SessionRefusedException if the word holds an expansion, or if the platform is Windows and the word begins
	 *                                 with {@code /} without naming a drive
	 * @throws IOException             if the file cannot be resolved
	 */
	private void requireTrustedProgram(CredentialCommand command, ShellCommand.ProgramWord word,
		UnsandboxedCommandCheck check) throws IOException, PolicyRefusal
	{
		String text = word.text();
		// The shell reads every ~ prefix but ~/ as a folder that only it knows, such as ~+ for the current one
		boolean namesUnknownFolder = word.startsWithTilde() && !text.startsWith("~/");
		if (word.expands() || namesUnknownFolder)
			throw helperRefusal(command, "names a program or script through an expansion");
		if (text.isBlank())
			return;
		Path file;
		if (word.startsWithTilde())
			file = source.directory().resolve(text.substring(1).replaceFirst("^/+", ""));
		else if (isAbsolute(text))
			file = programPath(command, text);
		else
		{
			if (word.lookup() == ShellCommand.Lookup.SOURCED_FILE)
				check.requireTrustedSourcedName(text);
			else
				check.requireTrustedBareName(text);
			return;
		}
		if (word.lookup() != ShellCommand.Lookup.PROGRAM)
		{
			check.requireTrustedFile(file);
			return;
		}
		for (Path candidate : shellPrograms(file))
		{
			// A file that the commands may create here would run in place of the one that the shell takes later
			check.requireTrustedFile(candidate);
			if (Files.isRegularFile(candidate))
				return;
		}
	}

	/**
	 * Checks that the commands of no session that the check covers may change a file that a command names, whatever the
	 * command does with the file. A device or a pipe that the command names passes.
	 *
	 * @param command the command
	 * @param check   the check of the command
	 * @throws PolicyRefusal if a session's commands may change, replace or create one of the files
	 * @throws IOException   if a path cannot be read
	 */
	private void requireUnchangeableNamedFiles(CredentialCommand command, UnsandboxedCommandCheck check)
		throws IOException, PolicyRefusal
	{
		List<String> names = CommandPaths.toOpenedNames(ShellCommand.fileNameCandidates(command.text()),
			ShellCommand.findShellCodes(command.text()), programs.platform());
		for (String candidate : names)
		{
			Optional<Path> named = findNamedFile(candidate, source, programs.platform());
			if (named.isEmpty())
				continue;
			Path file = named.get();
			boolean isDeviceOrPipe = Files.exists(file) && !Files.isRegularFile(file) && !Files.isDirectory(file);
			if (!isDeviceOrPipe)
				check.requireUnchangeableFile(file);
		}
	}

	/**
	 * Returns the file that an absolute path in a command names. The shell of Git for Windows reads {@code /c/tools} as
	 * {@code C:/tools}.
	 *
	 * @param command the command
	 * @param word    the path, as the command spells it without quotes
	 * @return the file
	 * @throws SessionRefusedException if the platform is Windows and the path begins with {@code /} without naming a
	 *                                 drive
	 */
	private Path programPath(CredentialCommand command, String word) throws SessionRefusedException
	{
		if (!programs.platform().isWindows() || !word.startsWith("/"))
			return Path.of(word);
		Optional<Path> drivePath = CommandPaths.findDrivePath(word).map(Path::of);
		if (drivePath.isPresent())
			return drivePath.get();
		throw new SessionRefusedException("CAT does not start the session: CAT cannot tell which file " + word +
			" names in the " + command.setting() + " of " + settings + ", because only the shell of Git for Windows " +
			"knows what such a path leads to. Name the program by its Windows path, such as C:/Tools/program.exe, then " +
			"start the session again.");
	}

	/**
	 * Returns the {@code PATH} on which the helper's programs were found, as a POSIX shell reads it.
	 *
	 * @return the folders, separated by colons, or {@code null} without a {@code PATH}
	 */
	private String shellSearchPath()
	{
		Platform platform = programs.platform();
		String path = platform.environment(programs.searchEnvironment()).get("PATH");
		if (path == null || !platform.isWindows())
			return path;
		return Arrays.stream(path.split(";")).
			map(ClaudeAuthentication::shellFolder).
			collect(Collectors.joining(":"));
	}

	/**
	 * Returns a folder of a Windows {@code PATH} as the shell of Git for Windows reads it.
	 *
	 * @param folder the folder's Windows path
	 * @return the path with forward slashes, and with a drive such as {@code C:} written as {@code /C}
	 */
	private static String shellFolder(String folder)
	{
		String slashed = folder.replace('\\', '/');
		if (isDriveAbsolute(slashed))
			return "/" + slashed.charAt(0) + slashed.substring(2);
		return slashed;
	}

	/**
	 * Returns the record of the session's authentication: the source home, the names of the parts that the session
	 * receives, which are the base URL when the source sets one, the part that Claude Code's order selects and, with a
	 * selected helper, its key lifetime when the source sets one.
	 *
	 * @return the evidence
	 */
	public AuthenticationEvidence evidence()
	{
		List<String> parts = new ArrayList<>();
		if (baseUrl != null)
			parts.add(BASE_URL);
		parts.add(selected);
		if (helperLifetime != null)
			parts.add(HELPER_LIFETIME);
		return new AuthenticationEvidence(source.directory(), parts);
	}

	@Override
	public String toString()
	{
		return "ClaudeAuthentication{source=" + source.directory() + ", settings=" + settings + ", parts=" +
			evidence().parts() + "}";
	}

	/**
	 * A command for a credential that Claude Code runs itself.
	 *
	 * @param setting the setting that names the command, such as {@code apiKeyHelper}
	 * @param text    the shell command that runs it
	 */
	private record CredentialCommand(String setting, String text)
	{
	}

	/**
	 * The programs that a session's {@code apiKeyHelper} runs, and the environment on whose {@code PATH} they were
	 * found. Each program is the absolute path of the file that the {@code PATH} leads to, or the program's bare name
	 * when the {@code PATH} leads to no file of it by an absolute path.
	 *
	 * @param env               runs the source's helper with the source home as its home folder
	 * @param sh                runs the source's helper as a shell command
	 * @param cat               prints the session's key file
	 * @param searchEnvironment the environment of the session's Claude process before a launch adds a folder to its
	 *                          {@code PATH}, on which the programs of the helper's own commands are looked up too
	 * @param platform          the platform that the session runs on
	 */
	private record HelperPrograms(Path env, Path sh, Path cat, Map<String, String> searchEnvironment,
		Platform platform)
	{
		/**
		 * Finds the programs on the {@code PATH} that the session's Claude process receives before a launch adds a folder
		 * to it.
		 *
		 * @param environment the runner's environment
		 * @param platform    the platform that the session runs on
		 * @return the programs
		 */
		private static HelperPrograms find(Map<String, String> environment, Platform platform)
		{
			Map<String, String> session = Map.copyOf(ClaudeProcessEnvironment.baseEnvironment(environment));
			return new HelperPrograms(find("env", session, platform), find("sh", session, platform),
				find("cat", session, platform), session, platform);
		}

		/**
		 * Finds one program on a session's {@code PATH}.
		 *
		 * @param name     the program's name
		 * @param session  the environment of the session's Claude process
		 * @param platform the platform that the session runs on
		 * @return the absolute path of the program's file, or its name if the {@code PATH} leads to no file of it by an
		 *   absolute path
		 */
		private static Path find(String name, Map<String, String> session, Platform platform)
		{
			Path found = Path.of(platform.findProgram(name, session));
			if (found.isAbsolute())
				return found;
			return Path.of(name);
		}
	}
}
