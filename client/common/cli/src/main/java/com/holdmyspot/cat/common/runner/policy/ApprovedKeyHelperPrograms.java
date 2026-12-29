package com.holdmyspot.cat.common.runner.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.US_ASCII;

import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.Platform;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Pattern;

/**
 * Decides which programs the key helper of a sandboxed requesting session may run. A key helper is the command by which
 * a user's settings have a harness obtain a key, and it runs outside every sandbox. Its program passes if it is one of
 * these:
 * <ul>
 * <li>{@code cat}, {@code security}, {@code secret-tool} or {@code op};</li>
 * <li>a script file that the command names by an absolute path or a path under {@code ~/}: a file that starts with
 * {@code #!}, or on Windows one whose name ends in {@code .cmd} or {@code .bat}. A script file under the name of a
 * program that runs other code, such as {@code npx}, {@code docker} or an interpreter, does not pass as a script
 * file;</li>
 * <li>a program that the user added to the file that {@link #additionsFile} names.</li>
 * </ul>
 * A program that is a symbolic link must pass under the name of its final target too. Names are compared as they are,
 * and on Windows without case and without the extension {@code .exe}, {@code .cmd} or {@code .bat}.
 * <p>
 * {@code op} and {@code security} can run other programs, and {@code secret-tool} can change the key store. So under
 * these names a program that does not pass as a script file passes only to read a value: as {@code op read ...},
 * {@code op item get ...}, {@code security find-generic-password ...}, {@code security find-internet-password ...} or
 * {@code secret-tool lookup ...}, with these words as its first arguments. An {@code op} form passes only without the
 * options that write a file: {@code -o}, {@code --out-file}, {@code --file-mode}, {@code -f} and {@code --force}. Any
 * other form passes only for a name that the user added.
 * <p>
 * Which arguments of a helper name files depends on the same programs and forms, so {@link #findFileNames} decides that
 * too.
 * <p>
 * The file of added programs is JSON, such as {@code {"format_version": 1, "programs": ["git"]}}, whose names hold no
 * folder. CAT reads it only for a program that does not pass without it, and only if the commands of no requesting
 * session may write it or move another file into its place. A missing or empty file adds no program.
 * <p>
 * Who may change the program or the script file is not part of this decision.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class ApprovedKeyHelperPrograms
{
	/**
	 * The programs that pass without the user adding them: they read a key from a file, from the key store of macOS or of
	 * a Linux desktop, or from 1Password.
	 */
	private static final Set<String> BUILT_IN_NAMES = Set.of("cat", "security", "secret-tool", "op");
	/**
	 * An argument of 1Password's {@code op} that writes the value it reads to a file, or says how it does:
	 * {@code --out-file}, {@code --file-mode} or {@code --force}, alone or with {@code =} and a value, or one-letter
	 * options written together that hold {@code o}, the short form of {@code --out-file}, or {@code f}, that of
	 * {@code --force}. In the forms that read a value, {@code -o} is the only one-letter option that takes a value, so no
	 * other option's attached value can hold these letters. An {@code op} command with such an argument is refused.
	 */
	private static final Pattern OP_FILE_OPTION = Pattern.compile("--(out-file|file-mode|force)(=.*)?|-[^-=]*[of].*",
		Pattern.DOTALL);
	/**
	 * The programs that read a value from a key store. A command of theirs that reads one names what it reads by bare
	 * words, which name no file.
	 */
	private static final Set<String> KEY_STORE_NAMES = Set.of("security", "secret-tool", "op");
	/**
	 * The one-letter options of {@code security find-generic-password} and {@code security find-internet-password} that
	 * take no value. Each other one takes a value: the rest of its word, or else the next word.
	 */
	private static final String SECURITY_FLAGS = "gw";
	/**
	 * The version of the format of the file of added programs.
	 */
	private static final int FORMAT_VERSION = 1;
	/**
	 * The largest size of the file of added programs, far above that of a list of program names.
	 */
	private static final int MAXIMUM_ADDITIONS_BYTES = 64 * 1024;
	/**
	 * The extension with which Windows names a program or a batch file.
	 */
	private static final Pattern WINDOWS_EXTENSION = Pattern.compile("\\.(exe|cmd|bat)$");

	/**
	 * Returns the file in which a user adds programs that a key helper may run.
	 *
	 * @param userHome the user's home folder
	 * @return the file, which need not exist
	 * @throws NullPointerException if {@code userHome} is null
	 */
	public static Path additionsFile(Path userHome)
	{
		requireThat(userHome, "userHome").isNotNull();
		return userHome.resolve(".cat/key_helper_programs.json");
	}

	/**
	 * Returns the candidates of a key helper that may name a file, out of the names that the helper's words hold. A
	 * command by which {@code security}, {@code secret-tool} or {@code op} reads a value, in a form that this class
	 * accepts, names what it reads by bare words, such as {@code claude} in
	 * {@code security find-generic-password -s claude -w}. So of such a command only these candidates may name a file:
	 * one with a folder separator, one that starts with {@code ~}, the value of the {@code --config} option of
	 * {@code op}, and the keychains that {@code security} takes after its options. Of every other command, including a
	 * script file under one of these names, every candidate may name a file.
	 *
	 * @param platform    the platform that the runner runs on
	 * @param helperWords the key helper's words without their quotes: the word that names the program, followed by its
	 *                    arguments
	 * @param programFile the file that the first word leads to, as an absolute path, or {@code null} if it leads to none
	 * @param candidates  the names that the helper's words hold
	 * @return the candidates that may name a file, in their order
	 * @throws NullPointerException     if {@code platform}, {@code helperWords} or {@code candidates} are null
	 * @throws IllegalArgumentException if {@code helperWords} is empty
	 * @throws IOException              if the program's file or a symbolic link cannot be read
	 */
	public static List<String> findFileNames(Platform platform, List<String> helperWords, Path programFile,
		List<String> candidates) throws IOException
	{
		requireThat(platform, "platform").isNotNull();
		requireThat(helperWords, "helperWords").isNotEmpty();
		requireThat(candidates, "candidates").isNotNull();

		String program = helperWords.getFirst();
		Set<String> names = toNames(platform, program, findRenamedTarget(platform, program, programFile).orElse(null));
		List<String> arguments = helperWords.subList(1, helperWords.size());
		boolean readsKeyStore = KEY_STORE_NAMES.containsAll(names) &&
			names.stream().allMatch(name -> acceptsArguments(name, arguments)) &&
			!isScriptNamedByPath(platform, program, programFile, names);
		if (!readsKeyStore)
			return List.copyOf(candidates);
		Set<String> fileNames = new HashSet<>();
		for (String word : findFileWords(toName(platform, program), arguments))
			fileNames.addAll(ShellCommand.namesIn(word));
		return candidates.stream().
			filter(name -> isPath(platform, name) || name.startsWith("~") || fileNames.contains(name)).
			toList();
	}

	private final JsonMapper json;
	private final Map<String, String> environment;
	private final Platform platform;

	/**
	 * Creates the decision for one runner.
	 *
	 * @param json        the parser of the file of added programs
	 * @param environment the runner's environment, whose home folder holds the file of added programs
	 * @param platform    the platform that the runner runs on
	 * @throws NullPointerException if any of the arguments are null
	 */
	public ApprovedKeyHelperPrograms(JsonMapper json, Map<String, String> environment, Platform platform)
	{
		requireThat(json, "json").isNotNull();
		requireThat(environment, "environment").isNotNull();
		requireThat(platform, "platform").isNotNull();
		this.json = json;
		this.environment = Map.copyOf(environment);
		this.platform = platform;
	}

	/**
	 * Refuses a key helper's program that does not pass.
	 *
	 * @param helperWords the key helper's words without their quotes: the word that names the program, followed by its
	 *                    arguments
	 * @param programFile the file that the first word leads to, as an absolute path, or {@code null} if it leads to none
	 * @param readings    what the commands of each requesting session may write
	 * @param recovery    how the user replaces the key helper by one that passes, as a sentence without its final period
	 * @throws NullPointerException     if {@code helperWords}, {@code readings} or {@code recovery} are null
	 * @throws IllegalArgumentException if {@code helperWords} is empty or {@code recovery} is blank
	 * @throws PolicyRefusal            if the program does not pass. The reason is the predicate of a sentence whose
	 *                                  subject is the key helper, and the fix names the file of added programs and says
	 *                                  that a program there runs outside every sandbox. This includes a program that only
	 *                                  that file could pass, while the commands of a requesting session may change the
	 *                                  file or the file does not hold a list of programs.
	 * @throws IOException              if the program's file, a symbolic link or the file of added programs cannot be
	 *                                  read
	 */
	public void requireApproved(List<String> helperWords, Path programFile, List<ParentPolicy> readings,
		String recovery) throws IOException, PolicyRefusal
	{
		requireThat(helperWords, "helperWords").isNotEmpty();
		requireThat(readings, "readings").isNotNull();
		requireThat(recovery, "recovery").isNotBlank();

		String program = helperWords.getFirst();
		Path target = findRenamedTarget(platform, program, programFile).orElse(null);
		Set<String> names = toNames(platform, program, target);
		List<String> arguments = helperWords.subList(1, helperWords.size());
		List<String> refusedForms = names.stream().
			filter(name -> !acceptsArguments(name, arguments)).
			toList();
		boolean passesAsBuiltIn = refusedForms.isEmpty() && BUILT_IN_NAMES.containsAll(names);
		// A script file holds the user's own logic, so its name does not limit its arguments
		if (passesAsBuiltIn || isScriptNamedByPath(platform, program, programFile, names))
			return;

		Path additions = findAdditionsFile().orElse(null);
		Set<String> approved = new HashSet<>(BUILT_IN_NAMES);
		approved.removeAll(refusedForms);
		if (additions != null && hasContent(additions))
		{
			requireUnchangeable(additions, program, readings, recovery);
			approved.addAll(readAdditions(additions, program, recovery));
		}
		List<String> unapproved = names.stream().filter(name -> !approved.contains(name)).toList();
		if (unapproved.isEmpty())
			return;
		List<String> forms = unapproved.stream().
			filter(refusedForms::contains).
			map(ApprovedKeyHelperPrograms::describeAcceptedForms).
			toList();
		if (!forms.isEmpty())
			throw formRefusal(program, target, forms, unapproved, additions, recovery);
		throw unapprovedRefusal(program, target, unapproved, additions, recovery);
	}

	/**
	 * Returns the words of a key store's command that name a file or folder by their position or option.
	 *
	 * @param name      the program's name, one of {@link #KEY_STORE_NAMES}
	 * @param arguments the program's arguments, in a form that {@link #acceptsArguments} accepts
	 * @return the words, each of which may hold the file's name after {@code =}
	 */
	private static List<String> findFileWords(String name, List<String> arguments)
	{
		return switch (name)
		{
			case "op" -> findOpConfiguration(arguments);
			// The first argument is the subcommand
			case "security" -> findKeychains(arguments.subList(1, arguments.size()));
			case "secret-tool" -> List.of();
			default -> throw new AssertionError("Not a key store's program: " + name);
		};
	}

	/**
	 * Returns the words by which an {@code op} command names the folder of its configuration.
	 *
	 * @param arguments the arguments of {@code op}
	 * @return each value of {@code --config}, either as its own word or in one word with the option and {@code =}
	 */
	private static List<String> findOpConfiguration(List<String> arguments)
	{
		List<String> words = new ArrayList<>();
		for (int i = 0; i < arguments.size(); ++i)
		{
			String argument = arguments.get(i);
			if (argument.startsWith("--config="))
				words.add(argument);
			else if (argument.equals("--config") && i < arguments.size() - 1)
				words.add(arguments.get(i + 1));
		}
		return words;
	}

	/**
	 * Returns the keychains that a {@code security} command that reads a password searches: the words after its options,
	 * which {@code --} or the first word that is no option ends.
	 *
	 * @param arguments the arguments after the subcommand
	 * @return the keychains
	 */
	private static List<String> findKeychains(List<String> arguments)
	{
		int next = 0;
		while (next < arguments.size())
		{
			String word = arguments.get(next);
			if (word.equals("--"))
				return arguments.subList(next + 1, arguments.size());
			boolean isOption = word.length() > 1 && word.startsWith("-");
			if (!isOption)
				return arguments.subList(next, arguments.size());
			if (takesValueFromNextWord(word))
				next += 2;
			else
				++next;
		}
		return List.of();
	}

	/**
	 * Indicates whether a word of one-letter options of {@code security} takes the next word as a value.
	 *
	 * @param options the word, which starts with {@code -}
	 * @return {@code true} if its last letter is the first one that takes a value
	 */
	private static boolean takesValueFromNextWord(String options)
	{
		for (int i = 1; i < options.length(); ++i)
		{
			if (SECURITY_FLAGS.indexOf(options.charAt(i)) == -1)
				return i == options.length() - 1;
		}
		return false;
	}

	/**
	 * Indicates whether a program's name lets the program pass with its arguments.
	 *
	 * @param name      the name under which the program is approved
	 * @param arguments the program's arguments
	 * @return {@code false} if the name is one of a program that passes only to read a value and the arguments are not
	 *   those of reading one
	 */
	private static boolean acceptsArguments(String name, List<String> arguments)
	{
		return switch (name)
		{
			case "op" ->
			{
				boolean readsValue = startsWith(arguments, "read") || startsWith(arguments, "item", "get");
				yield readsValue && arguments.stream().noneMatch(OP_FILE_OPTION.asMatchPredicate());
			}
			case "security" -> startsWith(arguments, "find-generic-password") ||
				startsWith(arguments, "find-internet-password");
			case "secret-tool" -> startsWith(arguments, "lookup");
			default -> true;
		};
	}

	/**
	 * Indicates whether a program's first arguments are some words.
	 *
	 * @param arguments the program's arguments
	 * @param words     the words
	 * @return {@code true} if the arguments start with the words
	 */
	private static boolean startsWith(List<String> arguments, String... words)
	{
		return arguments.size() >= words.length && arguments.subList(0, words.length).equals(List.of(words));
	}

	/**
	 * Describes the forms in which a program that passes only to read a value does so without the user adding it.
	 *
	 * @param name the program's name, one that {@link #acceptsArguments} refuses with some arguments
	 * @return the words with which a message names the forms
	 */
	private static String describeAcceptedForms(String name)
	{
		return switch (name)
		{
			case "op" -> "op only as `op read ...` or `op item get ...`, without `-o`, `--out-file`, `--file-mode`, `-f` " +
				"or `--force`";
			case "security" ->
				"security only as `security find-generic-password ...` or `security find-internet-password ...`";
			case "secret-tool" -> "secret-tool only as `secret-tool lookup ...`";
			default -> throw new AssertionError("Every form of this program passes: " + name);
		};
	}

	/**
	 * Returns the final target of a program's symbolic links, if it has another name than the program.
	 *
	 * @param platform    the platform that the runner runs on
	 * @param program     the word that names the program
	 * @param programFile the program's file, or {@code null}
	 * @return the target, or empty if there is no such file or its target has the program's name
	 * @throws IOException if a symbolic link cannot be read
	 */
	private static Optional<Path> findRenamedTarget(Platform platform, String program, Path programFile)
		throws IOException
	{
		if (programFile == null || !Files.exists(programFile))
			return Optional.empty();
		String name = toName(platform, program);
		return Optional.of(programFile.toRealPath()).
			filter(target -> !toName(platform, target.toString()).equals(name));
	}

	/**
	 * Returns the names under which a program must be approved.
	 *
	 * @param platform the platform that the runner runs on
	 * @param program  the word that names the program
	 * @param target   the target of the program's links, if it has another name than the program, or else {@code null}
	 * @return the program's name, followed by the target's
	 */
	private static Set<String> toNames(Platform platform, String program, Path target)
	{
		Set<String> names = new LinkedHashSet<>();
		names.add(toName(platform, program));
		if (target != null)
			names.add(toName(platform, target.toString()));
		return names;
	}

	/**
	 * Returns the name under which a program is approved.
	 *
	 * @param platform the platform that the runner runs on
	 * @param program  a bare name or a path of the program
	 * @return the file's name, which on Windows is in lower case and without a program's extension
	 */
	private static String toName(Platform platform, String program)
	{
		int separator = program.lastIndexOf('/');
		if (platform.isWindows())
			separator = Math.max(separator, program.lastIndexOf('\\'));
		String fileName = program.substring(separator + 1);
		if (!platform.isWindows())
			return fileName;
		return WINDOWS_EXTENSION.matcher(fileName.toLowerCase(Locale.ROOT)).replaceFirst("");
	}

	/**
	 * Indicates whether a program is a script file that the key helper names by its path and that passes as one.
	 *
	 * @param platform    the platform that the runner runs on
	 * @param program     the word that names the program
	 * @param programFile the program's file, or {@code null}
	 * @param names       the names of the program and of the target of its links
	 * @return {@code true} for such a script file
	 * @throws IOException if the file cannot be read
	 */
	private static boolean isScriptNamedByPath(Platform platform, String program, Path programFile, Set<String> names)
		throws IOException
	{
		if (!isPath(platform, program) || programFile == null || !Files.isRegularFile(programFile) ||
			names.stream().anyMatch(CodeRunningPrograms::includes))
		{
			return false;
		}
		if (platform.isWindows())
		{
			String fileName = programFile.toString().toLowerCase(Locale.ROOT);
			if (fileName.endsWith(".cmd") || fileName.endsWith(".bat"))
				return true;
		}
		try (InputStream input = Files.newInputStream(programFile))
		{
			return new String(input.readNBytes(2), US_ASCII).equals("#!");
		}
	}

	/**
	 * Indicates whether a word holds a folder separator.
	 *
	 * @param platform the platform that the runner runs on
	 * @param word     the word
	 * @return {@code true} if the word holds {@code /}, or on Windows a backslash
	 */
	private static boolean isPath(Platform platform, String word)
	{
		return word.contains("/") || (platform.isWindows() && word.contains("\\"));
	}

	/**
	 * Returns the file of added programs in the runner's home folder.
	 *
	 * @return the file, which need not exist, or empty if the environment names no home folder by an absolute path
	 */
	private Optional<Path> findAdditionsFile()
	{
		String home = platform.environment(environment).get(platform.homeVariable());
		if (home == null || home.isBlank())
			return Optional.empty();
		return Optional.of(Path.of(home)).filter(Path::isAbsolute).map(ApprovedKeyHelperPrograms::additionsFile);
	}

	/**
	 * Indicates whether the file of added programs exists and is not empty. A sandbox that protects a missing path can
	 * leave an empty file there while a command runs.
	 *
	 * @param additions the file
	 * @return {@code true} if there is something to read in the file
	 * @throws IOException if the file's size cannot be read
	 */
	private static boolean hasContent(Path additions) throws IOException
	{
		return Files.exists(additions) && Files.size(additions) > 0;
	}

	/**
	 * Checks that the commands of no requesting session may change the file of added programs.
	 *
	 * @param additions the file
	 * @param program   the word that names the program that only the file could approve
	 * @param readings  what the commands of each requesting session may write
	 * @param recovery  how the user replaces the key helper
	 * @throws PolicyRefusal if a session's commands may change, replace or create the file
	 * @throws IOException   if a symbolic link cannot be read
	 */
	private void requireUnchangeable(Path additions, String program, List<ParentPolicy> readings, String recovery)
		throws IOException, PolicyRefusal
	{
		try
		{
			new UnsandboxedCommandCheck(environment, readings, "the command").requireUnchangeableFile(additions);
		}
		catch (PolicyRefusal e)
		{
			PolicyRefusal refusal = new PolicyRefusal("runs " + program + ", which only " + additions +
				" could approve, and CAT does not read that file, because " + e.reason(), recovery +
				", or keep the session's sandbox from letting its commands write that file or a folder that holds it");
			refusal.initCause(e);
			throw refusal;
		}
	}

	/**
	 * Reads the names in the file of added programs.
	 *
	 * @param additions the file, which exists
	 * @param program   the word that names the program that only the file could approve
	 * @param recovery  how the user replaces the key helper
	 * @return the names, in the form that {@link #toName} returns
	 * @throws PolicyRefusal if the file does not hold a list of programs
	 * @throws IOException   if the file cannot be read or is larger than {@link #MAXIMUM_ADDITIONS_BYTES}
	 */
	private Set<String> readAdditions(Path additions, String program, String recovery) throws IOException, PolicyRefusal
	{
		String text = BoundedInput.readUtf8(additions, MAXIMUM_ADDITIONS_BYTES, "the file of added key helper programs");
		JsonNode document;
		try
		{
			document = json.readTree(text);
		}
		catch (JacksonException e)
		{
			PolicyRefusal refusal = unusableAdditionsRefusal(additions, program, recovery);
			refusal.initCause(e);
			throw refusal;
		}
		JsonNode version = document.path("format_version");
		JsonNode programs = document.path("programs");
		// Two fields, both of which the format names, leave no room for a field that it does not know
		boolean isList = document.size() == 2 && version.isInt() && version.intValue() == FORMAT_VERSION &&
			programs.isArray();
		if (!isList)
			throw unusableAdditionsRefusal(additions, program, recovery);

		Set<String> names = new HashSet<>();
		for (JsonNode entry : programs)
		{
			boolean isName = entry.isString() && !entry.stringValue().isBlank() && !entry.stringValue().contains("/") &&
				!entry.stringValue().contains("\\");
			if (!isName)
				throw unusableAdditionsRefusal(additions, program, recovery);
			names.add(toName(platform, entry.stringValue()));
		}
		return names;
	}

	/**
	 * Returns the refusal of a program that only the file of added programs could approve, while that file holds no list
	 * of programs.
	 *
	 * @param additions the file
	 * @param program   the word that names the program
	 * @param recovery  how the user replaces the key helper
	 * @return the refusal
	 */
	private PolicyRefusal unusableAdditionsRefusal(Path additions, String program, String recovery)
	{
		return new PolicyRefusal("runs " + program + ", and CAT cannot tell whether you added it, because " + additions +
			" is not a list of programs", recovery + ", or correct that file so that it reads as " +
			toFileContents("\"" + toName(platform, program) + "\""));
	}

	/**
	 * Returns the refusal of a program that is not approved.
	 *
	 * @param program    the word that names the program
	 * @param target     the target of the program's links, if it has another name than the program, or else {@code null}
	 * @param unapproved the names that are not approved, of the program's and the target's
	 * @param additions  the file of added programs, or {@code null} if the environment names no home folder
	 * @param recovery   how the user replaces the key helper
	 * @return the refusal
	 * @throws IOException if the size of the file of added programs cannot be read
	 */
	private static PolicyRefusal unapprovedRefusal(String program, Path target, List<String> unapproved,
		Path additions, String recovery) throws IOException
	{
		String problem;
		if (target == null)
			problem = ", which is neither an approved program nor a script file named by its absolute path";
		else if (unapproved.size() == 1)
			problem = ", which links to " + target + ", and " + unapproved.getFirst() + " is not an approved program";
		else
		{
			problem = ", which links to " + target + ", and neither " + String.join(" nor ", unapproved) +
				" is an approved program";
		}
		String effect = "which lets " + program + " run outside every sandbox";
		return additionRefusal("runs " + program + problem, effect, unapproved, additions, recovery);
	}

	/**
	 * Returns the refusal of a program that passes only to read a value, in another form.
	 *
	 * @param program    the word that names the program
	 * @param target     the program's final target under another name, or {@code null} if it has none
	 * @param forms      the accepted forms of each of the program's names that accepts only some
	 * @param unapproved the names that are not approved for this form
	 * @param additions  the file of added programs, or {@code null} if the environment names no home folder
	 * @param recovery   how the user replaces the key helper
	 * @return the refusal
	 * @throws IOException if the size of the file of added programs cannot be read
	 */
	private static PolicyRefusal formRefusal(String program, Path target, List<String> forms, List<String> unapproved,
		Path additions, String recovery) throws IOException
	{
		String link = "";
		if (target != null)
			link = ", which links to " + target + ",";
		String reason = "runs " + program + link + " in a form that CAT does not accept from a sandboxed requester: CAT " +
			"accepts " + String.join(", and ", forms);
		String effect = "which lets " + program + " run with any arguments outside every sandbox";
		return additionRefusal(reason, effect, unapproved, additions, recovery);
	}

	/**
	 * Returns the refusal of a program that the user can approve by adding names to the file of added programs.
	 *
	 * @param reason    what failed, as the predicate of a sentence whose subject is the key helper
	 * @param effect    what adding the names lets the program do, as a clause that follows the file's path
	 * @param names     the names to add
	 * @param additions the file of added programs, or {@code null} if the environment names no home folder
	 * @param recovery  how the user replaces the key helper
	 * @return the refusal
	 * @throws IOException if the size of the file of added programs cannot be read
	 */
	private static PolicyRefusal additionRefusal(String reason, String effect, List<String> names, Path additions,
		String recovery) throws IOException
	{
		if (additions == null)
			return new PolicyRefusal(reason, recovery);

		StringJoiner added = new StringJoiner(", ");
		for (String name : names)
			added.add("\"" + name + "\"");
		String fix = recovery + ", or add " + added + " to \"programs\" in " + additions + ", " + effect;
		if (hasContent(additions))
			return new PolicyRefusal(reason, fix);
		return new PolicyRefusal(reason, fix + ". That file is missing or empty: write it as " +
			toFileContents(added.toString()));
	}

	/**
	 * Returns the contents of a file of added programs.
	 *
	 * @param quotedNames the programs' names, each as a JSON string, separated by commas
	 * @return the contents
	 */
	private static String toFileContents(String quotedNames)
	{
		return "{\"format_version\": " + FORMAT_VERSION + ", \"programs\": [" + quotedNames + "]}";
	}
}
