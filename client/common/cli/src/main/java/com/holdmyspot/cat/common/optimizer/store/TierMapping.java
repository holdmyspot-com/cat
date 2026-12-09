package com.holdmyspot.cat.common.optimizer.store;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.contract.ProblemTypeCases;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgent;
import com.holdmyspot.cat.common.optimizer.contract.RoleAgentResolution;
import com.holdmyspot.cat.common.optimizer.contract.TierProblemType;
import com.holdmyspot.cat.common.optimizer.contract.TierMappingEntry;
import com.holdmyspot.cat.common.optimizer.contract.TierRun;
import com.holdmyspot.cat.common.optimizer.port.RoleAgents;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The tier mapping of one harness: the tier that each problem type's sessions run at, kept in the user's CAT lock
 * directory, outside every project and in the one place that a sandboxed command may write.
 * <p>
 * The directory holds one subdirectory per role and, in it, one per problem type. A problem type's directory holds
 * {@code cases.json}, the problem type cases that the harnesses share, and one {@code <harness>.json} entry per
 * harness.
 * <p>
 * An entry stays valid until the models or efforts that it was measured with change. A passed entry is invalid when
 * the model or the effort of its tier changed. An entry that found no passing tier is invalid when the model or the
 * effort of any tier that it measured changed, or when the problem type cases changed after the measurement. An entry
 * without stored problem type cases is invalid. An edit of an agent's description or body that leaves its model and
 * effort as they were changes nothing.
 */
public final class TierMapping
{
	private static final String CASES_FILE = "cases.json";
	private static final Pattern HARNESS = Pattern.compile("[a-z0-9-]+");
	private static final String MALFORMED = "is malformed";
	private final JsonMapper json;
	private final FileReplacer replacer;
	private final Path directory;

	/**
	 * Creates a tier mapping.
	 *
	 * @param json     the JSON mapper
	 * @param replacer replaces the files
	 * @param directory the directory that holds the mapping, which need not exist
	 * @throws NullPointerException if any argument is null
	 */
	public TierMapping(JsonMapper json, FileReplacer replacer, Path directory)
	{
		requireThat(json, "json").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		requireThat(directory, "directory").isNotNull();
		this.json = json;
		this.replacer = replacer;
		this.directory = directory;
	}

	/**
	 * Returns the stored entry of a problem type.
	 *
	 * @param problemType    the problem type
	 * @param harness the harness
	 * @return the entry, or empty if none is stored; the entry may be invalid
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if the file cannot be read or does not describe a valid entry
	 */
	public Optional<TierMappingEntry> readEntry(TierProblemType problemType, String harness) throws IOException
	{
		requireThat(problemType, "problemType").isNotNull();
		requireThat(harness, "harness").isNotBlank();
		if (!HARNESS.matcher(harness).matches())
			throw new IllegalArgumentException("harness: must be lower-case letters, digits and hyphens, but was " + harness);
		Path file = entryFile(problemType, harness);
		if (!Files.isRegularFile(file))
			return Optional.empty();
		TierMappingEntry entry = JsonFiles.read(json, file, TierMappingJson::readEntry, MALFORMED);
		if (entry.problemType() != problemType || !entry.harness().equals(harness))
			throw new IOException("The file " + file + " " + MALFORMED + ": it holds the entry of " + entry.problemType().
				label() +
				" for " + entry.harness());
		return Optional.of(entry);
	}

	/**
	 * Returns every entry that is stored for a harness, valid or not.
	 *
	 * @param harness the harness
	 * @return the entries, in the order of {@link TierProblemType}'s declaration; empty if none is stored
	 * @throws NullPointerException if {@code harness} is null
	 * @throws IOException          if a file cannot be read or does not describe a valid entry
	 */
	public List<TierMappingEntry> readEntries(String harness) throws IOException
	{
		requireThat(harness, "harness").isNotBlank();
		List<TierMappingEntry> entries = new ArrayList<>();
		for (TierProblemType problemType : TierProblemType.values())
			readEntry(problemType, harness).ifPresent(entries::add);
		return entries;
	}

	/**
	 * Returns the stored problem type cases of a problem type.
	 *
	 * @param problemType the problem type
	 * @return the cases, or empty if none are stored
	 * @throws NullPointerException if {@code problemType} is null
	 * @throws IOException          if the file cannot be read or does not describe valid problem type cases
	 */
	public Optional<ProblemTypeCases> readCases(TierProblemType problemType) throws IOException
	{
		requireThat(problemType, "problemType").isNotNull();
		Path file = casesFile(problemType);
		if (!Files.isRegularFile(file))
			return Optional.empty();
		ProblemTypeCases cases = JsonFiles.read(json, file, TierMappingJson::readCases, MALFORMED);
		if (cases.problemType() != problemType)
			throw new IOException("The file " + file + " " + MALFORMED + ": it holds the cases of " + cases.problemType().
				label());
		return Optional.of(cases);
	}

	/**
	 * Returns the stored entry of a problem type if it is still valid.
	 *
	 * @param problemType    the problem type
	 * @param harness the harness
	 * @param agents  resolves the model and effort that each tier gives the problem type's role now
	 * @return the entry, or empty if none is stored or the stored one is invalid
	 * @throws NullPointerException if any argument is null
	 * @throws IOException          if a file cannot be read or does not describe a valid value, or a tier's agent
	 *                              cannot be resolved
	 */
	public Optional<TierMappingEntry> validEntry(TierProblemType problemType, String harness,
		RoleAgents agents) throws IOException
	{
		requireThat(agents, "agents").isNotNull();
		Optional<TierMappingEntry> entry = readEntry(problemType, harness);
		if (entry.isEmpty())
			return entry;
		Optional<ProblemTypeCases> cases = readCases(problemType);
		if (cases.isEmpty())
			return Optional.empty();
		TierMappingEntry stored = entry.get();
		List<TierRun> checked;
		if (stored.passed())
			checked = List.of(stored.measurement().lastRound().getLast());
		else
		{
			if (!stored.measurement().casesDigest().equals(cases.get().digest()))
				return Optional.empty();
			checked = stored.measurement().lastRound();
		}
		for (TierRun run : checked)
		{
			RoleAgentResolution now = agents.resolve(stored.role(), run.tier());
			if (!now.model().equals(run.model()) || !now.effort().equals(run.effort()))
				return Optional.empty();
		}
		return entry;
	}

	/**
	 * Stores the problem type cases of a problem type, replacing the stored ones.
	 *
	 * @param cases the cases
	 * @throws NullPointerException if {@code cases} is null
	 * @throws IOException          if the file cannot be written
	 */
	public void writeCases(ProblemTypeCases cases) throws IOException
	{
		requireThat(cases, "cases").isNotNull();
		write(casesFile(cases.problemType()), TierMappingJson.writeCases(json, cases));
	}

	/**
	 * Stores an entry, replacing the stored one.
	 *
	 * @param entry the entry
	 * @throws NullPointerException if {@code entry} is null
	 * @throws IOException          if the file cannot be written
	 */
	public void writeEntry(TierMappingEntry entry) throws IOException
	{
		requireThat(entry, "entry").isNotNull();
		write(entryFile(entry.problemType(), entry.harness()), TierMappingJson.writeEntry(json, entry));
	}

	/**
	 * Requires that the directory can be written, creating it if it does not exist. A measurement that cannot be stored
	 * spends its sessions for nothing, so the caller checks before it measures.
	 *
	 * @throws IOException if the directory cannot be created or a file cannot be created in it; the message names the
	 *                     directory
	 */
	public void requireWritable() throws IOException
	{
		try
		{
			Files.createDirectories(directory);
			Files.delete(Files.createTempFile(directory, ".writable", ".tmp"));
		}
		catch (IOException e)
		{
			throw new IOException("The tier mapping folder " + directory + " is not writable: " + e, e);
		}
	}

	/**
	 * Deletes the directories of the problem types that no longer exist, with their entries and cases, and leaves the
	 * directories of every other problem type untouched.
	 *
	 * @throws IOException if a directory cannot be listed or deleted
	 */
	public void deleteRemovedProblemTypes() throws IOException
	{
		if (!Files.isDirectory(directory))
			return;
		Set<String> roles = Arrays.stream(RoleAgent.values()).filter(role -> role.defaultTier().isPresent()).
			map(EnumNames::lowerCase).collect(Collectors.toSet());
		for (Path roleDirectory : children(directory))
		{
			String roleName = roleDirectory.getFileName().toString();
			if (!roles.contains(roleName))
			{
				TemporaryDirectories.deleteRecursively(roleDirectory);
				continue;
			}
			Set<String> problemTypes = TierProblemType.of(EnumNames.parse(roleName, RoleAgent.class)).stream().
				map(TierProblemType::label).
				collect(Collectors.toSet());
			for (Path problemTypeDirectory : children(roleDirectory))
			{
				if (!problemTypes.contains(problemTypeDirectory.getFileName().toString()))
					TemporaryDirectories.deleteRecursively(problemTypeDirectory);
			}
		}
	}

	/**
	 * Lists the subdirectories of a directory.
	 *
	 * @param parent the directory
	 * @return the subdirectories
	 * @throws IOException if the directory cannot be listed
	 */
	private static List<Path> children(Path parent) throws IOException
	{
		try (Stream<Path> stream = Files.list(parent))
		{
			return stream.filter(Files::isDirectory).toList();
		}
	}

	/**
	 * Atomically replaces a file with a document, creating its directory.
	 *
	 * @param file     the file
	 * @param document the document
	 * @throws IOException if the file cannot be written
	 */
	private void write(Path file, JsonNode document) throws IOException
	{
		AtomicFiles.createDirectories(replacer, file.getParent());
		Consumer<WriteStep> none = step ->
		{
		};
		JsonFiles.replace(json, replacer, file, document, none);
	}

	/**
	 * Returns the directory of a problem type.
	 *
	 * @param problemType the problem type
	 * @return the directory
	 */
	private Path problemTypeDirectory(TierProblemType problemType)
	{
		return directory.resolve(EnumNames.lowerCase(problemType.role())).resolve(problemType.label());
	}

	/**
	 * Returns the file of a problem type's cases.
	 *
	 * @param problemType the problem type
	 * @return the file
	 */
	private Path casesFile(TierProblemType problemType)
	{
		return problemTypeDirectory(problemType).resolve(CASES_FILE);
	}

	/**
	 * Returns the file of a problem type's entry.
	 *
	 * @param problemType    the problem type
	 * @param harness the harness
	 * @return the file
	 */
	private Path entryFile(TierProblemType problemType, String harness)
	{
		return problemTypeDirectory(problemType).resolve(harness + ".json");
	}
}
