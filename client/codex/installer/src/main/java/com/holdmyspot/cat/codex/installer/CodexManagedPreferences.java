package com.holdmyspot.cat.codex.installer;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads the configuration layer that an administrator pushes to Codex on macOS: the {@code config_toml_base64} value
 * of the managed preferences of {@code com.openai.codex}, a base64 text that holds the TOML of a configuration file.
 * Codex applies the layer above every other, the machine-wide {@code managed_config.toml} included.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
final class CodexManagedPreferences
{
	/**
	 * The key of the managed preferences that holds the layer.
	 */
	static final String KEY = "config_toml_base64";
	/**
	 * Bounds a file, and the TOML that it holds, to 1 MiB.
	 */
	private static final int MAX_BYTES = 1024 * 1024;

	/**
	 * The configuration that a property list holds.
	 *
	 * @param file   the property list
	 * @param values the configuration
	 */
	record Layer(Path file, ObjectNode values)
	{
		/**
		 * Creates the layer.
		 *
		 * @param file   the property list
		 * @param values the configuration
		 * @throws NullPointerException if any argument is null
		 */
		Layer
		{
			requireThat(file, "file").isNotNull();
			requireThat(values, "values").isNotNull();
		}
	}

	/**
	 * A property list that CAT cannot read.
	 */
	static final class Unreadable extends Exception
	{
		private static final long serialVersionUID = 0L;

		/**
		 * Creates the exception.
		 *
		 * @param message what CAT could not read, which file, and why
		 */
		private Unreadable(String message)
		{
			super(message);
		}

		/**
		 * Creates the exception.
		 *
		 * @param message what CAT could not read, which file, and why
		 * @param cause   the cause
		 */
		private Unreadable(String message, Throwable cause)
		{
			super(message, cause);
		}
	}

	/**
	 * Prevents instantiation.
	 */
	private CodexManagedPreferences()
	{
	}

	/**
	 * Reads the layer from the files that macOS delivers the managed preferences in. A file that does not exist, or
	 * that holds no layer because it has no {@code config_toml_base64}, adds nothing. When two files hold a layer and
	 * the layers differ, CAT does not know which of them Codex applies.
	 *
	 * @param files the files, which are absent on a platform that has no managed preferences
	 * @return the layer, or empty if no file holds one
	 * @throws NullPointerException if {@code files} is null
	 * @throws Unreadable           if a file exists and CAT cannot read the layer from it, or two files hold different
	 *                              layers
	 */
	static Optional<Layer> read(List<Path> files) throws Unreadable
	{
		requireThat(files, "files").isNotNull();
		Layer first = null;
		for (Path file : files)
		{
			if (!Files.isRegularFile(file))
				continue;
			Optional<ObjectNode> values = readFile(file);
			if (values.isEmpty())
				continue;
			if (first == null)
				first = new Layer(file, values.get());
			else if (!first.values().equals(values.get()))
			{
				throw new Unreadable("CAT could not read " + first.file() + " and " + file + ", because both hold " +
					"a managed configuration and they differ, so it cannot tell which one Codex applies");
			}
		}
		return Optional.ofNullable(first);
	}

	/**
	 * Reads the layer from one file.
	 *
	 * @param file the file
	 * @return the layer, or empty if the file has no {@code config_toml_base64}
	 * @throws Unreadable if the file is not a property list, or its value is not the base64 text of a TOML table
	 */
	private static Optional<ObjectNode> readFile(Path file) throws Unreadable
	{
		try
		{
			if (Files.size(file) > MAX_BYTES)
				throw unreadable(file, "it exceeds 1 MiB");
			Optional<String> encoded = PropertyList.stringValue(Files.readAllBytes(file), KEY);
			if (encoded.isEmpty())
				return Optional.empty();
			byte[] decoded;
			try
			{
				String text = encoded.get().strip();
				if (text.length() % 4 != 0)
					throw new IllegalArgumentException("its length is not a multiple of 4");
				decoded = Base64.getDecoder().decode(text);
			}
			catch (IllegalArgumentException e)
			{
				throw unreadable(file, KEY + " is not base64 text: " + e.getMessage());
			}
			if (decoded.length > MAX_BYTES)
				throw unreadable(file, KEY + " exceeds 1 MiB");
			String toml;
			try
			{
				toml = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).
					onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(decoded)).toString();
			}
			catch (CharacterCodingException _)
			{
				throw unreadable(file, KEY + " does not hold UTF-8 text");
			}
			if (toml.isBlank())
				return Optional.of(TomlText.table());
			JsonNode document = TomlText.tryParse(toml);
			if (document instanceof ObjectNode values)
				return Optional.of(values);
			throw unreadable(file, KEY + " does not hold a TOML table");
		}
		catch (PropertyList.Malformed | IOException e)
		{
			throw new Unreadable(message(file, e.getMessage()), e);
		}
	}

	/**
	 * Creates the exception for a file.
	 *
	 * @param file  the file
	 * @param cause why CAT cannot read it
	 * @return the exception
	 */
	private static Unreadable unreadable(Path file, String cause)
	{
		return new Unreadable(message(file, cause));
	}

	/**
	 * Returns the message for a file that CAT cannot read.
	 *
	 * @param file  the file
	 * @param cause why CAT cannot read it
	 * @return the message
	 */
	private static String message(Path file, String cause)
	{
		return "CAT could not read " + file + ", because " + cause + ", so it cannot tell what Codex's managed " +
			"configuration grants";
	}
}
