package com.holdmyspot.cat.common.runner.policy;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads from a command of a POSIX shell the words that name the programs and script files that it runs. It splits the
 * command at the operators that join and group commands, and {@link SimpleCommand} finds those words in each part. It
 * reads the command's text only: it expands nothing, so it does not see the commands that an expansion or a script file
 * runs.
 * <p>
 * The patterns of a {@code case} command are not commands. Neither are the lines of a here-document. When a shell that
 * the command runs reads its script from its input, that input may be any here-document of the command, so the lines of
 * each one are read as commands, and so is the word of a here-string. When a shell or an interpreter reads its code
 * from its input, the file that a redirection {@code <} gives that input is a script file.
 * <p>
 * It also tells whether a command is one program followed by its arguments, and which words of a command may name
 * files.
 */
public final class ShellCommand
{
	/**
	 * The prefix of a path that is read in the current folder. A name that starts with a {@code ~} that a program may get
	 * as it stands, and read as part of a file name rather than as the home folder, is also a candidate with this prefix,
	 * as in {@code ./~/key}. {@link UnsandboxedCommandCheck} refuses such a candidate also when commands can create the
	 * file that it names.
	 */
	static final String CURRENT_FOLDER_PREFIX = "./";
	/**
	 * The words after which a shell still reads {@code case} or {@code esac} as a word of its own syntax.
	 */
	private static final Set<String> WORDS_BEFORE_RESERVED_WORD = Set.of("!", "{", "}", "if", "then", "else", "elif",
		"fi", "while", "until", "do", "done", "esac");
	/**
	 * The tabs that a shell removes from the start of each line of a here-document that {@code <<-} starts.
	 */
	private static final Pattern LEADING_TABS = Pattern.compile("^\t+");
	/**
	 * The words that a POSIX shell, bash or zsh reads as its own syntax where a command's program stands.
	 */
	private static final Set<String> RESERVED_WORDS = Set.of("!", "{", "}", "[[", "]]", "case", "coproc", "do", "done",
		"elif", "else", "esac", "fi", "for", "function", "if", "in", "select", "then", "time", "until", "while");
	/**
	 * The start of a word that assigns a value to a variable: the variable's name and the operator.
	 */
	private static final Pattern ASSIGNMENT_PREFIX = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*\\+?=");
	/**
	 * A part of a command that may name a file when the command is split without reading its quotes: characters none of
	 * which is a blank, a character of an operator or a redirection, or a quote.
	 */
	private static final Pattern FILE_NAME_PART = Pattern.compile("[^\\s<>|&;()'\"`]+");
	/**
	 * A quoted text, whose second group is what the quotes hold.
	 */
	private static final Pattern QUOTED_TEXT = Pattern.compile("(['\"])(.+?)\\1");
	/**
	 * A short or long option's name and the colon that starts its value, as in {@code -Name:value}.
	 */
	private static final Pattern NAMED_OPTION = Pattern.compile("--?[A-Za-z][A-Za-z0-9_-]*:");
	/**
	 * The command.
	 */
	private final String command;
	/**
	 * The commands that have been read.
	 */
	private final List<CommandText> commands = new ArrayList<>();
	/**
	 * The words of the command that is being read, without the targets of its redirections.
	 */
	private final List<Word> words = new ArrayList<>();
	/**
	 * The files that a redirection {@code <} of the command that is being read gives as its input.
	 */
	private final List<Word> inputFiles = new ArrayList<>();
	/**
	 * The words of the here-strings of the command that is being read.
	 */
	private final List<Word> hereStrings = new ArrayList<>();
	/**
	 * The characters of the word that is being read, without its quotes.
	 */
	private final StringBuilder word = new StringBuilder();
	/**
	 * Indicates whether a word is being read.
	 */
	private boolean inWord;
	/**
	 * The number of characters at the start of the word that neither a quote nor a backslash holds.
	 */
	private int unquotedPrefix;
	/**
	 * Indicates whether the word holds an expansion, whose text the shell knows only when it runs the command.
	 */
	private boolean expands;
	/**
	 * What the word that follows is to the redirection ahead of it.
	 */
	private Target target = Target.WORD;
	/**
	 * The here-documents whose lines start after the next newline, in the order that their operators appear in.
	 */
	private final List<HereDocument> pendingDocuments = new ArrayList<>();
	/**
	 * The lines of each here-document that has been read, without the line that ends it.
	 */
	private final List<String> documents = new ArrayList<>();
	/**
	 * Every word that has been read, the targets of redirections included.
	 */
	private final List<Word> allWords = new ArrayList<>();
	/**
	 * The words with which a message names the first construct of the shell that the command holds, or {@code null} if
	 * none has been read.
	 */
	private String construct;
	/**
	 * The {@code case} commands that enclose the next character, each as the part of it that is being read, the
	 * innermost one first.
	 */
	private final Deque<CasePart> cases = new ArrayDeque<>();
	/**
	 * Indicates whether no word of a pattern list has been read, so that {@code esac} ends the {@code case} command.
	 */
	private boolean isPatternStart;
	/**
	 * The index of the next character to read.
	 */
	private int position;

	/**
	 * Creates a reader of a command.
	 *
	 * @param command the command
	 */
	private ShellCommand(String command)
	{
		this.command = command;
	}

	/**
	 * Returns the words of a command that name a program or a script file.
	 *
	 * @param command the command, as {@code sh -c} receives it
	 * @return the words; a word that is empty once its quotes are removed is left out
	 * @throws NullPointerException if {@code command} is null
	 */
	public static List<ProgramWord> programWords(String command)
	{
		return withDocumentWords(read(command, false));
	}

	/**
	 * Returns the words of a program and its arguments, which start without a shell, that name a program or a script
	 * file: the words that {@link #programWords(String)} finds in a command of the same words, except that no word starts
	 * a path under a home folder or holds an expansion.
	 *
	 * @param arguments the program, followed by its arguments
	 * @return the words; an empty word is left out
	 * @throws NullPointerException if {@code arguments} is null or holds null
	 */
	public static List<ProgramWord> programWords(List<String> arguments)
	{
		List<Word> words = List.copyOf(arguments).stream().
			map(argument -> new Word(argument, 0, false)).
			toList();
		return withDocumentWords(SimpleCommand.read(words, false));
	}

	/**
	 * Returns the words that a command holds beyond those that name a program followed by its arguments: an operator, a
	 * redirection, an expansion, a substitution, an assignment, a comment, a word of the shell's own syntax, a pattern
	 * that names files, or a {@code ~} that does not start a path under {@code ~/}. The blanks and newlines that surround
	 * the command are ignored, and so is every character that a quote or a backslash holds, apart from an expansion or a
	 * substitution in double quotes.
	 *
	 * @param command the command, as {@code sh -c} receives it
	 * @return the words with which a message names the first such construct, or empty if the command is one program
	 *   followed by its arguments
	 * @throws NullPointerException if {@code command} is null
	 */
	public static Optional<String> findShellConstruct(String command)
	{
		requireThat(command, "command").isNotNull();
		ShellCommand reader = new ShellCommand(command.strip());
		reader.readToEnd();
		if (reader.construct != null)
			return Optional.of(reader.construct);

		// Without a construct, the command has no operator, so its words are those of one command
		List<Word> words = reader.commands.getFirst().words();
		if (words.isEmpty() || words.getFirst().text().isEmpty())
			return Optional.of("no program name");
		Word program = words.getFirst();
		Matcher assignment = ASSIGNMENT_PREFIX.matcher(program.text());
		if (assignment.lookingAt() && assignment.end() <= program.unquotedPrefix())
			return Optional.of("a variable assignment");
		if (RESERVED_WORDS.contains(program.text()) && isUnquoted(program, program.text()))
			return Optional.of("the shell's word " + program.text());
		boolean namesOtherHome = words.stream().
			anyMatch(word -> word.startsWithHomeTilde() && !word.text().startsWith("~/"));
		if (namesOtherHome)
			return Optional.of("a ~ that does not start a path under ~/");
		return Optional.empty();
	}

	/**
	 * Returns the words of a command, such as the program and the arguments of a command that holds no construct of the
	 * shell: each without its quotes, apart from the operators between them and the targets of redirections.
	 *
	 * @param command the command, as {@code sh -c} receives it
	 * @return the words, in the order of the command
	 * @throws NullPointerException if {@code command} is null
	 */
	public static List<String> wordTexts(String command)
	{
		return words(command).stream().
			map(Word::text).
			toList();
	}

	/**
	 * Returns the texts that shells of a command, such as {@code sh}, {@code cmd} or PowerShell, receive as code: the
	 * code of {@code -c}, of {@code eval} or of a here-string, and what follows {@code cmd /c} or PowerShell's
	 * {@code -Command}. Each comes as {@link #fileNameCandidates(String)} spells such a part. A text that holds no blank,
	 * operator or quote may name a file as it stands, so it is left out.
	 *
	 * @param command the command, as {@code sh -c} receives it
	 * @return the texts
	 * @throws NullPointerException if {@code command} is null
	 */
	public static Set<String> findShellCodes(String command)
	{
		return toCodeNames(read(command, false).codes());
	}

	/**
	 * Returns the texts that shells of a program and its arguments, which start without a shell, receive as code, as
	 * {@link #findShellCodes(String)} returns those of a command.
	 *
	 * @param line the program, followed by its arguments
	 * @return the texts
	 * @throws NullPointerException     if {@code line} is null or holds null
	 * @throws IllegalArgumentException if {@code line} is empty
	 */
	public static Set<String> findShellCodes(List<String> line)
	{
		requireThat(line, "line").isNotEmpty();
		List<Word> words = line.stream().
			map(argument -> new Word(argument, 0, false)).
			toList();
		return toCodeNames(SimpleCommand.read(words, false).codes());
	}

	/**
	 * Returns the names that {@code cmd} and PowerShell of a command may read as a program: each word that follows one of
	 * them, the parts into which blanks, operators and quotes split it, and the text that each of its quotes holds. CAT
	 * does not read their syntax, so every such name may be a program.
	 *
	 * @param command the command, as {@code sh -c} receives it
	 * @return the names
	 * @throws NullPointerException if {@code command} is null
	 */
	public static Set<String> findWindowsShellNames(String command)
	{
		return toProgramNames(read(command, false).windowsShellWords());
	}

	/**
	 * Returns the names that {@code cmd} and PowerShell of a program and its arguments, which start without a shell, may
	 * read as a program, as {@link #findWindowsShellNames(String)} returns those of a command.
	 *
	 * @param line the program, followed by its arguments
	 * @return the names
	 * @throws NullPointerException     if {@code line} is null or holds null
	 * @throws IllegalArgumentException if {@code line} is empty
	 */
	public static Set<String> findWindowsShellNames(List<String> line)
	{
		requireThat(line, "line").isNotEmpty();
		List<Word> words = line.stream().
			map(argument -> new Word(argument, 0, false)).
			toList();
		return toProgramNames(SimpleCommand.read(words, false).windowsShellWords());
	}

	/**
	 * Returns the names that the words of a shell of Windows may give a program.
	 *
	 * @param words the words
	 * @return the names
	 */
	private static Set<String> toProgramNames(List<String> words)
	{
		Set<String> names = new LinkedHashSet<>();
		for (String word : words)
		{
			addNames(names, word, false);
			FILE_NAME_PART.matcher(word).results().forEach(part -> addNames(names, part.group(), false));
			QUOTED_TEXT.matcher(word).results().forEach(quoted -> addNames(names, quoted.group(2), false));
		}
		return names;
	}

	/**
	 * Returns every part of a command that may name a file, whatever the command does with it: each word, the targets of
	 * redirections included; the parts into which blanks, operators and quotes split each word and the whole command,
	 * which reaches the words of inline code, comments and here-documents; what follows the first {@code =} of each of
	 * those; and what may be attached to a short option of each, as in {@code -F/keys/key}. A caller decides which of
	 * them are paths.
	 * <p>
	 * A part that starts with a {@code ~} that no shell reads as the home folder, as in {@code "~/key"} or
	 * {@code --key=~/key}, is returned both as {@code ~/key} and as {@code ./~/key}, because either file may be read:
	 * the program gets the {@code ~} as it stands, and may read it as the home folder, as {@code ssh -i} does, or as a
	 * folder of the current folder, as {@code cat} does. A part whose {@code ~} a shell reads as the home folder, as in
	 * {@code cat ~/key}, and a word by which a shell, the command's or one that it starts, runs a program or a script
	 * file under {@code ~/}, is returned as it is.
	 *
	 * @param command the command, as {@code sh -c} receives it
	 * @return the parts, each once
	 * @throws NullPointerException if {@code command} is null
	 */
	public static List<String> fileNameCandidates(String command)
	{
		requireThat(command, "command").isNotNull();
		Set<String> candidates = new LinkedHashSet<>();
		addCandidates(candidates, command);
		addHomeProgramWords(candidates, programWords(command));
		return List.copyOf(candidates);
	}

	/**
	 * Returns every part of the arguments of a program, which starts without a shell, that may name a file: each argument
	 * as it stands; the parts into which blanks, operators and quotes split it; and, for an argument that holds one of
	 * those, the parts that {@link #fileNameCandidates(String)} finds in it, as a shell that the program starts may read
	 * it as its code. What follows {@code =} or a short option, and a {@code ~}, are read as that method reads them.
	 * No shell reads a {@code ~} at the start of an argument, so an argument {@code ~/key} is returned both as
	 * {@code ~/key} and as {@code ./~/key}.
	 *
	 * @param line the program, followed by its arguments
	 * @return the parts, each once, in the order of the arguments
	 * @throws NullPointerException     if {@code line} is null or holds null
	 * @throws IllegalArgumentException if {@code line} is empty
	 */
	public static List<String> fileNameCandidates(List<String> line)
	{
		requireThat(line, "line").isNotEmpty();
		List<ProgramWord> programs = programWords(line);
		Set<String> candidates = new LinkedHashSet<>();
		for (String argument : line.subList(1, line.size()))
		{
			addNames(candidates, argument, false);
			addParts(candidates, argument, true);
			// A shell that the program starts may read an argument as its code, with quotes of its own
			if (!FILE_NAME_PART.matcher(argument).matches())
				addCandidates(candidates, argument);
		}
		addHomeProgramWords(candidates, programs);
		return List.copyOf(candidates);
	}

	/**
	 * Returns the words of a command that its programs may read as the names of files: each word apart from one
	 * occurrence of each word that names a program or a script file, and the parts into which blanks, operators and
	 * quotes split those words, with what may be attached to each, as {@link #fileNameCandidates(String)} reads it. A
	 * word that the shell reads from the current folder, as a redirection's target may be, stays. A {@code ~} is read as
	 * that method reads it.
	 *
	 * @param command the command, as {@code sh -c} receives it
	 * @return the words without their quotes, and their parts, each once
	 * @throws NullPointerException if {@code command} is null
	 */
	public static List<String> argumentCandidates(String command)
	{
		requireThat(command, "command").isNotNull();
		ShellCommand reader = new ShellCommand(command);
		reader.readToEnd();

		List<Word> arguments = new ArrayList<>(reader.allWords);
		for (ProgramWord word : programWords(command))
		{
			if (word.lookup() == Lookup.CURRENT_FOLDER)
				continue;
			int index = arguments.stream().
				map(Word::text).
				toList().
				indexOf(word.text());
			if (index >= 0)
				arguments.remove(index);
		}
		Set<String> candidates = new LinkedHashSet<>();
		for (Word argument : arguments)
		{
			addNames(candidates, argument.text(), argument.startsWithHomeTilde());
			addParts(candidates, argument.text(), !argument.startsWithHomeTilde());
		}
		return List.copyOf(candidates);
	}

	/**
	 * Returns the names under which codes may appear among the parts of a command that may name a file.
	 *
	 * @param codes the codes
	 * @return the names that hold a blank, an operator or a quote
	 */
	private static Set<String> toCodeNames(List<String> codes)
	{
		Set<String> names = new LinkedHashSet<>();
		for (String code : codes)
			addNames(names, code, false);
		names.removeIf(name -> FILE_NAME_PART.matcher(name).matches());
		return names;
	}

	/**
	 * Adds the parts of a command that may name a file: its words, the parts into which they split, and the parts into
	 * which the whole command splits.
	 *
	 * @param candidates the parts that may name a file
	 * @param command    the command
	 */
	private static void addCandidates(Set<String> candidates, String command)
	{
		ShellCommand reader = new ShellCommand(command);
		reader.readToEnd();

		for (Word word : reader.allWords)
			addNames(candidates, word.text(), word.startsWithHomeTilde());
		for (Word word : reader.allWords)
			addParts(candidates, word.text(), !word.startsWithHomeTilde());
		// A shell reads a ~ at the command's start as the home folder, and a quote ahead of it is seen as for any part
		addParts(candidates, command, false);
	}

	/**
	 * Adds the parts into which blanks, operators and quotes split a text. A {@code ~} that follows a quote within the
	 * text is one that no shell reads as the home folder.
	 *
	 * @param candidates     the parts that may name a file
	 * @param text           the text
	 * @param isStartLiteral indicates whether no shell reads a {@code ~} at the text's start as the home folder
	 */
	private static void addParts(Set<String> candidates, String text, boolean isStartLiteral)
	{
		Matcher part = FILE_NAME_PART.matcher(text);
		while (part.find())
		{
			boolean isLiteral;
			if (part.start() == 0)
				isLiteral = isStartLiteral;
			else
				isLiteral = "'\"".indexOf(text.charAt(part.start() - 1)) >= 0;
			addNames(candidates, part.group(), !isLiteral);
		}
	}

	/**
	 * Adds a part of a command that may name a file, and the names that may be attached to it. A name that starts with a
	 * {@code ~} is added a second time, as a name of the current folder, unless it is the whole part and a shell reads
	 * the {@code ~} as the home folder.
	 *
	 * @param candidates  the parts that may name a file
	 * @param part        the part, which adds nothing if it is empty
	 * @param isShellRead indicates whether a shell reads a {@code ~} at the part's start as the home folder
	 */
	private static void addNames(Set<String> candidates, String part, boolean isShellRead)
	{
		for (String name : namesIn(part))
		{
			candidates.add(name);
			// A program that gets the ~ as it stands may read it as the home folder or as a folder of the current folder
			boolean isExpandedByShell = isShellRead && name.equals(part);
			if (name.startsWith("~") && !isExpandedByShell)
				candidates.add(CURRENT_FOLDER_PREFIX + name);
		}
	}

	/**
	 * Adds the words that name a program or a script file under a {@code ~} that a shell reads as the home folder. A
	 * shell that the command starts reads such a word by its own quotes, which the command's own words do not show.
	 *
	 * @param candidates the parts that may name a file
	 * @param programs   the words that name programs and script files
	 */
	private static void addHomeProgramWords(Set<String> candidates, List<ProgramWord> programs)
	{
		for (ProgramWord word : programs)
		{
			if (word.startsWithTilde())
				addNames(candidates, word.text(), true);
		}
	}

	/**
	 * Returns the names that an argument may give: the argument, what follows its first {@code =}, what follows the
	 * colon after an option's name, as in {@code -Name:value}, and, after a short option, what may be attached to it, as
	 * in {@code -o/path} or {@code -ao/path}.
	 *
	 * @param argument the argument
	 * @return the names, none of them empty
	 */
	static Set<String> namesIn(String argument)
	{
		Set<String> names = new LinkedHashSet<>();
		names.add(argument);
		int assignment = argument.indexOf('=');
		if (assignment >= 0)
			names.add(argument.substring(assignment + 1));
		Matcher namedOption = NAMED_OPTION.matcher(argument);
		if (namedOption.lookingAt())
			names.add(argument.substring(namedOption.end()));
		if (argument.startsWith("-") && !argument.startsWith("--"))
		{
			// Flags that take no value may precede the option that takes one, so the value may begin after any of the
			// letters and digits that follow the dash
			for (int start = 2; start < argument.length(); ++start)
			{
				names.add(argument.substring(start));
				if (!Character.isLetterOrDigit(argument.charAt(start)))
					break;
			}
		}
		names.remove("");
		return names;
	}

	/**
	 * Adds to the words that a command runs those of its here-documents, when a shell of the command reads its script
	 * from its input.
	 *
	 * @param found what the command runs apart from the lines of its here-documents
	 * @return the words that name programs and script files
	 */
	private static List<ProgramWord> withDocumentWords(Programs found)
	{
		if (!found.readsScriptFromInput())
			return found.words();

		// The shell that reads its script from its input may run the lines of any here-document
		List<ProgramWord> programs = new ArrayList<>(found.words());
		Deque<String> remaining = new ArrayDeque<>(found.documents());
		// When zsh is among the shells that read their input, any here-document may be the one that zsh reads
		boolean mayBeZsh = found.zshReadsScriptFromInput();
		while (!remaining.isEmpty())
		{
			Programs document = read(remaining.remove(), mayBeZsh);
			mayBeZsh |= document.zshReadsScriptFromInput();
			programs.addAll(document.words());
			remaining.addAll(document.documents());
		}
		return List.copyOf(programs);
	}

	/**
	 * Reads what a command runs, apart from the lines of its here-documents.
	 *
	 * @param command the command
	 * @param isZsh   indicates whether zsh runs the command
	 * @return what the command runs
	 * @throws NullPointerException if {@code command} is null
	 */
	static Programs read(String command, boolean isZsh)
	{
		requireThat(command, "command").isNotNull();
		ShellCommand reader = new ShellCommand(command);
		reader.readToEnd();

		List<ProgramWord> programs = new ArrayList<>();
		List<String> documents = new ArrayList<>(reader.documents);
		List<String> codes = new ArrayList<>();
		List<String> windowsShellWords = new ArrayList<>();
		boolean readsScriptFromInput = false;
		boolean zshReadsScriptFromInput = false;
		boolean readsCodeFromInput = false;
		// The commands after which a redirection belongs to a group or a loop, such as "done < file"
		List<CommandText> closingCommands = new ArrayList<>();
		for (CommandText simpleCommand : reader.commands)
		{
			Programs found = SimpleCommand.read(simpleCommand.words(), isZsh);
			programs.addAll(found.words());
			documents.addAll(found.documents());
			codes.addAll(found.codes());
			windowsShellWords.addAll(found.windowsShellWords());
			readsScriptFromInput |= found.readsScriptFromInput();
			zshReadsScriptFromInput |= found.zshReadsScriptFromInput();
			readsCodeFromInput |= found.readsCodeFromInput();
			if (holdsOnlySyntaxWords(simpleCommand.words()))
				closingCommands.add(simpleCommand);
			else
			{
				addInput(simpleCommand, found.readsCodeFromInput(), found.readsScriptFromInput(),
					found.zshReadsScriptFromInput(), programs, documents, codes, windowsShellWords);
			}
		}
		for (CommandText closing : closingCommands)
		{
			addInput(closing, readsCodeFromInput, readsScriptFromInput, zshReadsScriptFromInput, programs,
				documents, codes, windowsShellWords);
		}
		return new Programs(programs, readsScriptFromInput, zshReadsScriptFromInput, readsCodeFromInput, documents,
			codes, windowsShellWords);
	}

	/**
	 * Adds what the redirected input of a command runs.
	 *
	 * @param command                 the command whose redirections give the input
	 * @param readsCodeFromInput      indicates whether a shell or an interpreter reads its code from that input
	 * @param readsScriptFromInput    indicates whether a shell reads its script from that input
	 * @param zshReadsScriptFromInput indicates whether zsh is such a shell
	 * @param programs                the words that name programs and script files, which the input's words join
	 * @param documents               the lines of here-documents, which those of a here-string's code join
	 * @param codes                   the texts that shells receive as code, which the input's codes join
	 * @param windowsShellWords       the words that follow {@code cmd} or PowerShell, which the input's words join
	 */
	private static void addInput(CommandText command, boolean readsCodeFromInput, boolean readsScriptFromInput,
		boolean zshReadsScriptFromInput, List<ProgramWord> programs, List<String> documents, List<String> codes,
		List<String> windowsShellWords)
	{
		if (readsCodeFromInput)
		{
			for (Word file : command.inputFiles())
			{
				if (!file.text().isEmpty() && !SimpleCommand.isStandardInput(file.text()))
				{
					programs.add(new ProgramWord(file.text(), file.startsWithHomeTilde(), file.expands(),
						Lookup.CURRENT_FOLDER));
				}
			}
		}
		if (readsScriptFromInput)
		{
			// A shell reads the word of a here-string as its script
			for (Word script : command.hereStrings())
			{
				Programs found = read(script.text(), zshReadsScriptFromInput);
				programs.addAll(found.words());
				documents.addAll(found.documents());
				codes.add(script.text());
				codes.addAll(found.codes());
				windowsShellWords.addAll(found.windowsShellWords());
			}
		}
	}

	/**
	 * Returns every word of a string, without the operators between the words and the targets of its redirections.
	 *
	 * @param string the string
	 * @return the words, in the order of the string
	 * @throws NullPointerException if {@code string} is null
	 */
	static List<Word> words(String string)
	{
		requireThat(string, "string").isNotNull();
		ShellCommand reader = new ShellCommand(string);
		reader.readToEnd();
		return reader.commands.stream().
			flatMap(simpleCommand -> simpleCommand.words().stream()).
			toList();
	}

	/**
	 * Reads the command to its end.
	 */
	private void readToEnd()
	{
		while (position < command.length())
		{
			char next = nextCharacter();
			findConstruct(next).ifPresent(this::recordConstruct);
			switch (next)
			{
				case ' ', '\t' -> endWord();
				case '\n' -> endLine();
				case '&' -> endCommand();
				case '|', '(' -> alternativeOrGroup();
				case ')' -> closingParenthesis();
				case ';' -> semicolon();
				case '<', '>' -> redirection(next);
				case '#' -> commentOrCharacter();
				case '\\' -> escape();
				case '\'' -> singleQuoted();
				case '"' -> doubleQuoted();
				case '$' -> expansion();
				case '`' -> backquoted();
				default -> addUnquoted(next);
			}
		}
		endCommand();
	}

	/**
	 * Returns how a message names the construct that a character outside quotes starts.
	 *
	 * @param character the character
	 * @return the words that name the construct, or empty if the character starts none by itself
	 */
	private static Optional<String> findConstruct(char character)
	{
		return switch (character)
		{
			case '\n' -> Optional.of("a line break");
			case '&', '|', ';', '(', ')' -> Optional.of("the operator " + character);
			case '<', '>' -> Optional.of("a redirection");
			case '*', '?', '[', '{', '}' -> Optional.of("the unquoted pattern character " + character);
			default -> Optional.empty();
		};
	}

	/**
	 * Records a construct of the shell, unless an earlier one has been recorded.
	 *
	 * @param name the words with which a message names the construct
	 */
	private void recordConstruct(String name)
	{
		if (construct == null)
			construct = name;
	}

	/**
	 * Reads the next character.
	 *
	 * @return the character
	 */
	private char nextCharacter()
	{
		char next = command.charAt(position);
		++position;
		return next;
	}

	/**
	 * Indicates whether the next character is one of some characters.
	 *
	 * @param characters the characters
	 * @return {@code true} if the command goes on with one of them
	 */
	private boolean nextIsOneOf(String characters)
	{
		return position < command.length() && characters.indexOf(command.charAt(position)) >= 0;
	}

	/**
	 * Adds to the word a character that no quote or backslash holds.
	 *
	 * @param character the character
	 */
	private void addUnquoted(char character)
	{
		if (unquotedPrefix == word.length())
			++unquotedPrefix;
		addQuoted(character);
	}

	/**
	 * Adds to the word a character that a quote or a backslash holds.
	 *
	 * @param character the character
	 */
	private void addQuoted(char character)
	{
		inWord = true;
		word.append(character);
	}

	/**
	 * Ends the word, which is one of the command's words unless it belongs to a redirection.
	 */
	private void endWord()
	{
		if (!inWord)
			return;
		Word next = new Word(word.toString(), unquotedPrefix, expands);
		allWords.add(next);
		switch (target)
		{
			case WORD -> readWord(next);
			case FILE ->
			{
				// The file that a redirection names is not a word of the command
			}
			case INPUT_FILE -> inputFiles.add(next);
			case HERE_STRING -> hereStrings.add(next);
			case DELIMITER -> startDocument(false);
			case INDENTED_DELIMITER -> startDocument(true);
		}
		target = Target.WORD;
		clearWord();
	}

	/**
	 * Reads a word that no redirection takes, as a part of a {@code case} command or as a word of a command.
	 *
	 * @param next the word
	 */
	private void readWord(Word next)
	{
		CasePart part = cases.peek();
		if (part == null)
		{
			addWord(next);
			return;
		}
		switch (part)
		{
			case SUBJECT -> setCasePart(CasePart.IN);
			// The word is "in"
			case IN -> startPatterns();
			case PATTERN -> readPatternWord(next);
			case BODY -> readCaseBodyWord(next);
		}
	}

	/**
	 * Sets the part of the innermost {@code case} command that is being read.
	 *
	 * @param part the part
	 */
	private void setCasePart(CasePart part)
	{
		cases.pop();
		cases.push(part);
	}

	/**
	 * Starts a pattern list of the innermost {@code case} command.
	 */
	private void startPatterns()
	{
		setCasePart(CasePart.PATTERN);
		isPatternStart = true;
	}

	/**
	 * Reads a word of a pattern list, which names no program.
	 *
	 * @param next the word
	 */
	private void readPatternWord(Word next)
	{
		// "esac" ends the case command only where a pattern list would start
		if (isPatternStart && isUnquoted(next, "esac"))
			cases.pop();
		isPatternStart = false;
	}

	/**
	 * Reads a word of the commands that follow a pattern list.
	 *
	 * @param next the word
	 */
	private void readCaseBodyWord(Word next)
	{
		boolean endsCase = isUnquoted(next, "esac") && followsOnlySyntaxWords();
		if (endsCase)
			cases.pop();
		else
			addWord(next);
	}

	/**
	 * Adds a word to the command that is being read, unless it is the {@code case} that starts a {@code case} command.
	 *
	 * @param next the word
	 */
	private void addWord(Word next)
	{
		boolean startsCase = isUnquoted(next, "case") && followsOnlySyntaxWords();
		if (startsCase)
		{
			recordConstruct("the shell's word case");
			cases.push(CasePart.SUBJECT);
		}
		else
			words.add(next);
	}

	/**
	 * Indicates whether a word is a given one, with no quote or backslash in it.
	 *
	 * @param candidate the word
	 * @param expected  the expected text
	 * @return {@code true} if a shell may read the word as a word of its own syntax
	 */
	private static boolean isUnquoted(Word candidate, String expected)
	{
		return candidate.unquotedPrefix() == expected.length() && candidate.text().equals(expected);
	}

	/**
	 * Indicates whether a shell still reads a word of its own syntax after the words of the command that is being read.
	 *
	 * @return {@code true} if the command has no word, or only words such as {@code then} or {@code done}
	 */
	private boolean followsOnlySyntaxWords()
	{
		return holdsOnlySyntaxWords(words);
	}

	/**
	 * Indicates whether a command holds no word apart from those of the shell's own syntax.
	 *
	 * @param command the command's words
	 * @return {@code true} if the command has no word, or only words such as {@code then} or {@code done}
	 */
	private static boolean holdsOnlySyntaxWords(List<Word> command)
	{
		return command.stream().allMatch(previous -> WORDS_BEFORE_RESERVED_WORD.contains(previous.text()) &&
			isUnquoted(previous, previous.text()));
	}

	/**
	 * Records a here-document whose delimiter is the word that has been read.
	 *
	 * @param stripsTabs indicates whether the shell removes the tabs at the start of each line
	 */
	private void startDocument(boolean stripsTabs)
	{
		// Shells differ in how they read a delimiter that holds "$" or a backquote, so its lines are read as commands
		if (expands)
			return;
		boolean isQuoted = unquotedPrefix < word.length() || word.isEmpty();
		pendingDocuments.add(new HereDocument(word.toString(), isQuoted, stripsTabs));
	}

	/**
	 * Forgets the word.
	 */
	private void clearWord()
	{
		word.setLength(0);
		inWord = false;
		unquotedPrefix = 0;
		expands = false;
	}

	/**
	 * Ends the command at an operator that separates it from the next one, or at its last line.
	 */
	private void endCommand()
	{
		endWord();
		commands.add(new CommandText(words, inputFiles, hereStrings));
		words.clear();
		inputFiles.clear();
		hereStrings.clear();
		target = Target.WORD;
	}

	/**
	 * Ends the command at a newline and reads the here-documents that start after it.
	 */
	private void endLine()
	{
		endCommand();
		for (HereDocument document : pendingDocuments)
		{
			// The lines of a here-document that nothing ends are read as commands
			if (!readDocument(document))
				break;
		}
		pendingDocuments.clear();
	}

	/**
	 * Reads the lines of a here-document, up to and including the line that ends it.
	 *
	 * @param document the here-document
	 * @return {@code true} if a line ends the here-document, or {@code false} if none does, in which case nothing is read
	 */
	private boolean readDocument(HereDocument document)
	{
		int start = position;
		StringBuilder lines = new StringBuilder();
		StringBuilder line = new StringBuilder();
		while (position < command.length())
		{
			int end = command.indexOf('\n', position);
			if (end < 0)
				end = command.length();
			String part = command.substring(position, end);
			position = Math.min(end + 1, command.length());
			if (document.stripsTabs())
				part = LEADING_TABS.matcher(part).replaceFirst("");

			// A backslash at the end of a line of an unquoted here-document joins the line to the next one
			if (!document.isQuoted() && endsWithEscape(part))
			{
				line.append(part, 0, part.length() - 1);
				continue;
			}
			line.append(part);
			if (document.delimiter().contentEquals(line))
			{
				documents.add(lines.toString());
				return true;
			}
			lines.append(line).append('\n');
			line.setLength(0);
		}
		position = start;
		return false;
	}

	/**
	 * Indicates whether a line ends with a backslash that no other backslash escapes.
	 *
	 * @param line the line
	 * @return {@code true} if the line ends with an odd number of backslashes
	 */
	private static boolean endsWithEscape(String line)
	{
		int backslashes = 0;
		while (backslashes < line.length() && line.charAt(line.length() - 1 - backslashes) == '\\')
			++backslashes;
		return backslashes % 2 == 1;
	}

	/**
	 * Reads {@code |} or {@code (}, which separates two commands, or two patterns of a pattern list.
	 */
	private void alternativeOrGroup()
	{
		endCommand();
		isPatternStart = false;
	}

	/**
	 * Reads {@code )}, which ends a subshell or a pattern list.
	 */
	private void closingParenthesis()
	{
		endCommand();
		if (cases.peek() == CasePart.PATTERN)
			setCasePart(CasePart.BODY);
	}

	/**
	 * Reads {@code ;}, and the rest of {@code ;;}, {@code ;&} or {@code ;;&}, which end the commands of a pattern list.
	 */
	private void semicolon()
	{
		endCommand();
		if (cases.peek() == CasePart.BODY && nextIsOneOf(";&"))
		{
			while (nextIsOneOf(";&"))
				++position;
			startPatterns();
		}
	}

	/**
	 * Reads a redirection's operator, whose first character has been read.
	 *
	 * @param first the operator's first character
	 */
	private void redirection(char first)
	{
		// Digits ahead of the operator name the file descriptor that it redirects
		boolean isDescriptor = inWord && unquotedPrefix == word.length() &&
			word.chars().allMatch(Character::isDigit);
		if (isDescriptor)
			clearWord();
		else
			endWord();

		if (first == '<' && nextIsOneOf("<"))
		{
			++position;
			hereDocumentOrString();
			return;
		}
		// "<&" copies a file descriptor, so its word names no file
		boolean isInputFile = first == '<' && !nextIsOneOf("&");
		while (nextIsOneOf("<>&|"))
			++position;
		if (isInputFile)
			target = Target.INPUT_FILE;
		else
			target = Target.FILE;
	}

	/**
	 * Reads what follows {@code <<}: the rest of a here-document's operator, or of {@code <<<}.
	 */
	private void hereDocumentOrString()
	{
		if (nextIsOneOf("<"))
		{
			// The word of "<<<" is the command's input, which is not a word of the command
			++position;
			target = Target.HERE_STRING;
		}
		else if (nextIsOneOf("-"))
		{
			++position;
			target = Target.INDENTED_DELIMITER;
		}
		else
			target = Target.DELIMITER;
	}

	/**
	 * Skips a comment, or adds the {@code #} that does not start a word.
	 */
	private void commentOrCharacter()
	{
		if (inWord)
		{
			addUnquoted('#');
			return;
		}
		recordConstruct("a comment");
		while (position < command.length() && command.charAt(position) != '\n')
			++position;
	}

	/**
	 * Reads what follows a backslash outside quotes, which a shell reads as itself, or as nothing at the end of a line.
	 */
	private void escape()
	{
		if (position == command.length())
			return;
		char next = nextCharacter();
		if (next != '\n')
			addQuoted(next);
	}

	/**
	 * Reads a string in single quotes, whose opening quote has been read.
	 */
	private void singleQuoted()
	{
		inWord = true;
		while (position < command.length())
		{
			char next = nextCharacter();
			if (next == '\'')
				return;
			addQuoted(next);
		}
	}

	/**
	 * Reads a string in double quotes, whose opening quote has been read.
	 */
	private void doubleQuoted()
	{
		inWord = true;
		while (position < command.length())
		{
			char next = nextCharacter();
			switch (next)
			{
				case '"' ->
				{
					return;
				}
				case '$' -> expansion();
				case '`' -> backquoted();
				case '\\' ->
				{
					if (nextIsOneOf("$`\"\\\n"))
						escape();
					else
						addQuoted(next);
				}
				default -> addQuoted(next);
			}
		}
	}

	/**
	 * Reads an expansion, whose {@code $} has been read, together with its parentheses or braces.
	 */
	private void expansion()
	{
		expands = true;
		addQuoted('$');
		if (nextIsOneOf("("))
			recordConstruct("a command substitution");
		else
			recordConstruct("an expansion");
		if (nextIsOneOf("("))
			skipGroup('(', ')');
		else if (nextIsOneOf("{"))
			skipGroup('{', '}');
	}

	/**
	 * Skips a group, whose opening character is the next one, to the character that closes it.
	 *
	 * @param open  the character that opens a group
	 * @param close the character that closes it
	 */
	private void skipGroup(char open, char close)
	{
		int depth = 0;
		while (position < command.length())
		{
			char next = nextCharacter();
			if (next == '\\')
				skipCharacter();
			else if (next == '\'' || next == '"')
				skipString(next);
			else if (next == open)
				++depth;
			else if (next == close)
			{
				--depth;
				if (depth == 0)
					return;
			}
		}
	}

	/**
	 * Skips the next character, if there is one.
	 */
	private void skipCharacter()
	{
		if (position < command.length())
			++position;
	}

	/**
	 * Skips a string, whose opening quote has been read.
	 *
	 * @param quote the quote that opens and closes the string
	 */
	private void skipString(char quote)
	{
		while (position < command.length())
		{
			char next = nextCharacter();
			if (next == quote)
				return;
			if (next == '\\' && quote != '\'')
				skipCharacter();
		}
	}

	/**
	 * Reads an expansion in backquotes, whose opening backquote has been read.
	 */
	private void backquoted()
	{
		recordConstruct("a command substitution");
		expands = true;
		addQuoted('`');
		skipString('`');
	}

	/**
	 * What a word is to the redirection ahead of it.
	 */
	private enum Target
	{
		/**
		 * No redirection takes the word.
		 */
		WORD,
		/**
		 * The word names the file or the file descriptor of a redirection that gives the command no input file.
		 */
		FILE,
		/**
		 * The word names the file that a redirection gives as the command's input.
		 */
		INPUT_FILE,
		/**
		 * The word is the text of a here-string.
		 */
		HERE_STRING,
		/**
		 * The word ends a here-document.
		 */
		DELIMITER,
		/**
		 * The word ends a here-document whose lines the shell reads without their leading tabs.
		 */
		INDENTED_DELIMITER
	}

	/**
	 * The part of a {@code case} command that is being read.
	 */
	private enum CasePart
	{
		/**
		 * The word that the patterns are matched against.
		 */
		SUBJECT,
		/**
		 * The word {@code in}.
		 */
		IN,
		/**
		 * A pattern list.
		 */
		PATTERN,
		/**
		 * The commands that follow a pattern list.
		 */
		BODY
	}

	/**
	 * A here-document whose lines have not been read.
	 *
	 * @param delimiter  the line that ends the here-document
	 * @param isQuoted   indicates whether a quote or a backslash holds a part of the delimiter, so that a backslash
	 *                   at the end of a line joins nothing
	 * @param stripsTabs indicates whether the shell removes the tabs at the start of each line
	 */
	private record HereDocument(String delimiter, boolean isQuoted, boolean stripsTabs)
	{
	}

	/**
	 * One command of those that an operator or a line break separates.
	 *
	 * @param words       its words, without the targets of its redirections
	 * @param inputFiles  the files that its redirections {@code <} give as its input
	 * @param hereStrings the words of its here-strings
	 */
	private record CommandText(List<Word> words, List<Word> inputFiles, List<Word> hereStrings)
	{
		/**
		 * Creates a command.
		 *
		 * @param words       its words, without the targets of its redirections
		 * @param inputFiles  the files that its redirections {@code <} give as its input
		 * @param hereStrings the words of its here-strings
		 * @throws NullPointerException if any of the arguments are null
		 */
		CommandText
		{
			words = List.copyOf(words);
			inputFiles = List.copyOf(inputFiles);
			hereStrings = List.copyOf(hereStrings);
		}
	}

	/**
	 * What a command runs.
	 *
	 * @param words                   the words that name programs and script files, apart from those of here-documents
	 * @param readsScriptFromInput    indicates whether a shell of the command reads its script from its input
	 * @param zshReadsScriptFromInput indicates whether zsh is such a shell
	 * @param readsCodeFromInput      indicates whether a shell or an interpreter of the command reads its code from its
	 *                                input
	 * @param documents               the lines of each here-document of the command, without the line that ends it
	 * @param codes                   the texts that shells of the command receive as code, apart from here-documents
	 * @param windowsShellWords       the words that follow {@code cmd} or PowerShell, apart from those of here-documents
	 */
	record Programs(List<ProgramWord> words, boolean readsScriptFromInput, boolean zshReadsScriptFromInput,
		boolean readsCodeFromInput, List<String> documents, List<String> codes, List<String> windowsShellWords)
	{
		/**
		 * Creates what a command runs.
		 *
		 * @param words                   the words that name programs and script files, apart from those of
		 *                                here-documents
		 * @param readsScriptFromInput    indicates whether a shell of the command reads its script from its input
		 * @param zshReadsScriptFromInput indicates whether zsh is such a shell
		 * @param readsCodeFromInput      indicates whether a shell or an interpreter of the command reads its code from
		 *                                its input
		 * @param documents               the lines of each here-document of the command, without the line that ends it
		 * @param codes                   the texts that shells of the command receive as code, apart from
		 *                                here-documents
		 * @param windowsShellWords       the words that follow {@code cmd} or PowerShell, apart from those of
		 *                                here-documents
		 * @throws NullPointerException if {@code words}, {@code documents}, {@code codes} or {@code windowsShellWords}
		 *                              are null
		 */
		Programs
		{
			words = List.copyOf(words);
			documents = List.copyOf(documents);
			codes = List.copyOf(codes);
			windowsShellWords = List.copyOf(windowsShellWords);
		}
	}

	/**
	 * A word of a command.
	 *
	 * @param text           the word without its quotes
	 * @param unquotedPrefix the number of characters at the start of the word that neither a quote nor a backslash holds
	 * @param expands        indicates whether the word holds an expansion, whose text is known only when the command runs
	 */
	record Word(String text, int unquotedPrefix, boolean expands)
	{
		/**
		 * Creates a word.
		 *
		 * @param text           the word without its quotes
		 * @param unquotedPrefix the number of characters at the start of the word that neither a quote nor a backslash
		 *                       holds
		 * @param expands        indicates whether the word holds an expansion, whose text is known only when the command
		 *                       runs
		 * @throws NullPointerException     if {@code text} is null
		 * @throws IllegalArgumentException if {@code unquotedPrefix} is negative or exceeds the length of {@code text}
		 */
		Word
		{
			requireThat(text, "text").isNotNull();
			requireThat(unquotedPrefix, "unquotedPrefix").isBetween(0, true, text.length(), true);
		}

		/**
		 * Indicates whether a shell reads a {@code ~} at the word's start as a home folder.
		 *
		 * @return {@code true} if the word starts with a {@code ~} that neither a quote holds nor a quoted slash follows
		 */
		boolean startsWithHomeTilde()
		{
			boolean startsWithUnquotedTilde = unquotedPrefix > 0 && text.charAt(0) == '~';
			// A quoted slash after the tilde keeps the shell from reading the tilde as a home folder
			boolean isSlashQuoted = unquotedPrefix == 1 && text.length() > 1 && text.charAt(1) == '/';
			return startsWithUnquotedTilde && !isSlashQuoted;
		}
	}

	/**
	 * A word that names a program or a script file.
	 *
	 * @param text            the word without its quotes
	 * @param startsWithTilde indicates whether the shell reads a {@code ~} at the word's start as a home folder
	 * @param expands         indicates whether the word holds an expansion, whose text is known only when the command
	 *                        runs
	 * @param lookup          where the file is found when the word is a bare name
	 */
	public record ProgramWord(String text, boolean startsWithTilde, boolean expands, Lookup lookup)
	{
		/**
		 * Creates a word.
		 *
		 * @param text            the word without its quotes
		 * @param startsWithTilde indicates whether the shell reads a {@code ~} at the word's start as a home folder
		 * @param expands         indicates whether the word holds an expansion, whose text is known only when the command
		 *                        runs
		 * @param lookup          where the file is found when the word is a bare name
		 * @throws NullPointerException     if {@code text} or {@code lookup} are null
		 * @throws IllegalArgumentException if {@code text} is empty
		 */
		public ProgramWord
		{
			requireThat(text, "text").isNotEmpty();
			requireThat(lookup, "lookup").isNotNull();
		}
	}

	/**
	 * Where a shell or an interpreter finds the file that a bare name stands for.
	 */
	public enum Lookup
	{
		/**
		 * A program, which the {@code PATH} is searched for.
		 */
		PROGRAM,
		/**
		 * A file that {@code .} or {@code source} reads, which the {@code PATH} is searched for. When no folder holds it,
		 * a shell such as bash reads the file of the name in the current folder.
		 */
		SOURCED_FILE,
		/**
		 * A file that is read from the current folder: the script file of an interpreter, and the file that
		 * {@code source} reads in zsh, which searches the current folder before the {@code PATH}.
		 */
		CURRENT_FOLDER
	}
}
