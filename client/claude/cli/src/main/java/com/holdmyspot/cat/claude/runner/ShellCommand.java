package com.holdmyspot.cat.claude.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.util.regex.Pattern.DOTALL;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reads from a command of a POSIX shell the word that names the program of each of the commands that it joins, groups
 * or negates. It reads the command's text only: it expands nothing, so it does not see the commands that an expansion,
 * a script or {@code eval} runs.
 */
final class ShellCommand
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
	 * The command.
	 */
	private final String command;
	/**
	 * The program words that have been read.
	 */
	private final List<ProgramWord> programs = new ArrayList<>();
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
	 * Indicates whether the word that follows is the target of a redirection.
	 */
	private boolean isRedirectTarget;
	/**
	 * Indicates whether the program of the command that is being read has been read.
	 */
	private boolean hasProgram;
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
	 * Returns the program words of a command.
	 *
	 * @param command the command, as {@code sh -c} receives it
	 * @return the words, in the order of the command; a word that is empty once its quotes are removed is left out
	 * @throws NullPointerException if {@code command} is null
	 */
	static List<ProgramWord> programWords(String command)
	{
		requireThat(command, "command").isNotNull();
		ShellCommand reader = new ShellCommand(command);
		reader.read();
		return List.copyOf(reader.programs);
	}

	/**
	 * Reads the command to its end.
	 */
	private void read()
	{
		while (position < command.length())
		{
			char next = nextCharacter();
			switch (next)
			{
				case ' ', '\t' -> endWord();
				case '\n', '|', '&', ';', '(', ')' -> endCommand();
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
	 * Ends the word, which is the command's program if it is the first word that is neither an assignment, a word that
	 * precedes a program nor the target of a redirection.
	 */
	private void endWord()
	{
		if (!inWord)
			return;
		if (isRedirectTarget)
			isRedirectTarget = false;
		else if (!hasProgram && !precedesProgram())
		{
			hasProgram = true;
			boolean startsWithUnquotedTilde = unquotedPrefix > 0 && word.charAt(0) == '~';
			// A quoted slash after the tilde keeps the shell from reading the tilde as a home folder
			boolean isSlashQuoted = unquotedPrefix == 1 && word.length() > 1 && word.charAt(1) == '/';
			if (!word.isEmpty())
				programs.add(new ProgramWord(word.toString(), startsWithUnquotedTilde && !isSlashQuoted, expands));
		}
		clearWord();
	}

	/**
	 * Indicates whether the word is one that a shell reads ahead of a command's program.
	 *
	 * @return {@code true} for a variable assignment or a word such as {@code !} or {@code then}
	 */
	private boolean precedesProgram()
	{
		boolean isReservedWord = unquotedPrefix == word.length() && WORDS_BEFORE_PROGRAM.contains(word.toString());
		boolean isAssignment = word.indexOf("=") < unquotedPrefix && ASSIGNMENT.matcher(word).matches();
		return isReservedWord || isAssignment;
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
		hasProgram = false;
		isRedirectTarget = false;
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

		boolean isHereDocument = first == '<' && nextIsOneOf("<");
		while (nextIsOneOf("<>&|"))
			++position;
		if (isHereDocument && nextIsOneOf("-"))
			++position;
		isRedirectTarget = true;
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
	 * A word that names the program of a command.
	 *
	 * @param text            the word without its quotes
	 * @param startsWithTilde indicates whether the shell reads a {@code ~} at the word's start as a home folder
	 * @param expands         indicates whether the word holds an expansion, whose text is known only when the command
	 *                        runs
	 */
	record ProgramWord(String text, boolean startsWithTilde, boolean expands)
	{
		/**
		 * Creates a word.
		 *
		 * @param text            the word without its quotes
		 * @param startsWithTilde indicates whether the shell reads a {@code ~} at the word's start as a home folder
		 * @param expands         indicates whether the word holds an expansion, whose text is known only when the command
		 *                        runs
		 * @throws NullPointerException     if {@code text} is null
		 * @throws IllegalArgumentException if {@code text} is empty
		 */
		ProgramWord
		{
			requireThat(text, "text").isNotEmpty();
		}
	}
}
