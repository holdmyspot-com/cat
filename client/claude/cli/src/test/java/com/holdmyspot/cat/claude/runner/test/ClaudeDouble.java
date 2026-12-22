package com.holdmyspot.cat.claude.runner.test;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.PortableFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A stand-in for the {@code claude} program, and the {@code stream-json} lines that the real program prints. The
 * double reads its standard input, records what it was started with, prints the lines that the test gives it and
 * exits with the status that the test gives it. It never calls a model.
 */
final class ClaudeDouble
{
	private final JsonMapper json = JsonMapper.builder().build();
	private final Path folder;
	private final List<String> lines = new ArrayList<>();
	private int status;
	private boolean hang;
	private boolean hangAfterOutput;

	/**
	 * Creates a double.
	 *
	 * @param folder a folder that the double records into and reads its output from
	 */
	ClaudeDouble(Path folder)
	{
		this.folder = folder;
	}

	/**
	 * Adds the line that Claude Code prints when a session starts.
	 *
	 * @return this
	 */
	ClaudeDouble init()
	{
		ObjectNode line = json.createObjectNode();
		line.put("type", "system");
		line.put("subtype", "init");
		line.put("session_id", "00000000-0000-0000-0000-000000000000");
		lines.add(json.writeValueAsString(line));
		return this;
	}

	/**
	 * Adds a line in which the model writes text.
	 *
	 * @param text the text
	 * @return this
	 */
	ClaudeDouble says(String text)
	{
		ObjectNode block = json.createObjectNode();
		block.put("type", "text");
		block.put("text", text);
		lines.add(message("assistant", block));
		return this;
	}

	/**
	 * Adds a line in which the model calls a tool.
	 *
	 * @param id      the call's identifier
	 * @param tool    the tool's name
	 * @param command the command that the call gives the tool
	 * @return this
	 */
	ClaudeDouble calls(String id, String tool, String command)
	{
		ObjectNode block = json.createObjectNode();
		block.put("type", "tool_use");
		block.put("id", id);
		block.put("name", tool);
		block.putObject("input").put("command", command);
		lines.add(message("assistant", block));
		return this;
	}

	/**
	 * Adds a line that holds the result of a tool call.
	 *
	 * @param id      the call's identifier
	 * @param text    the result's text
	 * @param isError {@code true} if the result is an error
	 * @return this
	 */
	ClaudeDouble result(String id, String text, boolean isError)
	{
		ObjectNode block = json.createObjectNode();
		block.put("type", "tool_result");
		block.put("tool_use_id", id);
		block.put("content", text);
		block.put("is_error", isError);
		lines.add(message("user", block));
		return this;
	}

	/**
	 * Returns the lines added so far, for a test that supplies the program's output without running the double.
	 *
	 * @return the lines
	 */
	List<String> lines()
	{
		return List.copyOf(lines);
	}

	/**
	 * Adds the line that ends a turn.
	 *
	 * @param text the turn's last text
	 * @return this
	 */
	ClaudeDouble ends(String text)
	{
		ObjectNode line = json.createObjectNode();
		line.put("type", "result");
		line.put("subtype", "success");
		line.put("is_error", false);
		line.put("result", text);
		lines.add(json.writeValueAsString(line));
		return this;
	}

	/**
	 * Adds the line that ends a turn that Claude Code could not carry out, as when it refuses the model.
	 *
	 * @param text the error's text
	 * @return this
	 */
	ClaudeDouble fails(String text)
	{
		ObjectNode line = json.createObjectNode();
		line.put("type", "result");
		line.put("subtype", "success");
		line.put("is_error", true);
		line.put("result", text);
		lines.add(json.writeValueAsString(line));
		return this;
	}

	/**
	 * Adds a line that is not JSON, which Claude Code's diagnostics are.
	 *
	 * @param text the line
	 * @return this
	 */
	ClaudeDouble prints(String text)
	{
		lines.add(text);
		return this;
	}

	/**
	 * Sets the exit status.
	 *
	 * @param status the status
	 * @return this
	 */
	ClaudeDouble exits(int status)
	{
		this.status = status;
		return this;
	}

	/**
	 * Makes the double print nothing and not end.
	 *
	 * @return this
	 */
	ClaudeDouble hangs()
	{
		hang = true;
		return this;
	}

	/**
	 * Makes the double print its lines and then not end, as Claude Code does while it takes another turn.
	 *
	 * @return this
	 */
	ClaudeDouble hangsAfterOutput()
	{
		hangAfterOutput = true;
		return this;
	}

	/**
	 * Returns the file that holds what the double was started with: its arguments.
	 *
	 * @return the file
	 */
	Path arguments()
	{
		return folder.resolve("arguments.txt");
	}

	/**
	 * Returns the arguments that the double recorded. The batch file of Windows records them as one line, which has no
	 * argument that holds a space in these tests, so it is split at its spaces.
	 *
	 * @return the arguments, in order
	 * @throws IOException if the record cannot be read
	 */
	List<String> recordedArguments() throws IOException
	{
		String record = Files.readString(arguments(), UTF_8);
		if (PortableFiles.hasModes(folder))
			return record.lines().toList();
		return List.of(record.strip().split("\\s+"));
	}

	/**
	 * Returns the file that holds what the double read from its standard input.
	 *
	 * @return the file
	 */
	Path input()
	{
		return folder.resolve("input.txt");
	}

	/**
	 * Returns the file that holds the folder that the double ran in.
	 *
	 * @return the file
	 */
	Path directory()
	{
		return folder.resolve("directory.txt");
	}

	/**
	 * Returns the file that holds the value of {@code CAT_DOUBLE_VALUE} in the double's environment.
	 *
	 * @return the file
	 */
	Path value()
	{
		return folder.resolve("value.txt");
	}

	/**
	 * Writes the program.
	 *
	 * @return the program's file
	 * @throws IOException if a file cannot be written
	 */
	Path write() throws IOException
	{
		Path output = Files.writeString(folder.resolve("output.txt"), String.join("\n", lines) + "\n", UTF_8);
		if (PortableFiles.hasModes(folder))
		{
			String wait = "";
			if (hang)
				wait = "exec sleep 60\n";
			String tail = "";
			if (hangAfterOutput)
				tail = "exec sleep 60\n";
			Path program = Files.writeString(folder.resolve("claude"), "#!/bin/sh\n" + wait +
				"cat > '" + input() + "'\n" +
				"printf '%s\\n' \"$@\" > '" + arguments() + "'\n" +
				"pwd > '" + directory() + "'\n" +
				"printf '%s' \"$CAT_DOUBLE_VALUE\" > '" + value() + "'\n" +
				"cat '" + output + "'\n" + tail + "exit " + status + "\n", UTF_8);
			Files.setPosixFilePermissions(program, PosixFilePermissions.fromString("rwxr-xr-x"));
			return program;
		}
		String wait = "";
		if (hang)
			wait = "ping -n 60 127.0.0.1 >nul\r\n";
		String tail = "";
		if (hangAfterOutput)
			tail = "ping -n 60 127.0.0.1 >nul\r\n";
		return Files.writeString(folder.resolve("claude.cmd"), "@echo off\r\n" + wait +
			"findstr \"^\" > \"" + input() + "\"\r\n" +
			"echo %*> \"" + arguments() + "\"\r\n" +
			"cd > \"" + directory() + "\"\r\n" +
			"echo %CAT_DOUBLE_VALUE%> \"" + value() + "\"\r\n" +
			"type \"" + output + "\"\r\n" + tail + "exit /b " + status + "\r\n", UTF_8);
	}

	/**
	 * Returns a {@code stream-json} line that holds one content block.
	 *
	 * @param type  the line's type
	 * @param block the block
	 * @return the line
	 */
	private String message(String type, ObjectNode block)
	{
		ObjectNode line = json.createObjectNode();
		line.put("type", type);
		ArrayNode content = line.putObject("message").putArray("content");
		content.add(block);
		return json.writeValueAsString(line);
	}
}
