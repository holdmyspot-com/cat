package com.holdmyspot.cat.common.runner.test;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.NestedSessionLaunch;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Tests {@link NestedSessionLaunch}.
 */
public final class NestedSessionLaunchTest
{
	private static final String HARNESS = "harness-a";
	private static final String SLOT_ID = "s-1";

	/**
	 * Verifies that a resume is refused when the launch record names an option that a start does not fix.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(expectedExceptions = SessionRefusedException.class,
		expectedExceptionsMessageRegExp = ".*launch\\.json records --output, which no start records there.*")
	public void refusesOptionThatNoStartRecords() throws IOException
	{
		// Requirement: R-I261
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path results = cleanup.add(Files.createTempDirectory("cat-results-"));
			Files.writeString(launchRecord(results), """
				{"schema_version": 1, "arguments": ["--project", "/source", "--output", "/elsewhere"]}
				""", UTF_8);

			resume(results);
		}
	}

	/**
	 * Verifies that a resume is refused when the launch record holds another option's name as an option's value, which
	 * would put that option on the runner's command line.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(expectedExceptions = SessionRefusedException.class,
		expectedExceptionsMessageRegExp = ".*launch\\.json records --output, which no start records there.*")
	public void refusesOptionNameAsValue() throws IOException
	{
		// Requirement: R-I261
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path results = cleanup.add(Files.createTempDirectory("cat-results-"));
			Files.writeString(launchRecord(results), """
				{"schema_version": 1, "arguments": ["--deny-read", "--output"]}
				""", UTF_8);

			resume(results);
		}
	}

	/**
	 * Verifies that a resume is refused when the launch record names an option that takes a value without one.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(expectedExceptions = SessionRefusedException.class,
		expectedExceptionsMessageRegExp = ".*launch\\.json records --deny-read, which no start records there.*")
	public void refusesOptionWithoutValue() throws IOException
	{
		// Requirement: R-I261
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path results = cleanup.add(Files.createTempDirectory("cat-results-"));
			Files.writeString(launchRecord(results), """
				{"schema_version": 1, "arguments": ["--project", "/source", "--deny-read"]}
				""", UTF_8);

			resume(results);
		}
	}

	/**
	 * Verifies that a resume is refused when the launch record is a symbolic link, even to a well-formed record.
	 *
	 * @throws IOException if the filesystem operation fails
	 */
	@Test(expectedExceptions = SessionRefusedException.class,
		expectedExceptionsMessageRegExp = ".*launch\\.json is not a regular file.*")
	public void refusesLinkedFile() throws IOException
	{
		// Requirement: R-I261
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path results = cleanup.add(Files.createTempDirectory("cat-results-"));
			Path target = results.resolve("elsewhere.json");
			Files.writeString(target, """
				{"schema_version": 1, "arguments": ["--project", "/source"]}
				""", UTF_8);
			Files.createSymbolicLink(launchRecord(results), target);

			resume(results);
		}
	}

	/**
	 * Returns the path of the launch record of the nested session that {@link #resume(Path)} continues, after creating
	 * the nested session's directory.
	 *
	 * @param results the results folder
	 * @return the record's path
	 * @throws IOException if the directory cannot be created
	 */
	private static Path launchRecord(Path results) throws IOException
	{
		Path nestedSession = results.resolve(HARNESS).resolve(SLOT_ID);
		Files.createDirectories(nestedSession);
		return nestedSession.resolve(NestedSessionLaunch.FILE_NAME);
	}

	/**
	 * Reads the options of a runner that continues the nested session in {@code results}.
	 *
	 * @param results the results folder
	 * @return the options that the runner runs with
	 * @throws IOException if the launch record is refused or cannot be read
	 */
	private static String[] resume(Path results) throws IOException
	{
		String[] args = {"--results", results.toString(), "--slot-id", SLOT_ID, "--resume-slot",
			"5f0c2a8e-7b1d-4e3a-9c6f-2d8b1a4e7c90"};
		return NestedSessionLaunch.resumedArguments(JsonMapper.builder().build(), HARNESS, args);
	}
}
