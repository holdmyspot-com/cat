package com.example.ui;

import java.util.ResourceBundle;

/**
 * The labels that the user interface shows, in the user's language.
 */
public final class Labels
{
	private final ResourceBundle bundle;

	/**
	 * Creates labels that read the given bundle.
	 *
	 * @param bundle the labels of one language
	 */
	public Labels(ResourceBundle bundle)
	{
		this.bundle = bundle;
	}

	/**
	 * Returns the label for a key.
	 *
	 * @param key the label's key
	 * @return the label
	 * @throws java.util.MissingResourceException if the bundle has no label for {@code key}
	 */
	public String text(String key)
	{
		return bundle.getString(key);
	}
}
