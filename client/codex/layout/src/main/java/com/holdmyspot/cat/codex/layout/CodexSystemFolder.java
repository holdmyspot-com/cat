package com.holdmyspot.cat.codex.layout;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.WindowsRegistry;
import com.holdmyspot.cat.common.runner.HarnessEnvironment;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

/**
 * Where Codex reads its machine-wide files, which an administrator manages for every user of the machine.
 * <p>
 * Codex reads the folder of {@code /etc/codex} on Linux and macOS. On Windows it reads {@code OpenAI\Codex} below the
 * machine's program data folder, which it asks Windows for, or below {@code C:\ProgramData} when Windows does not name
 * one. CAT finds the program data folder through the {@code ProgramData} environment variable, which Windows sets to
 * that folder. A process can start another with a different value or without the variable, and Codex's shell
 * environment policy can do the same to the commands of a session, so the folder that CAT names can then differ from
 * the one that Codex reads. When the variable is unset, blank or not an absolute path, CAT takes
 * {@code C:\ProgramData} and {@link #fallbackCause()} says why.
 * <p>
 * Windows has no machine-wide managed configuration file. The registry value {@code RequirementsPath} of
 * {@code HKEY_LOCAL_MACHINE} key {@code SOFTWARE\Policies\OpenAI\Codex}, read from the 64-bit view, moves the
 * requirements file.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe if the registry lookup that it was given is.
 */
public final class CodexSystemFolder
{
	/**
	 * The name of the machine-wide configuration file, which has the lowest precedence of the configuration layers.
	 */
	private static final String CONFIG_FILE = "config.toml";
	/**
	 * The name of the machine-wide managed configuration file, whose values override the session's own.
	 */
	private static final String MANAGED_CONFIG_FILE = "managed_config.toml";
	/**
	 * The name of the machine-wide requirements file, whose constraints bind the session.
	 */
	private static final String REQUIREMENTS_FILE = "requirements.toml";
	/**
	 * The name of the machine-wide hooks file, whose commands Codex runs on events of every session.
	 */
	private static final String HOOKS_FILE = "hooks.json";
	/**
	 * The name of the machine-wide folder of exec policy rules, which decide which commands Codex runs with more access.
	 */
	private static final String RULES_FOLDER = "rules";
	/**
	 * The name of the machine-wide folder of subagent roles.
	 */
	private static final String AGENTS_FOLDER = "agents";
	/**
	 * The name of the machine-wide folder of skills.
	 */
	private static final String SKILLS_FOLDER = "skills";
	/**
	 * Codex's machine-wide folder on a platform whose paths start at a root.
	 */
	private static final String ROOTED_FOLDER = "/etc/codex";
	/**
	 * The program data folder that Codex falls back to when Windows does not name one, and that CAT takes when the
	 * {@code ProgramData} variable names no absolute folder.
	 */
	private static final String FALLBACK_PROGRAM_DATA = "C:\\ProgramData";
	/**
	 * The registry key below {@code HKEY_LOCAL_MACHINE} that holds Codex's policy values on Windows.
	 */
	private static final String POLICY_KEY = "SOFTWARE\\Policies\\OpenAI\\Codex";
	/**
	 * The registry value that moves the requirements file.
	 */
	private static final String REQUIREMENTS_VALUE = "RequirementsPath";

	/**
	 * Reads the registry of Windows.
	 */
	@FunctionalInterface
	public interface RegistryLookup
	{
		/**
		 * Reads a text value of {@code HKEY_LOCAL_MACHINE}, from the 64-bit view of the registry.
		 *
		 * @param subkey the key below {@code HKEY_LOCAL_MACHINE}
		 * @param name   the value's name
		 * @return the value as it is stored, with the environment variables of an expandable value left
		 *         unexpanded, or empty if the key or the value does not exist
		 * @throws IOException if the registry cannot be read for another reason
		 */
		Optional<String> machineText(String subkey, String name) throws IOException;
	}

	private final Path folder;
	private final boolean managedConfig;
	private final RegistryLookup registry;
	private final Optional<String> fallbackCause;

	/**
	 * Creates the folder.
	 *
	 * @param folder        the folder that holds the machine-wide files
	 * @param managedConfig {@code true} if the platform has a machine-wide managed configuration file
	 * @param registry      reads the value that moves the requirements file, or finds none if the platform has no
	 *                      such value
	 * @param fallbackCause why the folder is the one that Codex falls back to, or empty if it is not a fallback
	 */
	private CodexSystemFolder(Path folder, boolean managedConfig, RegistryLookup registry,
		Optional<String> fallbackCause)
	{
		this.folder = folder;
		this.managedConfig = managedConfig;
		this.registry = registry;
		this.fallbackCause = fallbackCause;
	}

	/**
	 * Returns the machine-wide folder of the machine that runs this process.
	 *
	 * @param environment the environment of the process, which names the program data folder on Windows
	 * @return the folder
	 * @throws NullPointerException if {@code environment} is null
	 */
	public static CodexSystemFolder ofThisMachine(Map<String, String> environment)
	{
		return of(Platform.current(), environment, WindowsRegistry::machineText);
	}

	/**
	 * Returns the machine-wide folder of a platform. For Windows it is below the folder that the {@code ProgramData}
	 * variable of {@code environment} names, whatever the case of the variable's name, or below {@code C:\ProgramData}
	 * when the variable is unset, blank or not an absolute path, which {@link #fallbackCause()} then reports.
	 *
	 * @param platform    the platform whose Codex reads the folder
	 * @param environment the environment of the process that asks; read only for Windows
	 * @param registry    reads the registry of Windows; called only for Windows
	 * @return the folder
	 * @throws NullPointerException if any argument is null
	 */
	public static CodexSystemFolder of(Platform platform, Map<String, String> environment, RegistryLookup registry)
	{
		requireThat(platform, "platform").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(registry, "registry").isNotNull();
		if (!platform.isWindows())
			return at(Path.of(ROOTED_FOLDER));
		String value = platform.environment(environment).
			getOrDefault(HarnessEnvironment.PROGRAM_DATA_VARIABLE, "");
		Optional<Path> named = absolutePath(value);
		Path folder = named.orElseGet(() -> Path.of(FALLBACK_PROGRAM_DATA)).resolve("OpenAI").resolve("Codex");
		Optional<String> cause = Optional.empty();
		if (named.isEmpty())
		{
			String problem = "is not an absolute path (" + value + ")";
			if (value.isBlank())
				problem = "is unset or blank";
			cause = Optional.of("the " + HarnessEnvironment.PROGRAM_DATA_VARIABLE + " environment variable " + problem +
				", so CAT reads Codex's machine-wide files from " + folder + ", where Codex itself looks when Windows " +
				"names no program data folder");
		}
		return new CodexSystemFolder(folder, false, registry, cause);
	}

	/**
	 * Returns the absolute path that a text spells.
	 *
	 * @param text the text
	 * @return the path, or empty if the text is blank, is not a path or spells a relative path
	 */
	private static Optional<Path> absolutePath(String text)
	{
		if (text.isBlank())
			return Optional.empty();
		try
		{
			return Optional.of(Path.of(text)).filter(Path::isAbsolute);
		}
		catch (InvalidPathException _)
		{
			return Optional.empty();
		}
	}

	/**
	 * Returns a folder that holds all the machine-wide files and folders, such as a folder that a test or an installer
	 * names in place of the machine's.
	 *
	 * @param folder the folder
	 * @return the folder, which the registry never moves a file out of
	 * @throws NullPointerException if {@code folder} is null
	 */
	public static CodexSystemFolder at(Path folder)
	{
		requireThat(folder, "folder").isNotNull();
		return new CodexSystemFolder(folder, true, (_, _) -> Optional.empty(), Optional.empty());
	}

	/**
	 * Returns the folder that holds the machine-wide files.
	 *
	 * @return the folder
	 */
	public Path folder()
	{
		return folder;
	}

	/**
	 * Returns the machine-wide configuration file, which may not exist.
	 *
	 * @return the file
	 */
	public Path config()
	{
		return folder.resolve(CONFIG_FILE);
	}

	/**
	 * Returns the machine-wide managed configuration file, which may not exist.
	 *
	 * @return the file, or empty if the platform has none
	 */
	public Optional<Path> managedConfig()
	{
		if (managedConfig)
			return Optional.of(folder.resolve(MANAGED_CONFIG_FILE));
		return Optional.empty();
	}

	/**
	 * Returns the machine-wide hooks file, which may not exist.
	 *
	 * @return the file
	 */
	public Path hooks()
	{
		return folder.resolve(HOOKS_FILE);
	}

	/**
	 * Returns the machine-wide folder of exec policy rules, which may not exist.
	 *
	 * @return the folder
	 */
	public Path rules()
	{
		return folder.resolve(RULES_FOLDER);
	}

	/**
	 * Returns the machine-wide folder of subagent roles, which may not exist.
	 *
	 * @return the folder
	 */
	public Path agents()
	{
		return folder.resolve(AGENTS_FOLDER);
	}

	/**
	 * Returns the machine-wide folder of skills, which may not exist.
	 *
	 * @return the folder
	 */
	public Path skills()
	{
		return folder.resolve(SKILLS_FOLDER);
	}

	/**
	 * Returns the machine-wide requirements file, which may not exist. On Windows the registry value
	 * {@code RequirementsPath} moves it, and a key or value that does not exist leaves it in the folder. Codex
	 * reads the value as it is stored, so a value that names an environment variable, such as
	 * {@code %ProgramData%\OpenAI\Codex\requirements.toml}, is a relative path to Codex, which refuses it, and CAT
	 * refuses it as well.
	 *
	 * @return the file
	 * @throws IOException if the registry cannot be read, or its value is not an absolute path, so that CAT cannot
	 *                     tell which file Codex reads
	 */
	public Path requirements() throws IOException
	{
		Optional<String> value;
		try
		{
			value = registry.machineText(POLICY_KEY, REQUIREMENTS_VALUE);
		}
		catch (IOException e)
		{
			throw new IOException("CAT cannot read the registry value " + REQUIREMENTS_VALUE + " of HKLM\\" + POLICY_KEY +
				", which moves Codex's requirements file: " + e.getMessage(), e);
		}
		if (value.isEmpty())
			return folder.resolve(REQUIREMENTS_FILE);
		Path moved;
		try
		{
			moved = Path.of(value.get());
		}
		catch (InvalidPathException e)
		{
			throw new IOException("The registry value " + REQUIREMENTS_VALUE + " of HKLM\\" + POLICY_KEY + " is " +
				"not a path (" + value.get() + "), so CAT cannot tell where Codex's requirements file is", e);
		}
		if (!moved.isAbsolute())
		{
			throw new IOException("The registry value " + REQUIREMENTS_VALUE + " of HKLM\\" + POLICY_KEY + " is " +
				"the relative path " + value.get() + ", which Codex refuses, so CAT cannot tell where Codex's " +
				"requirements file is");
		}
		return moved;
	}

	/**
	 * Returns why the folder is the one that Codex falls back to, which CAT can only guess is the one that Codex reads.
	 *
	 * @return the reason, a clause without a final period, or empty if the folder is not a fallback
	 */
	public Optional<String> fallbackCause()
	{
		return fallbackCause;
	}
}
