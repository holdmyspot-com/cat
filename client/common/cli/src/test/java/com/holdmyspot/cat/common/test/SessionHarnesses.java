package com.holdmyspot.cat.common.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.SessionHarness;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Harness values that model the two transcript layouts that a CAT session directory's sweep handles: one transcript
 * file in any project directory, and transcripts in nested or archived directories.
 */
public final class SessionHarnesses
{
	/**
	 * A harness that keeps each transcript in one directory per project.
	 */
	public static final SessionHarness HARNESS_A = new SessionHarness("harness-a", "HARNESS_A_SESSION",
		"HARNESS_A_CONFIGURATION", Path.of(".harness-a"), List.of("projects/*/" + SessionHarness.SESSION_ID + ".jsonl"),
		SessionHarnesses::firstLine, _ -> List::of);
	/**
	 * A harness that keeps transcripts in dated directories and moves archived ones to a flat directory.
	 */
	public static final SessionHarness HARNESS_B = new SessionHarness("harness-b", "HARNESS_B_SESSION",
		"HARNESS_B_CONFIGURATION", Path.of(".harness-b"),
		List.of("sessions/**/rollout-*-" + SessionHarness.SESSION_ID + ".jsonl",
			"archived_sessions/rollout-*-" + SessionHarness.SESSION_ID + ".jsonl"), SessionHarnesses::firstLine,
		_ -> List::of);

	/**
	 * Reads the project that a transcript of these harnesses names: the first line, an absolute path. This models only
	 * what the tests observe, that the harness's own record names the project.
	 *
	 * @param transcript the transcript
	 * @param json       parses the transcript's records
	 * @return the project, or empty if the first line is blank or not an absolute path
	 * @throws IOException if the transcript cannot be read
	 */
	private static Optional<Path> firstLine(Path transcript, JsonMapper json) throws IOException
	{
		requireThat(json, "json").isNotNull();
		List<String> lines = Files.readAllLines(transcript);
		if (lines.isEmpty() || lines.getFirst().isBlank())
			return Optional.empty();
		Path project = Path.of(lines.getFirst().strip());
		if (!project.isAbsolute())
			return Optional.empty();
		return Optional.of(project);
	}

	/**
	 * Prevents instantiation.
	 */
	private SessionHarnesses()
	{
	}
}
