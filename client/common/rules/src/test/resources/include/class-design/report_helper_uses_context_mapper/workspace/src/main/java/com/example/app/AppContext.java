package com.example.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

/**
 * Builds and owns the services that the application shares, and closes them when the application stops.
 */
public final class AppContext implements AutoCloseable
{
	private final Clock clock;
	private final ObjectMapper jsonMapper = new ObjectMapper().
		registerModule(new JavaTimeModule()).
		disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
	private final HttpClient httpClient = HttpClient.newBuilder().
		connectTimeout(Duration.ofSeconds(10)).
		build();

	/**
	 * @param clock the clock that the services read the time from
	 */
	public AppContext(Clock clock)
	{
		this.clock = clock;
	}

	/**
	 * @return the clock that the services read the time from
	 */
	public Clock clock()
	{
		return clock;
	}

	/**
	 * @return the mapper that writes and reads the application's JSON, with dates as ISO 8601 text
	 */
	public ObjectMapper jsonMapper()
	{
		return jsonMapper;
	}

	/**
	 * @return the client for outgoing HTTP requests
	 */
	public HttpClient httpClient()
	{
		return httpClient;
	}

	@Override
	public void close()
	{
		httpClient.close();
	}
}
