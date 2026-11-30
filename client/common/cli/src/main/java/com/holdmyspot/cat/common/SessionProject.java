package com.holdmyspot.cat.common;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;
import tools.jackson.databind.json.JsonMapper;

/**
 * The project folder of a harness session, as the harness's own record of the session names it: the one place in CAT
 * that derives a session's project. The record is the session's transcript, which the harness writes in its
 * configuration directory and which names the folder that the harness started the session in. Neither the working
 * directory of a command, the {@code cwd} of a hook event, a marker file nor a folder that holds {@code .cat} or
 * {@code .git} says which project a session belongs to.
 *
 * @param project    the absolute, normalized project folder, which exists
 * @param transcript the absolute, normalized record that names it
 */
public record SessionProject(Path project, Path transcript)
{
	/**
	 * Creates a value.
	 *
	 * @param project    the project folder
	 * @param transcript the record that names it
	 * @throws NullPointerException     if any argument is null
	 * @throws IllegalArgumentException if any argument is not absolute
	 */
	public SessionProject
	{
		requireThat(project, "project").isNotNull().isAbsolute();
		requireThat(transcript, "transcript").isNotNull().isAbsolute();
	}

	/**
	 * Finds the project of a session in its harness's record.
	 *
	 * @param harness                the harness that runs the session
	 * @param sessionId              the session's ID, a UUID in canonical form
	 * @param configurationDirectory the harness's configuration directory, which holds the record
	 * @param json                   parses the record
	 * @return the project and the record that names it
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if {@code sessionId} is not a UUID in canonical form, or if the record cannot be read
	 * @throws SessionRecordException if the harness has no record of the session in {@code configurationDirectory}, if
	 *   more than one file holds it (a file that two paths name, such as through a linked folder, is one file), if it
	 *   names no absolute folder, or if the folder that it names does not exist. The message names the session and the
	 *   store that was checked.
	 */
	public static SessionProject resolve(SessionHarness harness, String sessionId, Path configurationDirectory,
		JsonMapper json) throws IOException
	{
		requireThat(harness, "harness").isNotNull();
		requireThat(sessionId, "sessionId").isNotNull();
		requireThat(configurationDirectory, "configurationDirectory").isNotNull();
		requireThat(json, "json").isNotNull();
		if (!SessionDirectory.isSessionId(sessionId))
			throw new IOException("The session ID is not a UUID in canonical form: " + sessionId);
		Path store = configurationDirectory.toAbsolutePath().normalize();
		SortedSet<Path> paths = new TreeSet<>();
		for (String pattern : harness.transcripts())
			paths.addAll(TranscriptFiles.matching(store, pattern.replace(SessionHarness.SESSION_ID, sessionId)));
		List<Path> records = distinctFiles(paths);
		String subject = "the " + harness.id() + " session " + sessionId;
		if (records.isEmpty())
		{
			throw new SessionRecordException("CAT found no record of " + subject + " in " + store + ", where " +
				harness.id() + " keeps its transcripts (" + String.join(", ", harness.transcripts()) + ")");
		}
		if (records.size() > 1)
		{
			throw new SessionRecordException("CAT found more than one record of " + subject + " in " + store + ": " +
				records);
		}
		Path record = records.getFirst();
		Optional<Path> named = harness.projectInTranscript().in(record, json);
		if (named.isEmpty() || !named.get().isAbsolute())
		{
			throw new SessionRecordException("The record " + record + " of " + subject + " does not name the " +
				"absolute folder that the session started in");
		}
		Path project = named.get().toAbsolutePath().normalize();
		if (!Files.isDirectory(project))
		{
			throw new SessionRecordException("The record " + record + " of " + subject + " names the project " + project +
				", which is not a folder");
		}
		return new SessionProject(project, record);
	}

	/**
	 * Returns one path for each file that the paths name. A harness may keep a project folder as a link to another
	 * one, so that a file is reached through two paths, and those paths are one record.
	 *
	 * @param paths the paths of regular files, in path order
	 * @return the first path of each distinct file, in path order
	 * @throws IOException if a file cannot be compared
	 */
	private static List<Path> distinctFiles(SortedSet<Path> paths) throws IOException
	{
		List<Path> distinct = new ArrayList<>();
		for (Path path : paths)
		{
			boolean seen = false;
			for (Path kept : distinct)
			{
				if (Files.isSameFile(kept, path))
				{
					seen = true;
					break;
				}
			}
			if (!seen)
				distinct.add(path);
		}
		return distinct;
	}
}
