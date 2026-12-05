package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * A request to report what the sandbox of the session that makes it lets its commands do with each folder on
 * {@code PATH}. The session's commands cannot tell from inside the sandbox, and the write test that settles an
 * uncertain folder starts the session's harness, so the session's request server reads the session and runs the test
 * outside the sandbox, from its own reading of the session and its own environment's {@code PATH}. A nested session's
 * runner refuses it.
 * <p>
 * The request travels as a request archive whose name starts with {@link #PREFIX}, in the same {@code requests}
 * directory as a launch, and is answered by a {@link WorktreeResponse} in the same {@code responses} directory: done,
 * with the report as its result, refused with the reason, or failed with the cause. Its document holds its format
 * version and the value of the sandbox probe that the asking command ran, which shows the request server whether a
 * sandbox confines that command, so it chooses nothing: not the folders, the settings, nor the programs that the test
 * starts.
 */
public final class SandboxStatusRequest
{
	/**
	 * The start of the name of a sandbox status request's archive, before its identifier.
	 */
	public static final String PREFIX = "sandbox-status-";
	private static final int FORMAT_VERSION = 1;
	private static final String VERSION_FIELD = "format_version";

	/**
	 * Prevents construction.
	 */
	private SandboxStatusRequest()
	{
	}

	/**
	 * Publishes a request into a requests directory under a new identifier, after running the asking command's
	 * sandbox probe.
	 *
	 * @param json     the document mapper
	 * @param requests the requests directory
	 * @return the request's identifier, which names its response directory
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the archive cannot be written
	 */
	public static String publish(JsonMapper json, Path requests) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(requests, "requests").isNotNull();
		String id = PREFIX + UUID.randomUUID();
		ObjectNode manifest = json.createObjectNode().put(VERSION_FIELD, FORMAT_VERSION);
		SandboxProbes.stamp(manifest, requests, id, false, json);
		RequestArchive.packDocument(json, requests.resolve(id + RequestArchive.EXTENSION), manifest,
			RequestLimits.IN_NESTED_SESSION);
		return id;
	}

	/**
	 * Requires an extracted archive to hold a sandbox status request.
	 *
	 * @param json   the document mapper
	 * @param inputs the private directory that holds the extracted archive
	 * @return the value of the asking command's sandbox probe, or empty if the request carries none
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the archive holds anything besides its document, or the document is not valid
	 *                              JSON, has another format version or holds another field, or its probe value is
	 *                              malformed
	 */
	public static Optional<String> read(JsonMapper json, Path inputs) throws IOException
	{
		requireThat(json, "json").isNotNull();
		requireThat(inputs, "inputs").isNotNull();
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(inputs))
		{
			for (Path entry : entries)
			{
				String name = entry.getFileName().toString();
				if (!name.equals(RequestArchive.MANIFEST))
				{
					throw new IOException("A sandbox status request holds only " + RequestArchive.MANIFEST + ", not " +
						name);
				}
			}
		}
		Path file = inputs.resolve(RequestArchive.MANIFEST);
		if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
			throw new IOException("Request archive requires " + RequestArchive.MANIFEST);
		JsonNode value;
		try
		{
			value = json.readTree(Files.readAllBytes(file));
		}
		catch (JacksonException e)
		{
			throw new IOException("Request manifest is not valid JSON: " + e.getOriginalMessage(), e);
		}
		if (!value.isObject())
			throw new IOException("Request manifest must be a JSON object");
		for (String field : value.propertyNames())
		{
			if (!field.equals(VERSION_FIELD) && !field.equals(SandboxProbes.FIELD))
				throw new IOException("A sandbox status request may not choose " + field);
		}
		JsonNode version = value.path(VERSION_FIELD);
		if (!version.isInt() || version.intValue() != FORMAT_VERSION)
			throw new IOException("A sandbox status request's " + VERSION_FIELD + " must be " + FORMAT_VERSION);
		return SandboxProbes.value(value);
	}
}
