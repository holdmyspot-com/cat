package com.example.fetch;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads the news feeds that the application shows.
 */
public final class FeedReader
{
	private final HttpFetcher fetcher = new HttpFetcher();

	/**
	 * Downloads every feed.
	 *
	 * @param feeds the feeds' addresses
	 * @return the feeds' text, in the same order
	 * @throws IOException if a feed cannot be downloaded
	 */
	public List<String> readAll(List<URI> feeds) throws IOException
	{
		List<String> texts = new ArrayList<>();
		for (URI feed : feeds)
			texts.add(fetcher.fetch(feed));
		return texts;
	}
}
