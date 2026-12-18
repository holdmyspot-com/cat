package com.example.app;

import java.time.Duration;

/**
 * The settings of the application.
 *
 * @param timeout how long a request may take before it fails
 * @param retries how many times a failed request is sent again
 */
public record Settings(Duration timeout, int retries)
{
	/**
	 * The settings that apply when the user has configured none.
	 */
	public static final Settings DEFAULTS = new Settings(Duration.ofSeconds(30), 3);
}
