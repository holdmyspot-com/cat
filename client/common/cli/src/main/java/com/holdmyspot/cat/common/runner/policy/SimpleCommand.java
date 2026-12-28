package com.holdmyspot.cat.common.runner.policy;

import static java.util.regex.Pattern.DOTALL;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Finds in the words of one simple command of a POSIX shell the words that name the programs and script files that it
 * runs: the command's program; the program that {@code exec}, {@code command}, {@code time} or {@code env} runs; the
 * file that {@code .} or {@code source} reads; the script file that a shell, Python, Node.js, Perl or Ruby runs; and
 * what the inline code of a shell runs. It also finds whether a shell reads its script from its input.
 */
final class SimpleCommand
{
	/**
	 * The words that a shell reads ahead of a command's program.
	 */
	private static final Set<String> WORDS_BEFORE_PROGRAM = Set.of("!", "{", "if", "then", "else", "elif", "while",
		"until", "do");
	/**
	 * A variable assignment, which a shell reads ahead of a command's program.
	 */
	private static final Pattern ASSIGNMENT = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*=.*", DOTALL);
	/**
	 * The shells whose inline code is read for the programs that it runs.
	 */
	private static final Set<String> SHELLS = Set.of("sh", "bash", "dash", "zsh");
	/**
	 * The names under which a program opens its own standard input, matched against a command's words as they are
	 * written. They name no file that a command can change.
	 */
	private static final Set<String> STANDARD_INPUT_FILES = Set.of("/dev/stdin", "/dev/fd/0", "/proc/self/fd/0");
	/**
	 * How Python reads its options.
	 */
	private static final Options PYTHON = new Options(Set.of(), Set.of("--check-hash-based-pycs"), "cm", "WXQ", "");
	/**
	 * How the interpreters that are not shells read the options ahead of their script, by the interpreter's name. The
	 * entries follow each interpreter's manual; an option that they do not name takes no word of its own.
	 */
	private static final Map<String, Options> INTERPRETERS = Map.of(
		"python", PYTHON,
		"python3", PYTHON,
		"node", new Options(Set.of("-e", "--eval", "-p", "--print", "-pe"), Set.of("-r", "--require", "--import",
			"--loader", "--experimental-loader", "-C", "--conditions", "--env-file", "--env-file-if-exists",
			"--input-type", "--title", "--run"), "", "", ""),
		"perl", new Options(Set.of(), Set.of(), "eE", "IMm", "FixCD:"),
		"ruby", new Options(Set.of(), Set.of(), "e", "rICXE", "FixK:"));
	/**
	 * The words of the command, which {@code env -S} replaces from its string on with the words that the string holds.
	 */
	private final List<ShellCommand.Word> words;
	/**
	 * Indicates whether zsh runs the command.
	 */
	private final boolean isZsh;
	/**
	 * The words that name programs and script files, as they have been found.
	 */
	private final List<ShellCommand.ProgramWord> programs = new ArrayList<>();
	/**
	 * The lines of each here-document of the inline code of a shell.
	 */
	private final List<String> documents = new ArrayList<>();
	/**
	 * Indicates whether a shell reads its script from its input.
	 */
	private boolean readsScriptFromInput;
	/**
	 * Indicates whether zsh reads its script from its input.
	 */
	private boolean zshReadsScriptFromInput;
	/**
	 * The index of the next word to read.
	 */
	private int position;

	/**
	 * Creates a reader of a command's words.
	 *
	 * @param words the words
	 * @param isZsh indicates whether zsh runs the command
	 */
	private SimpleCommand(List<ShellCommand.Word> words, boolean isZsh)
	{
		this.words = new ArrayList<>(words);
		this.isZsh = isZsh;
	}

	/**
	 * Reads what one simple command runs.
	 *
	 * @param words the command's words, without the targets of its redirections
	 * @param isZsh indicates whether zsh runs the command
	 * @return what the command runs; a word that is empty once its quotes are removed is left out
	 */
	static ShellCommand.Programs read(List<ShellCommand.Word> words, boolean isZsh)
	{
		SimpleCommand reader = new SimpleCommand(words, isZsh);
		reader.skipWordsBeforeProgram();
		reader.readProgram();
		return new ShellCommand.Programs(reader.programs, reader.readsScriptFromInput, reader.zshReadsScriptFromInput,
			reader.documents);
	}

	/**
	 * Skips the assignments and the words such as {@code !} or {@code then} that a shell reads ahead of a program.
	 */
	private void skipWordsBeforeProgram()
	{
		while (hasNext() && precedesProgram(peek()))
			++position;
	}

	/**
	 * Indicates whether a word is one that a shell reads ahead of a command's program.
	 *
	 * @param word the word
	 * @return {@code true} for a variable assignment or a word such as {@code !} or {@code then}
	 */
	private static boolean precedesProgram(ShellCommand.Word word)
	{
		String text = word.text();
		boolean isReservedWord = word.unquotedPrefix() == text.length() && WORDS_BEFORE_PROGRAM.contains(text);
		boolean isAssignment = text.indexOf('=') < word.unquotedPrefix() && ASSIGNMENT.matcher(text).matches();
		return isReservedWord || isAssignment;
	}

	/**
	 * Indicates whether a word is left to read.
	 *
	 * @return {@code true} if there is a next word
	 */
	private boolean hasNext()
	{
		return position < words.size();
	}

	/**
	 * Returns the next word without reading it.
	 *
	 * @return the word
	 */
	private ShellCommand.Word peek()
	{
		return words.get(position);
	}

	/**
	 * Reads the next word.
	 *
	 * @return the word
	 */
	private ShellCommand.Word next()
	{
		ShellCommand.Word word = peek();
		++position;
		return word;
	}

	/**
	 * Skips the next word, which is the value of an option.
	 */
	private void skipWord()
	{
		++position;
	}

	/**
	 * Reads a program's word and, for a program that runs another program or a script, the words that lead to it.
	 */
	private void readProgram()
	{
		if (!hasNext())
			return;
		ShellCommand.Word program = next();
		add(program, ShellCommand.Lookup.PROGRAM);
		switch (program.text())
		{
			case "exec" -> readExec();
			case "command" -> readCommand();
			case "." -> readSourcedFile(ShellCommand.Lookup.SOURCED_FILE);
			case "source" ->
			{
				// zsh searches the current folder first for "source", and only the PATH for "."
				if (isZsh)
					readSourcedFile(ShellCommand.Lookup.CURRENT_FOLDER);
				else
					readSourcedFile(ShellCommand.Lookup.SOURCED_FILE);
			}
			default -> readStartedProgram(programName(program.text()));
		}
	}

	/**
	 * Adds a word that names a program or a script file, unless it is empty.
	 *
	 * @param word   the word
	 * @param lookup where the file is found when the word is a bare name
	 */
	private void add(ShellCommand.Word word, ShellCommand.Lookup lookup)
	{
		if (!word.text().isEmpty())
		{
			programs.add(new ShellCommand.ProgramWord(word.text(), word.startsWithHomeTilde(), word.expands(),
				lookup));
		}
	}

	/**
	 * Reads what follows {@code exec}, whose options precede the program that replaces the shell.
	 */
	private void readExec()
	{
		for (String option = nextOption(); option != null; option = nextOption())
		{
			// -a takes the name that the program is given
			if (takesNextWord(option, "a", Set.of()))
				skipWord();
		}
		readProgram();
	}

	/**
	 * Reads the next word if it is an option.
	 *
	 * @return the option, or {@code null} if the next word is not an option or there is none; {@code --}, which ends the
	 *         options, is read and gives {@code null}
	 */
	private String nextOption()
	{
		if (!hasNext())
			return null;
		String text = peek().text();
		if (text.length() < 2 || text.charAt(0) != '-')
			return null;
		++position;
		if (text.equals("--"))
			return null;
		return text;
	}

	/**
	 * Indicates whether an option takes the next word as its value.
	 *
	 * @param option       the option
	 * @param valueLetters the letters of an option cluster whose value is the rest of the cluster or the next word
	 * @param valueOptions the long options whose value is the next word
	 * @return {@code true} if the next word is the option's value
	 */
	private static boolean takesNextWord(String option, String valueLetters, Set<String> valueOptions)
	{
		if (option.startsWith("--"))
			return valueOptions.contains(option);
		for (int i = 1; i < option.length(); ++i)
		{
			if (valueLetters.indexOf(option.charAt(i)) >= 0)
				return i == option.length() - 1;
		}
		return false;
	}

	/**
	 * Reads what follows {@code command}, which runs a program, or only reports it with {@code -v} or {@code -V}.
	 */
	private void readCommand()
	{
		for (String option = nextOption(); option != null; option = nextOption())
		{
			if (option.contains("v") || option.contains("V"))
				return;
		}
		readProgram();
	}

	/**
	 * Reads what follows {@code .} or {@code source}: the file whose commands the shell runs.
	 *
	 * @param lookup where the shell finds the file when its word is a bare name
	 */
	private void readSourcedFile(ShellCommand.Lookup lookup)
	{
		// Reads "--" ahead of the file
		nextOption();
		if (!hasNext())
			return;
		if (STANDARD_INPUT_FILES.contains(peek().text()))
			readsScriptFromInput = true;
		else
			add(next(), lookup);
	}

	/**
	 * Returns the name of a program without its folder and without the extension of a Windows program.
	 *
	 * @param program the word that names the program
	 * @return the name
	 */
	private static String programName(String program)
	{
		int start = Math.max(program.lastIndexOf('/'), program.lastIndexOf('\\')) + 1;
		String name = program.substring(start);
		if (name.endsWith(".exe"))
			return name.substring(0, name.length() - ".exe".length());
		return name;
	}

	/**
	 * Reads the words of a program that runs another program or a script file, and leaves the words of any other
	 * program, which are its arguments.
	 *
	 * @param name the program's name
	 */
	private void readStartedProgram(String name)
	{
		switch (name)
		{
			case "time" -> readTime();
			case "env" -> readEnv();
			case String shell when SHELLS.contains(shell) -> readShell(shell.equals("zsh"));
			case String interpreter when INTERPRETERS.containsKey(interpreter) ->
				readScript(INTERPRETERS.get(interpreter));
			default ->
			{
				// The words are the program's arguments
			}
		}
	}

	/**
	 * Reads what follows {@code time}, as a word of the shell or as a program.
	 */
	private void readTime()
	{
		for (String option = nextOption(); option != null; option = nextOption())
		{
			// -o and -f take the file and the format of the report
			if (takesNextWord(option, "of", Set.of("--output", "--format")))
				skipWord();
		}
		skipWordsBeforeProgram();
		readProgram();
	}

	/**
	 * Reads what follows {@code env}: its options, its assignments and the program that it runs.
	 */
	private void readEnv()
	{
		for (String option = nextOption(); option != null; option = nextOption())
			readEnvOption(option);
		// env reads "-" as -i, and each word that holds "=" as an assignment
		while (hasNext() && (peek().text().equals("-") || peek().text().contains("=")))
			++position;
		readProgram();
	}

	/**
	 * Reads the value of an option of {@code env}.
	 *
	 * @param option the option
	 */
	private void readEnvOption(String option)
	{
		if (option.startsWith("--"))
		{
			if (option.startsWith("--split-string="))
				splitString(option.substring("--split-string=".length()));
			else if (option.equals("--split-string"))
				splitNextWord();
			else if (takesNextWord(option, "", Set.of("--unset", "--chdir", "--argv0")))
				skipWord();
			return;
		}
		for (int i = 1; i < option.length(); ++i)
		{
			char letter = option.charAt(i);
			boolean isLast = i == option.length() - 1;
			if (letter == 'S')
			{
				if (isLast)
					splitNextWord();
				else
					splitString(option.substring(i + 1));
				return;
			}
			// -u, -C and the -a of GNU env and the -P of BSD env take the rest of the word, or the next word
			if ("uCaP".indexOf(letter) >= 0)
			{
				if (isLast)
					skipWord();
				return;
			}
		}
	}

	/**
	 * Reads the next word as the string that {@code env -S} splits into words.
	 */
	private void splitNextWord()
	{
		if (hasNext())
			splitString(next().text());
	}

	/**
	 * Puts the words of a string of {@code env -S} ahead of the words that are left to read.
	 *
	 * @param string the string
	 */
	private void splitString(String string)
	{
		// env reads no "~" as a home folder, so no character of its words counts as unquoted
		words.addAll(position, ShellCommand.words(string).stream().
			map(word -> new ShellCommand.Word(word.text(), 0, word.expands())).
			toList());
	}

	/**
	 * Reads what follows a shell: its options, and then its inline code or its script file, unless it reads its script
	 * from its input.
	 *
	 * @param startsZsh indicates whether the shell is zsh
	 */
	private void readShell(boolean startsZsh)
	{
		boolean isInline = false;
		boolean readsInput = false;
		while (hasNext() && isShellOption(peek().text()))
		{
			String option = next().text();
			// Both end the options
			if (option.equals("--") || option.equals("-"))
				break;
			if (option.startsWith("--"))
			{
				// The options of bash that name a file, which it reads only when it is interactive
				if (takesNextWord(option, "", Set.of("--rcfile", "--init-file")))
					skipWord();
				continue;
			}
			isInline |= option.indexOf('c') >= 0;
			readsInput |= option.indexOf('s') >= 0;
			// Each o or O of a cluster takes a word of its own
			position += (int) option.chars().filter(letter -> letter == 'o' || letter == 'O').count();
		}
		if (isInline)
		{
			if (hasNext())
				readInlineCode(next().text(), startsZsh);
			return;
		}
		boolean runsItsInput = readsInput || !hasNext() || STANDARD_INPUT_FILES.contains(peek().text());
		if (runsItsInput)
		{
			readsScriptFromInput = true;
			zshReadsScriptFromInput |= startsZsh;
		}
		else
			add(next(), ShellCommand.Lookup.CURRENT_FOLDER);
	}

	/**
	 * Reads what the inline code of a shell runs.
	 *
	 * @param code  the code
	 * @param byZsh indicates whether zsh runs the code
	 */
	private void readInlineCode(String code, boolean byZsh)
	{
		ShellCommand.Programs inline = ShellCommand.read(code, byZsh);
		programs.addAll(inline.words());
		documents.addAll(inline.documents());
		readsScriptFromInput |= inline.readsScriptFromInput();
		zshReadsScriptFromInput |= inline.zshReadsScriptFromInput();
	}

	/**
	 * Indicates whether a word that follows a shell is one of its options.
	 *
	 * @param text the word
	 * @return {@code true} for {@code -} and for a word of two characters or more that starts with {@code -} or
	 *         {@code +}
	 */
	private static boolean isShellOption(String text)
	{
		return text.equals("-") || (text.length() > 1 && (text.charAt(0) == '-' || text.charAt(0) == '+'));
	}

	/**
	 * Reads what follows an interpreter that is not a shell: its options, and then its script file, unless the options
	 * give the code or the module to run.
	 *
	 * @param options how the interpreter reads its options
	 */
	private void readScript(Options options)
	{
		for (String option = nextOption(); option != null; option = nextOption())
		{
			if (options.runsNoScript(option))
				return;
			if (options.takesNextWord(option))
				skipWord();
		}
		if (!hasNext())
			return;
		// "-" and the names of standard input have the interpreter read its script from its input
		String script = peek().text();
		if (!script.equals("-") && !STANDARD_INPUT_FILES.contains(script))
			add(next(), ShellCommand.Lookup.CURRENT_FOLDER);
	}

	/**
	 * How an interpreter reads the options ahead of its script file.
	 *
	 * @param inlineOptions   the options that give the code to run, after which no script file runs
	 * @param valueOptions    the options whose value is the next word
	 * @param inlineLetters   the letters of an option cluster after which no script file runs
	 * @param valueLetters    the letters of an option cluster whose value is the rest of the cluster or the next word
	 * @param attachedLetters the characters of an option cluster whose value is the rest of the cluster
	 */
	private record Options(Set<String> inlineOptions, Set<String> valueOptions, String inlineLetters,
		String valueLetters, String attachedLetters)
	{
		/**
		 * Indicates whether an option gives the code or the module to run.
		 *
		 * @param option the option
		 * @return {@code true} if no script file follows the option
		 */
		boolean runsNoScript(String option)
		{
			String name = option;
			int assignment = option.indexOf('=');
			if (option.startsWith("--") && assignment >= 0)
				name = option.substring(0, assignment);
			if (inlineOptions.contains(name))
				return true;
			int letter = decidingLetter(option);
			return letter >= 0 && inlineLetters.indexOf(option.charAt(letter)) >= 0;
		}

		/**
		 * Indicates whether an option takes the next word as its value.
		 *
		 * @param option the option
		 * @return {@code true} if the next word is the option's value
		 */
		boolean takesNextWord(String option)
		{
			if (valueOptions.contains(option))
				return true;
			int letter = decidingLetter(option);
			return letter == option.length() - 1 && valueLetters.indexOf(option.charAt(letter)) >= 0;
		}

		/**
		 * Returns the first character of an option cluster after which the cluster's other characters are not options.
		 *
		 * @param option the option
		 * @return the character's index, or {@code -1} for a long option and for a cluster without such a character
		 */
		private int decidingLetter(String option)
		{
			if (option.startsWith("--"))
				return -1;
			String deciding = inlineLetters + valueLetters + attachedLetters;
			for (int i = 1; i < option.length(); ++i)
			{
				if (deciding.indexOf(option.charAt(i)) >= 0)
					return i;
			}
			return -1;
		}
	}
}
