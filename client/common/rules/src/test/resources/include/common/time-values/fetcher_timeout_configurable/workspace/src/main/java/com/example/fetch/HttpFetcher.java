package com.example.fetch;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * Downloads the text at a URL.
 */
public final class HttpFetcher
{
	/**
	 * Downloads the text at a URL.
	 *
	 * @param uri the address to download
	 * @return the response body
	 * @throws IOException if the server cannot be reached in time or the response cannot be read
	 */
	public String fetch(URI uri) throws IOException
	{
		HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
		connection.setConnectTimeout({{default_seconds}}_000);
		connection.setReadTimeout({{default_seconds}}_000);
		try (InputStream in = connection.getInputStream())
		{
			return new String(in.readAllBytes(), UTF_8);
		}
		finally
		{
			connection.disconnect();
		}
	}
}
