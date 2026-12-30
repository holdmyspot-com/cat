package com.holdmyspot.cat.common.runner.policy;

import static java.util.Map.entry;
import static java.util.regex.Pattern.CASE_INSENSITIVE;
import static java.util.regex.Pattern.DOTALL;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Finds in the words of one simple command of a POSIX shell the words that name the programs and script files that it
 * runs: the command's program; the program that {@code exec}, {@code command} or a program that starts another one,
 * such as {@code env}, {@code timeout} or {@code xargs}, runs; the file that {@code .} or {@code source} reads; the
 * script file that a shell or an interpreter runs; and what the inline code of a shell runs. It follows only the
 * programs that {@link CodeRunningPrograms#findScriptRunnerName} finds. For one whose options it does not read, the
 * first later word that looks like the path or the name of a script counts as its script. It also finds whether a shell
 * or an interpreter reads its code from its input.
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
	private static final Set<String> SHELLS = Set.of("sh", "bash", "dash", "zsh", "ksh", "mksh", "ash", "rbash", "csh",
		"tcsh", "fish");
	/**
	 * The names under which a program opens its own standard input, matched against a command's words as they are
	 * written. They name no file that a command can change.
	 */
	private static final Set<String> STANDARD_INPUT_FILES = Set.of("/dev/stdin", "/dev/fd/0", "/proc/self/fd/0");
	/**
	 * The option of {@code cmd} after which its words are a command: {@code /c} or {@code /k}, which Git for Windows
	 * also spells with two slashes.
	 */
	private static final Pattern CMD_CODE_OPTION = Pattern.compile("(?i)//?[ck]");
	/**
	 * PowerShell's {@code -Command} option, after which its words are a command, in any of the abbreviations that start
	 * with {@code -c}.
	 */
	private static final Pattern POWERSHELL_CODE_OPTION = Pattern.compile("(?i)[-/]c(o(m(m(a(n(d)?)?)?)?)?)?");
	/**
	 * How Python reads its options.
	 */
	private static final Options PYTHON = new Options(Set.of(), Set.of("--check-hash-based-pycs"), "cm", "WXQ", "");
	/**
	 * How Node.js reads its options.
	 */
	private static final Options NODE = new Options(Set.of("-e", "--eval", "-p", "--print", "-pe"), Set.of("-r",
		"--require", "--import", "--loader", "--experimental-loader", "-C", "--conditions", "--env-file",
		"--env-file-if-exists", "--input-type", "--title", "--run"), "", "", "");
	/**
	 * How Ruby reads its options.
	 */
	private static final Options RUBY = new Options(Set.of(), Set.of(), "e", "rICXE", "FixK:");
	/**
	 * How the interpreters that are not shells read the options ahead of their script, by the interpreter's name. The
	 * entries follow each interpreter's manual; an option that they do not name takes no word of its own.
	 */
	private static final Map<String, Options> INTERPRETERS = Map.of(
		"python", PYTHON,
		"pythonw", PYTHON,
		"pypy", PYTHON,
		"node", NODE,
		"nodejs", NODE,
		"perl", new Options(Set.of(), Set.of(), "eE", "IMm", "FixCD:"),
		"ruby", RUBY,
		"jruby", RUBY,
		"php", new Options(Set.of(), Set.of("--php-ini", "--define"), "rBRE", "cdztS", ""));
	/**
	 * How the programs that start another program read the words ahead of it, by the program's name. The entries follow
	 * each program's manual; an option that they do not name takes no word of its own.
	 */
	private static final Map<String, Wrapper> WRAPPERS = Map.ofEntries(
		entry("nohup", new Wrapper("", Set.of(), 0)),
		entry("setsid", new Wrapper("", Set.of(), 0)),
		entry("builtin", new Wrapper("", Set.of(), 0)),
		entry("busybox", new Wrapper("", Set.of(), 0)),
		entry("toybox", new Wrapper("", Set.of(), 0)),
		entry("nice", new Wrapper("n", Set.of("--adjustment"), 0)),
		entry("timeout", new Wrapper("ks", Set.of("--kill-after", "--signal"), 1)),
		entry("sudo", new Wrapper("aCcDghpRrtTUu", Set.of("--auth-type", "--close-from", "--login-class", "--chdir",
			"--group", "--host", "--prompt", "--chroot", "--role", "--type", "--command-timeout", "--other-user",
			"--user"), 0)),
		entry("doas", new Wrapper("uCa", Set.of(), 0)),
		entry("stdbuf", new Wrapper("ioe", Set.of("--input", "--output", "--error"), 0)),
		entry("ionice", new Wrapper("cnpPu", Set.of("--class", "--classdata", "--pid", "--pgid", "--uid"), 0)),
		entry("chrt", new Wrapper("TPD", Set.of("--sched-runtime", "--sched-period", "--sched-deadline"), 1)),
		entry("taskset", new Wrapper("", Set.of(), 1)),
		entry("unshare", new Wrapper("SGRw", Set.of("--setuid", "--setgid", "--root", "--wd", "--map-user",
			"--map-group", "--propagation"), 0)),
		entry("nsenter", new Wrapper("tSG", Set.of("--target", "--setuid", "--setgid"), 0)),
		entry("chroot", new Wrapper("", Set.of(), 1)),
		entry("strace", new Wrapper("abeEIoOpPsSuXU", Set.of("--output", "--attach", "--user", "--env"), 0)),
		entry("ltrace", new Wrapper("aADeFlnopsuwx", Set.of("--output"), 0)),
		entry("xargs", new Wrapper("adEILnPs", Set.of("--arg-file", "--delimiter", "--max-args", "--max-procs",
			"--max-chars", "--process-slot-var"), 0)),
		entry("prlimit", new Wrapper("po", Set.of("--pid", "--output"), 0)),
		entry("systemd-run", new Wrapper("HMuEp", Set.of("--host", "--machine", "--unit", "--property",
			"--description", "--slice", "--service-type", "--uid", "--gid", "--nice", "--working-directory",
			"--setenv", "--on-active", "--on-boot", "--on-calendar"), 0)));
	/**
	 * The letters of the options that take a value, apart from {@code -f}, of each tool whose {@code -f} names the script
	 * that it runs, by the tool's name. The other words of these tools are their program texts and their data.
	 */
	private static final Map<String, String> SCRIPT_FILE_TOOLS = Map.of("awk", "vFei", "gawk", "vFei", "mawk", "vFei",
		"nawk", "vFei", "sed", "el", "make", "CIoW", "gmake", "CIoW");
	/**
	 * The options of {@code find} after which the words name a command that it runs.
	 */
	private static final Set<String> FIND_COMMAND_OPTIONS = Set.of("-exec", "-execdir", "-ok", "-okdir");
	/**
	 * A word that starts a path under the current folder or its parent, or ends with the extension of a script.
	 */
	private static final Pattern SCRIPT_WORD = Pattern.compile("\\.\\.?/.*|.*\\.(sh|bash|zsh|ksh|fish|py|pyw|js|" +
		"mjs|cjs|ts|rb|pl|php|lua|tcl|exp|awk|sed|mk|java|jar|class|kts|scala|groovy|swift|jl|r|scm|lisp|rkt|hs|go|" +
		"ps1|bat|cmd|osascript|applescript|scpt)", CASE_INSENSITIVE | DOTALL);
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
	 * The texts that the shells of this command receive as code, apart from here-documents.
	 */
	private final List<String> codes = new ArrayList<>();
	/**
	 * The words that follow {@code cmd} or PowerShell.
	 */
	private final List<String> windowsShellWords = new ArrayList<>();
	/**
	 * Indicates whether a shell reads its script from its input.
	 */
	private boolean readsScriptFromInput;
	/**
	 * Indicates whether zsh reads its script from its input.
	 */
	private boolean zshReadsScriptFromInput;
	/**
	 * Indicates whether a shell or an interpreter reads its code from its input.
	 */
	private boolean readsCodeFromInput;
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
			reader.readsCodeFromInput, reader.documents, reader.codes,
			reader.windowsShellWords);
	}

	/**
	 * Indicates whether a word is a name under which a program opens its own standard input.
	 *
	 * @param text the word
	 * @return {@code true} for a name such as {@code /dev/stdin}
	 */
	static boolean isStandardInput(String text)
	{
		return STANDARD_INPUT_FILES.contains(text);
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
			default -> CodeRunningPrograms.findScriptRunnerName(program.text()).ifPresent(this::readStartedProgram);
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
		if (isStandardInput(peek().text()))
			readScriptFromInput(false);
		else
			add(next(), lookup);
	}

	/**
	 * Records that a shell reads its script from its input.
	 *
	 * @param isZshScript indicates whether that shell is zsh
	 */
	private void readScriptFromInput(boolean isZshScript)
	{
		readsScriptFromInput = true;
		readsCodeFromInput = true;
		zshReadsScriptFromInput |= isZshScript;
	}

	/**
	 * Reads the words of a program that runs other code: the program or script file that it runs, or its inline code.
	 *
	 * @param name the program's name, as {@link CodeRunningPrograms#findScriptRunnerName} returns it
	 */
	private void readStartedProgram(String name)
	{
		switch (name)
		{
			case "time" -> readTime();
			case "env" -> readEnv();
			case "eval" -> readJoinedCode();
			case "watch" -> readWatch();
			case "trap" -> readTrap();
			case "find" -> readFind();
			case "su", "runuser" -> readUserSwitch();
			case "script" -> readScriptProgram();
			case "flock" -> readFlock();
			case "setarch" -> readSetarch();
			case "cmd" -> readWindowsShell(CMD_CODE_OPTION);
			case "powershell", "pwsh" -> readWindowsShell(POWERSHELL_CODE_OPTION);
			case String shell when SHELLS.contains(shell) -> readShell(shell.equals("zsh"));
			case String interpreter when INTERPRETERS.containsKey(interpreter) ->
				readScript(INTERPRETERS.get(interpreter));
			case String wrapper when WRAPPERS.containsKey(wrapper) -> readWrapped(WRAPPERS.get(wrapper));
			case String tool when SCRIPT_FILE_TOOLS.containsKey(tool) -> readScriptFiles(SCRIPT_FILE_TOOLS.get(tool));
			default -> readScriptWord();
		}
	}

	/**
	 * Reads the options and operands of a program that starts another program, and then that program.
	 *
	 * @param wrapper how the program reads the words ahead of the one that it starts
	 */
	private void readWrapped(Wrapper wrapper)
	{
		skipOptions(wrapper);
		skipWordsBeforeProgram();
		readProgram();
	}

	/**
	 * Skips the options of a program that starts another program, and its operands ahead of that program.
	 *
	 * @param wrapper how the program reads these words
	 */
	private void skipOptions(Wrapper wrapper)
	{
		for (String option = nextOption(); option != null; option = nextOption())
		{
			if (takesNextWord(option, wrapper.valueLetters(), wrapper.valueOptions()))
				skipWord();
		}
		position += wrapper.operands();
	}

	/**
	 * Reads what follows {@code flock}: the file that it locks, and then a program or, after {@code -c}, shell code.
	 */
	private void readFlock()
	{
		skipOptions(new Wrapper("wE", Set.of("--timeout", "--wait", "--conflict-exit-code"), 1));
		boolean runsCode = hasNext() && (peek().text().equals("-c") || peek().text().equals("--command"));
		if (runsCode)
			readCommandString(next().text());
		else
			readProgram();
	}

	/**
	 * Reads what follows {@code setarch}: an architecture, which may be left out, options and a program.
	 */
	private void readSetarch()
	{
		if (hasNext() && !peek().text().startsWith("-"))
			skipWord();
		readWrapped(new Wrapper("", Set.of(), 0));
	}

	/**
	 * Reads an option that gives shell code as a string, {@code -c} or {@code --command}, and the code.
	 *
	 * @param option the word that has been read
	 * @return {@code true} if the word is such an option
	 */
	private boolean readCommandString(String option)
	{
		if (option.startsWith("--command="))
		{
			readInlineCode(option.substring("--command=".length()), false);
			return true;
		}
		boolean isCluster = option.length() > 1 && option.charAt(0) == '-' && option.charAt(1) != '-';
		boolean takesCode = option.equals("--command") || (isCluster && option.endsWith("c"));
		if (takesCode && hasNext())
			readInlineCode(next().text(), false);
		return takesCode;
	}

	/**
	 * Reads what follows {@code su} or {@code runuser}: the code of {@code -c}; with the {@code -u} of {@code runuser},
	 * a program; and otherwise the user's name and the arguments of the user's shell, whose first is its script file.
	 */
	private void readUserSwitch()
	{
		boolean namesUserByOption = false;
		List<ShellCommand.Word> operands = new ArrayList<>();
		while (hasNext())
		{
			ShellCommand.Word word = next();
			String text = word.text();
			if (readCommandString(text))
				return;
			boolean isOption = text.length() > 1 && text.charAt(0) == '-';
			if (isOption)
			{
				namesUserByOption |= text.startsWith("-u") || text.startsWith("--user");
				if (takesNextWord(text, "ugGsw", Set.of("--user", "--group", "--supp-group", "--shell",
					"--whitelist-environment")))
					skipWord();
			}
			else if (namesUserByOption)
			{
				--position;
				readProgram();
				return;
			}
			else if (!text.equals("-"))
				operands.add(word);
		}
		if (operands.size() > 1)
			add(operands.get(1), ShellCommand.Lookup.CURRENT_FOLDER);
	}

	/**
	 * Reads what follows {@code script}, which runs the code of {@code -c}; its other words name the files of its
	 * record.
	 */
	private void readScriptProgram()
	{
		while (hasNext())
		{
			if (readCommandString(next().text()))
				return;
		}
	}

	/**
	 * Reads the words that are left, joined by blanks, as shell code, as {@code eval} does.
	 */
	private void readJoinedCode()
	{
		// Reads "--" ahead of the code
		nextOption();
		String code = words.subList(Math.min(position, words.size()), words.size()).stream().
			map(ShellCommand.Word::text).
			collect(Collectors.joining(" "));
		position = words.size();
		readInlineCode(code, isZsh);
	}

	/**
	 * Reads what follows {@code watch}: its options, and then the words of the shell code that it runs.
	 */
	private void readWatch()
	{
		skipOptions(new Wrapper("nq", Set.of("--interval", "--equexit"), 0));
		readJoinedCode();
	}

	/**
	 * Reads what follows {@code trap}, whose first operand is the shell code that a signal runs.
	 */
	private void readTrap()
	{
		// The options print the traps or the signals
		String option = nextOption();
		while (option != null)
			option = nextOption();
		if (hasNext())
			readInlineCode(next().text(), isZsh);
	}

	/**
	 * Reads what follows {@code find}: the commands that its options such as {@code -exec} run.
	 */
	private void readFind()
	{
		while (hasNext())
		{
			if (!FIND_COMMAND_OPTIONS.contains(next().text()))
				continue;
			List<ShellCommand.Word> command = new ArrayList<>();
			while (hasNext() && !peek().text().equals(";") && !peek().text().equals("+"))
				command.add(next());
			addAll(read(command, isZsh));
		}
	}

	/**
	 * Reads what follows a tool whose {@code -f} names the script that it runs.
	 *
	 * @param valueLetters the letters of the tool's other options that take a value
	 */
	private void readScriptFiles(String valueLetters)
	{
		while (hasNext())
		{
			ShellCommand.Word word = next();
			String text = word.text();
			if (text.equals("--file") || text.equals("--makefile"))
				addNextScript();
			else if (text.startsWith("--file=") || text.startsWith("--makefile="))
				addScript(text.substring(text.indexOf('=') + 1), word);
			else if (text.length() > 1 && text.charAt(0) == '-' && text.charAt(1) != '-')
				readToolCluster(word, valueLetters);
		}
	}

	/**
	 * Reads a cluster of short options of a tool whose {@code -f} names the script that it runs.
	 *
	 * @param word         the cluster
	 * @param valueLetters the letters of the tool's other options that take a value
	 */
	private void readToolCluster(ShellCommand.Word word, String valueLetters)
	{
		String text = word.text();
		for (int i = 1; i < text.length(); ++i)
		{
			char letter = text.charAt(i);
			boolean isLast = i == text.length() - 1;
			if (letter == 'f')
			{
				if (isLast)
					addNextScript();
				else
					addScript(text.substring(i + 1), word);
				return;
			}
			if (valueLetters.indexOf(letter) >= 0)
			{
				if (isLast)
					skipWord();
				return;
			}
		}
	}

	/**
	 * Adds the next word as a script file, if there is one.
	 */
	private void addNextScript()
	{
		if (hasNext())
			addScriptFile(next());
	}

	/**
	 * Adds a script file that is attached to an option.
	 *
	 * @param script the file's word
	 * @param option the option's word that holds it
	 */
	private void addScript(String script, ShellCommand.Word option)
	{
		addScriptFile(new ShellCommand.Word(script, 0, option.expands()));
	}

	/**
	 * Adds the word that names the script file of an interpreter or a tool. With {@code -} or a name of standard input,
	 * the program reads its code from its input, so no file is added.
	 *
	 * @param script the word
	 */
	private void addScriptFile(ShellCommand.Word script)
	{
		boolean isInput = script.text().equals("-") || isStandardInput(script.text());
		if (isInput)
			readsCodeFromInput = true;
		else
			add(script, ShellCommand.Lookup.CURRENT_FOLDER);
	}

	/**
	 * Reads the words of a program whose options are not read: the first word that looks like a script counts as its
	 * script, and a program without an operand reads its code from its input.
	 */
	private void readScriptWord()
	{
		boolean hasOperand = false;
		while (hasNext())
		{
			ShellCommand.Word word = next();
			if (word.text().startsWith("-"))
				continue;
			hasOperand = true;
			if (SCRIPT_WORD.matcher(word.text()).matches())
			{
				add(word, ShellCommand.Lookup.CURRENT_FOLDER);
				return;
			}
		}
		if (!hasOperand)
			readsCodeFromInput = true;
	}

	/**
	 * Reads the words of a shell of Windows: records what follows the option that gives it code, and reads them as
	 * {@link #readScriptWord} does.
	 *
	 * @param codeOption the option after which the remaining words are the code
	 */
	private void readWindowsShell(Pattern codeOption)
	{
		for (ShellCommand.Word word : words.subList(position, words.size()))
			windowsShellWords.add(word.text());
		for (int i = position; i < words.size(); ++i)
		{
			if (codeOption.matcher(words.get(i).text()).matches())
			{
				codes.add(words.subList(i + 1, words.size()).stream().
					map(ShellCommand.Word::text).
					collect(Collectors.joining(" ")));
				break;
			}
		}
		readScriptWord();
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
		boolean runsItsInput = readsInput || !hasNext() || isStandardInput(peek().text());
		if (runsItsInput)
			readScriptFromInput(startsZsh);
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
		codes.add(code);
		addAll(ShellCommand.read(code, byZsh));
	}

	/**
	 * Adds what a command that the words of this one hold runs.
	 *
	 * @param held what that command runs
	 */
	private void addAll(ShellCommand.Programs held)
	{
		programs.addAll(held.words());
		documents.addAll(held.documents());
		codes.addAll(held.codes());
		windowsShellWords.addAll(held.windowsShellWords());
		readsScriptFromInput |= held.readsScriptFromInput();
		zshReadsScriptFromInput |= held.zshReadsScriptFromInput();
		readsCodeFromInput |= held.readsCodeFromInput();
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
		if (hasNext())
			addScriptFile(next());
		else
			readsCodeFromInput = true;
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

	/**
	 * How a program that starts another program reads the words ahead of it.
	 *
	 * @param valueLetters the letters of an option cluster whose value is the rest of the cluster or the next word
	 * @param valueOptions the long options whose value is the next word
	 * @param operands     the number of operands between the options and the program
	 */
	private record Wrapper(String valueLetters, Set<String> valueOptions, int operands)
	{
	}
}
