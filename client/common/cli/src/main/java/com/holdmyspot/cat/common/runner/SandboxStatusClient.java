package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Pause;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Asks the request server of the session that runs a command to report what the session's sandbox lets its commands
 * do with each folder on {@code PATH}, as a {@link SandboxStatusRequest}, because the session's commands cannot tell
 * from inside the sandbox.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 */
public final class SandboxStatusClient
{
	private final WorktreeRequestClient.Router router;
	private final JsonMapper json;
	private final Pause pause;

	/**
	 * Creates a client.
	 *
	 * @param router chooses where the request goes
	 * @param json   the document mapper
	 * @param pause  paces the checks for an answer
	 * @throws NullPointerException if any of the arguments are null
	 */
	public SandboxStatusClient(WorktreeRequestClient.Router router, JsonMapper json, Pause pause)
	{
		requireThat(router, "router").isNotNull();
		requireThat(json, "json").isNotNull();
		requireThat(pause, "pause").isNotNull();
		this.router = router;
		this.json = json;
		this.pause = pause;
	}

	/**
	 * Returns the report of the session's sandbox, as the receiver of its requests reads it.
	 *
	 * @return the report, or empty if nothing serves the session's requests
	 * @throws SessionRefusedException if the receiver refuses to report, with its reason
	 * @throws IOException             if the request cannot be sent, or the receiver stops before it answers, fails,
	 *                                 or answers with a malformed response
	 */
	public Optional<String> report() throws IOException
	{
		Optional<WorktreeRequestClient.Channel> opened = router.open();
		if (opened.isEmpty())
			return Optional.empty();
		WorktreeResponse response;
		try (WorktreeRequestClient.Channel channel = opened.get())
		{
			Path requests = channel.requests().toAbsolutePath();
			String id = SandboxStatusRequest.publish(json, requests);
			Path directory = SessionRequestAccess.responsesDirectory(requests).resolve(id);
			response = await(channel, directory);
			if (channel.removesResponses())
				TemporaryDirectories.deleteRecursively(directory);
		}
		return switch (response.status())
		{
			case WorktreeRequest.DONE ->
			{
				if (response.result().isEmpty())
					throw new IOException("The request server answered the sandbox status request without a report");
				yield response.result();
			}
			case WorktreeRequest.REFUSED -> throw new SessionRefusedException(response.reason());
			default -> throw new IOException("CAT could not report this session's sandbox: " + response.reason());
		};
	}

	/**
	 * Waits for the answer to the request.
	 *
	 * @param channel   the channel that the request went through
	 * @param directory the request's response directory
	 * @return the answer
	 * @throws IOException if the receiver stops serving before it answers, or the answer cannot be read
	 */
	private WorktreeResponse await(WorktreeRequestClient.Channel channel, Path directory) throws IOException
	{
		while (true)
		{
			Optional<WorktreeResponse> response = WorktreeResponse.read(json, directory);
			if (response.isPresent())
				return response.get();
			if (!channel.isServed())
			{
				// The receiver may have answered just before it ended
				response = WorktreeResponse.read(json, directory);
				if (response.isPresent())
					return response.get();
				throw new IOException("The request server ended before it answered the sandbox status request: " +
					directory.getFileName());
			}
			pause.pause();
		}
	}
}
