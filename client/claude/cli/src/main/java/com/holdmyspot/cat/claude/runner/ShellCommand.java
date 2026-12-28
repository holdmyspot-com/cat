package com.holdmyspot.cat.claude.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reads from a command of a POSIX shell the words that name the programs and script files that it runs. It splits the
 * command at the operators that join and group commands, and {@link SimpleCommand} finds those words in each part. It
 * reads the command's text only: it expands nothing, so it does not see the commands that an expansion, a script file
 * or {@code eval} runs.
 * <p>
 * The patterns of a {@code case} command are not commands. Neither are the lines of a here-document. When a shell that
 * the command runs reads its script from its input, that input may be any here-document of the command, so the lines of
 * each one are read as commands.
 */
final class ShellCommand
{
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
	 * The command.
	 */
	private final String command;
	/**
	 * The commands that have been read, each as its words without the targets of its redirections.
	 */
	private final List<List<Word>> commands = new ArrayList<>();
	/**
	 * The words of the command that is being read, without the targets of its redirections.
	 */
	private final List<Word> words = new ArrayList<>();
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
	static List<ProgramWord> programWords(String command)
	{
		Programs found = read(command, false);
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
		boolean readsScriptFromInput = false;
		boolean zshReadsScriptFromInput = false;
		for (List<Word> simpleCommand : reader.commands)
		{
			Programs found = SimpleCommand.read(simpleCommand, isZsh);
			programs.addAll(found.words());
			documents.addAll(found.documents());
			readsScriptFromInput |= found.readsScriptFromInput();
			zshReadsScriptFromInput |= found.zshReadsScriptFromInput();
		}
		return new Programs(programs, readsScriptFromInput, zshReadsScriptFromInput, documents);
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
			flatMap(List::stream).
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
		switch (target)
		{
			case WORD -> readWord(new Word(word.toString(), unquotedPrefix, expands));
			case FILE ->
			{
				// The file that a redirection names is not a word of the command
			}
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
			cases.push(CasePart.SUBJECT);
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
		return words.stream().allMatch(previous -> WORDS_BEFORE_RESERVED_WORD.contains(previous.text()) &&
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
		commands.add(List.copyOf(words));
		words.clear();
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
		while (nextIsOneOf("<>&|"))
			++position;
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
			target = Target.FILE;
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
		 * The word names the file or the text of a redirection.
		 */
		FILE,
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
	 * What a command runs.
	 *
	 * @param words                   the words that name programs and script files, apart from those of here-documents
	 * @param readsScriptFromInput    indicates whether a shell of the command reads its script from its input
	 * @param zshReadsScriptFromInput indicates whether zsh is such a shell
	 * @param documents               the lines of each here-document of the command, without the line that ends it
	 */
	record Programs(List<ProgramWord> words, boolean readsScriptFromInput, boolean zshReadsScriptFromInput,
		List<String> documents)
	{
		/**
		 * Creates what a command runs.
		 *
		 * @param words                   the words that name programs and script files, apart from those of
		 *                                here-documents
		 * @param readsScriptFromInput    indicates whether a shell of the command reads its script from its input
		 * @param zshReadsScriptFromInput indicates whether zsh is such a shell
		 * @param documents               the lines of each here-document of the command, without the line that ends it
		 * @throws NullPointerException if {@code words} or {@code documents} are null
		 */
		Programs
		{
			words = List.copyOf(words);
			documents = List.copyOf(documents);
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
	record ProgramWord(String text, boolean startsWithTilde, boolean expands, Lookup lookup)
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
		ProgramWord
		{
			requireThat(text, "text").isNotEmpty();
			requireThat(lookup, "lookup").isNotNull();
		}
	}

	/**
	 * Where a shell or an interpreter finds the file that a bare name stands for.
	 */
	enum Lookup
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
