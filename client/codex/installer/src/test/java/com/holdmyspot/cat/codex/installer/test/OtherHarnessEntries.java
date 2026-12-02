package com.holdmyspot.cat.codex.installer.test;

import com.holdmyspot.cat.common.installation.HarnessInstallation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

/**
 * The read entries that install adds to a permission profile for another harness's CAT folders.
 */
final class OtherHarnessEntries
{
	/**
	 * Quotes a path as a TOML basic string, which JSON's string form also is.
	 */
	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	/**
	 * Prevents instantiation.
	 */
	private OtherHarnessEntries()
	{
	}

	/**
	 * Returns the folders whose writes install denies, in the order that it records them.
	 *
	 * @param other the other harness's CAT installation
	 * @return the marketplace folder, the version folders and the data directory
	 */
	static List<String> folders(HarnessInstallation other)
	{
		return List.of(other.marketplaceRoot().toString(), other.versionFolders().toString(),
			other.dataDirectory().toString());
	}

	/**
	 * Returns the entries as the installer's report lists them, in the order that install records them.
	 *
	 * @param other the other harness's CAT installation
	 * @return each {@code "<folder>" = "read"}
	 */
	static List<String> entries(HarnessInstallation other)
	{
		List<String> entries = new ArrayList<>();
		for (String folder : folders(other))
			entries.add(MAPPER.writeValueAsString(folder) + " = \"read\"");
		return List.copyOf(entries);
	}

	/**
	 * Returns the lines that install writes into a profile's filesystem table, in the order that they appear: each
	 * entry goes to the top of the table, so the last one that install adds comes first.
	 *
	 * @param other   the other harness's CAT installation
	 * @param newline the file's line end
	 * @return the lines, each ended by {@code newline}
	 */
	static String lines(HarnessInstallation other, String newline)
	{
		StringBuilder lines = new StringBuilder();
		for (String entry : entries(other).reversed())
			lines.append(entry).append(newline);
		return lines.toString();
	}

	/**
	 * Returns a folder as a path.
	 *
	 * @param other the other harness's CAT installation
	 * @param index 0 for the marketplace folder, 1 for the version folders, 2 for the data directory
	 * @return the folder
	 */
	static Path folder(HarnessInstallation other, int index)
	{
		return Path.of(folders(other).get(index));
	}
}
