package com.holdmyspot.cat.common.optimizer.store;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.FileReplacer;
import com.holdmyspot.cat.common.SessionDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.AuditLog;
import com.holdmyspot.cat.common.optimizer.campaign.Campaign;
import com.holdmyspot.cat.common.optimizer.campaign.Header;
import com.holdmyspot.cat.common.optimizer.campaign.SessionUsageRecord;
import com.holdmyspot.cat.common.optimizer.campaign.TrialKey;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import com.holdmyspot.cat.common.optimizer.execution.CampaignLock;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCache;
import com.holdmyspot.cat.common.optimizer.execution.TunedAssertionCacheFiles;
import com.holdmyspot.cat.common.optimizer.execution.VerdictKey;
import com.holdmyspot.cat.common.optimizer.execution.VerdictRecord;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.lint.LintRecord;
import com.holdmyspot.cat.common.optimizer.lint.LintRecordFile;
import com.holdmyspot.cat.common.optimizer.lint.LintState;

import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.stream.Stream;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Stores campaigns in one directory, one campaign per subdirectory {@code <campaign-id>/}: in production, the
 * {@link SessionDirectory#campaigns() campaigns directory} of the session that started them. Another session's
 * store is read only. The campaign's {@code held_out} directory holds every file with held-out
 * content: the snapshot in {@code campaign.json}, the proposal in {@code proposal.json}, and one record per logical
 * trial in {@code trials/<sha256 of the trial key>.json}. Assertion checks live in
 * {@code assertion_checks/<check key>.json}. A trial's latest launch and observer progress are in
 * {@code trials/<sha256 of the trial key>.recovery.json}. The delivery journal is {@code delivery.json} in the campaign
 * directory. The session usage records are the files {@code session_usage/<sequence>.json}, one for each append. The
 * {@code held_out} and {@code trials} directories exist from the first snapshot write.
 * <p>
 * The file {@code removal} in a campaign directory records that the removal of the campaign's files started. The
 * campaign directory is deleted by renaming it to {@code .deleting-<campaign-id>} and deleting that directory, so an
 * interrupted deletion never leaves a partial campaign; a directory whose name starts with a dot is not a campaign.
 * <p>
 * A store that knows the root of the project that it belongs to reads every campaign in that project, wherever the
 * campaign was recorded: the header's root is that project root, and the target and every other path that the
 * campaign recorded inside its project lie below it. A copy of a project therefore reads and writes only its own
 * files. A store that does not know its project root reads each campaign in the project root that the campaign
 * recorded.
 * <p>
 * A snapshot stored directly in the campaign directory belongs to an older format and is refused with a message that
 * asks the user to start a new campaign.
 * <p>
 * Every file is replaced atomically: the content is written to a temporary file next to the target, forced to the
 * storage device, renamed over the target, and the directory is forced. A crash leaves either the old or the new
 * content. Readers never read the temporary files, and the next write of the same target replaces a leftover one.
 * <p>
 * Only the holder of a campaign's {@link CampaignLock} may write the campaign's snapshot, trial records, trial
 * recovery state or delivery journal. While that holds, a reader in any process sees each of these files with its
 * previous or new content, never part of it.
 */
public final class FileCampaignStore extends AbstractCampaignStore
{
	/**
	 * The name of the file in a campaign's {@code held_out} directory that holds the proposal.
	 */
	public static final String PROPOSAL = "proposal.json";
	private static final String HELD_OUT = "held_out";
	private static final String SNAPSHOT = "campaign.json";
	private static final String TRIALS = "trials";
	private static final String VERDICTS = "verdicts";
	private static final String ASSERTION_CHECKS = "assertion_checks";
	private static final String LINT_RECORDS = "lint";
	private static final String LINT_STATE = "lint_state.json";
	private static final String AUDIT_LOG = "audits.json";
	private static final String SESSION_USAGE = "session_usage";
	private static final String JOURNAL = "delivery.json";
	private static final String RECORD_SUFFIX = ".json";
	private static final String RECOVERY_SUFFIX = ".recovery.json";
	private static final String MALFORMED = "is malformed";
	private static final String REMOVAL = "removal";
	private static final String LOCK = "driver.lock";
	private static final String DELETING_PREFIX = ".deleting-";
	private final Path campaigns;
	private final Path project;
	private final JsonMapper json;
	private final FileReplacer replacer;
	private final CampaignJson codec;
	private final DeliveryJournalJson journalCodec;
	private final Consumer<WriteStep> afterStep;
	/**
	 * The project root that each campaign's snapshot recorded when this store first read it, by campaign. Trial
	 * records of older formats hold absolute paths below that root.
	 */
	private final Map<String, Path> recordedRoots = new ConcurrentHashMap<>();
	/**
	 * The sequence number of the next session usage record of each campaign that this store wrote to. Only the holder
	 * of the campaign's lock writes, so the files that the store found when it first wrote are the only other ones.
	 */
	private final Map<String, AtomicLong> nextUsageSequence = new ConcurrentHashMap<>();

	/**
	 * Creates a store that reads each campaign in the project root that the campaign recorded.
	 *
	 * @param campaigns the directory that holds the campaigns
	 * @param json the JSON mapper
	 * @param replacer replaces the store's files
	 * @throws NullPointerException if any argument is null
	 */
	public FileCampaignStore(Path campaigns, JsonMapper json, FileReplacer replacer)
	{
		this(campaigns, json, replacer, _ ->
		{
		});
	}

	/**
	 * Creates a store of a project's campaigns, which reads every campaign in that project.
	 *
	 * @param campaigns the directory that holds the campaigns
	 * @param project the canonical root of the project that holds {@code campaigns}
	 * @param json the JSON mapper
	 * @param replacer replaces the store's files
	 * @throws NullPointerException if any argument is null
	 */
	public FileCampaignStore(Path campaigns, Path project, JsonMapper json, FileReplacer replacer)
	{
		this(campaigns, requireProject(project), json, replacer, _ ->
		{
		});
	}

	/**
	 * Creates a store that reports each completed write step.
	 *
	 * @param campaigns the directory that holds the campaigns
	 * @param json the JSON mapper
	 * @param replacer replaces the store's files
	 * @param afterStep receives each step after it completes; an exception that it throws stops the write at that
	 *   point, as a crash would
	 * @throws NullPointerException if any argument is null
	 */
	public FileCampaignStore(Path campaigns, JsonMapper json, FileReplacer replacer, Consumer<WriteStep> afterStep)
	{
		this(campaigns, null, json, replacer, afterStep);
	}

	/**
	 * Creates a store.
	 *
	 * @param campaigns the directory that holds the campaigns
	 * @param project the canonical root of the project that holds {@code campaigns}, or {@code null} to read each
	 *   campaign in the project root that it recorded
	 * @param json the JSON mapper
	 * @param replacer replaces the store's files
	 * @param afterStep receives each step after it completes
	 * @throws NullPointerException if any argument other than {@code project} is null
	 */
	private FileCampaignStore(Path campaigns, Path project, JsonMapper json, FileReplacer replacer,
		Consumer<WriteStep> afterStep)
	{
		requireThat(campaigns, "campaigns").isNotNull();
		requireThat(json, "json").isNotNull();
		requireThat(replacer, "replacer").isNotNull();
		requireThat(afterStep, "afterStep").isNotNull();
		this.campaigns = campaigns;
		this.project = project;
		this.json = json;
		this.replacer = replacer;
		this.codec = new CampaignJson(json);
		this.journalCodec = new DeliveryJournalJson(json);
		this.afterStep = afterStep;
	}

	/**
	 * Requires a project root.
	 *
	 * @param project the project root
	 * @return {@code project}
	 * @throws NullPointerException if {@code project} is null
	 */
	private static Path requireProject(Path project)
	{
		requireThat(project, "project").isNotNull();
		return project;
	}

	/**
	 * Returns the directory that holds a campaign's files.
	 *
	 * @param campaigns the directory that holds the campaigns
	 * @param campaignId the campaign's identifier
	 * @return the campaign directory below {@code campaigns}
	 * @throws NullPointerException if any argument is null
	 */
	public static Path directory(Path campaigns, String campaignId)
	{
		requireThat(campaigns, "campaigns").isNotNull();
		requireThat(campaignId, "campaignId").isNotNull();
		return campaigns.resolve(campaignId);
	}

	/**
	 * Returns the file whose lock gives one process at a time the right to write a campaign.
	 *
	 * @param campaigns the directory that holds the campaigns
	 * @param campaignId the campaign's identifier
	 * @return the lock file in the campaign directory
	 * @throws NullPointerException if any argument is null
	 */
	public static Path lockFile(Path campaigns, String campaignId)
	{
		return directory(campaigns, campaignId).resolve(LOCK);
	}

	/**
	 * Returns the directory that holds a campaign's held-out content: its snapshot, proposal and trial records.
	 *
	 * @param campaigns the directory that holds the campaigns
	 * @param campaignId the campaign's identifier
	 * @return the campaign's {@code held_out} directory
	 * @throws NullPointerException if any argument is null
	 */
	public static Path heldOutDirectory(Path campaigns, String campaignId)
	{
		return heldOutDirectory(directory(campaigns, campaignId));
	}

	/**
	 * Returns the directory that holds a campaign's held-out content.
	 *
	 * @param campaignDirectory the directory that holds the campaign's files
	 * @return the campaign's {@code held_out} directory
	 * @throws NullPointerException if {@code campaignDirectory} is null
	 */
	public static Path heldOutDirectory(Path campaignDirectory)
	{
		requireThat(campaignDirectory, "campaignDirectory").isNotNull();
		return campaignDirectory.resolve(HELD_OUT);
	}

	/**
	 * Returns the {@code held_out} directories of the campaigns in a directory. Nested sessions of the development part
	 * must not read them.
	 *
	 * @param campaigns the directory that holds the campaigns
	 * @return the real paths of those that exist, in no particular order; empty if the directory holds no campaigns or
	 *   does not exist
	 * @throws NullPointerException if {@code campaigns} is null
	 * @throws IOException if the campaigns directory cannot be listed
	 */
	public static List<Path> heldOutDirectories(Path campaigns) throws IOException
	{
		requireThat(campaigns, "campaigns").isNotNull();
		List<Path> paths = new ArrayList<>();
		for (Path directory : campaignDirectories(campaigns))
		{
			Path heldOut = directory.resolve(HELD_OUT);
			if (Files.isDirectory(heldOut))
				paths.add(heldOut.toRealPath());
		}
		return paths;
	}

	/**
	 * Records that the removal of a campaign's files started, so that a later process can complete an interrupted
	 * removal. Recording it again does nothing.
	 *
	 * @param campaigns the directory that holds the campaigns
	 * @param campaignId the campaign's identifier
	 * @param replacer writes the record
	 * @throws NullPointerException if any argument is null
	 * @throws IOException if the campaign directory does not exist or the record cannot be written
	 */
	public static void recordRemoval(Path campaigns, String campaignId, FileReplacer replacer) throws IOException
	{
		Path file = directory(campaigns, campaignId).resolve(REMOVAL);
		if (Files.exists(file, LinkOption.NOFOLLOW_LINKS))
			return;
		AtomicFiles.replace(replacer, file, new byte[0], _ ->
		{
		});
	}

	/**
	 * Returns the campaigns in a directory whose removal started.
	 *
	 * @param campaigns the directory that holds the campaigns
	 * @return the campaigns' identifiers, in name order
	 * @throws NullPointerException if {@code campaigns} is null
	 * @throws IOException if the campaigns directory cannot be listed
	 */
	public static List<String> removals(Path campaigns) throws IOException
	{
		requireThat(campaigns, "campaigns").isNotNull();
		List<String> ids = new ArrayList<>();
		for (Path directory : campaignDirectories(campaigns))
		{
			if (isCampaign(directory) && Files.exists(directory.resolve(REMOVAL), LinkOption.NOFOLLOW_LINKS))
				ids.add(directory.getFileName().toString());
		}
		return ids;
	}

	/**
	 * Deletes a campaign's directory and everything below it. Deleting a directory that does not exist does nothing.
	 *
	 * @param campaigns the directory that holds the campaigns
	 * @param campaignId the campaign's identifier
	 * @throws NullPointerException if any argument is null
	 * @throws IOException if the directory cannot be renamed or deleted
	 */
	public static void delete(Path campaigns, String campaignId) throws IOException
	{
		Path directory = directory(campaigns, campaignId);
		Path deleting = campaigns.resolve(DELETING_PREFIX + campaignId);
		// A deletion of the same campaign that was interrupted after its rename holds the name
		TemporaryDirectories.deleteRecursively(deleting);
		if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS))
			Files.move(directory, deleting, StandardCopyOption.ATOMIC_MOVE);
		TemporaryDirectories.deleteRecursively(deleting);
	}

	/**
	 * Completes every campaign directory deletion that was interrupted after its rename.
	 *
	 * @param campaigns the directory that holds the campaigns
	 * @throws NullPointerException if {@code campaigns} is null
	 * @throws IOException if the campaigns directory cannot be listed or a directory cannot be deleted
	 */
	public static void completeDeletions(Path campaigns) throws IOException
	{
		requireThat(campaigns, "campaigns").isNotNull();
		for (Path directory : campaignDirectories(campaigns))
		{
			if (directory.getFileName().toString().startsWith(DELETING_PREFIX))
				TemporaryDirectories.deleteRecursively(directory);
		}
	}

	/**
	 * Indicates whether a directory below the campaigns directory holds a campaign.
	 *
	 * @param directory the directory
	 * @return {@code false} if its name starts with a dot, as a directory that is being deleted does
	 */
	private static boolean isCampaign(Path directory)
	{
		return !directory.getFileName().toString().startsWith(".");
	}

	/**
	 * Returns the directories below a campaigns directory, including those that are being deleted.
	 *
	 * @param campaigns the directory that holds the campaigns
	 * @return the directories in name order; empty if the directory does not exist
	 * @throws IOException if the campaigns directory cannot be listed
	 */
	private static List<Path> campaignDirectories(Path campaigns) throws IOException
	{
		if (Files.notExists(campaigns))
			return List.of();
		try (Stream<Path> entries = Files.list(campaigns))
		{
			return entries.filter(Files::isDirectory).sorted().toList();
		}
	}

	@Override
	public Optional<Campaign> readSnapshot(String campaignId) throws IOException
	{
		Path directory = directory(campaigns, campaignId);
		Path file = directory.resolve(HELD_OUT).resolve(SNAPSHOT);
		if (Files.notExists(file))
		{
			refuseOutsideHeldOut(directory);
			return Optional.empty();
		}
		Campaign campaign = JsonFiles.read(json, file, document ->
		{
			recordedRoots.putIfAbsent(campaignId, CampaignJson.recordedRoot(document));
			return codec.readCampaign(document, project);
		}, MALFORMED);
		requireOwner(file, campaignId, campaign.header());
		return Optional.of(campaign);
	}

	@Override
	public void writeSnapshot(Campaign campaign) throws IOException
	{
		Path heldOut = heldOutDirectory(campaigns, campaign.header().id());
		// Sessions that start before the first trial record is written must already be denied the records' directory.
		AtomicFiles.createDirectories(replacer, heldOut.resolve(TRIALS));
		JsonFiles.replace(json, replacer, heldOut.resolve(SNAPSHOT), codec.writeCampaign(campaign), afterStep);
	}

	@Override
	public Optional<TrialRecord> readRecord(String campaignId, TrialKey key) throws IOException
	{
		Path file = recordFile(campaignId, key);
		if (Files.notExists(file))
			return Optional.empty();
		ProjectPaths paths = recordPaths(campaignId);
		TrialRecord record = JsonFiles.read(json, file, document -> codec.readRecord(document, paths), MALFORMED);
		if (!record.key().equals(key))
		{
			throw new IOException("The trial record " + file + " belongs to a different trial.\n" +
				"Expected: " + key + "\n" +
				"Actual  : " + record.key());
		}
		return Optional.of(record);
	}

	@Override
	public List<TrialRecord> listTrialRecords(String campaignId) throws IOException
	{
		requireCampaignId(campaignId);
		Path directory = heldOutDirectory(campaigns, campaignId).resolve(TRIALS);
		if (Files.notExists(directory))
			return List.of();
		List<Path> files;
		try (Stream<Path> entries = Files.list(directory))
		{
			files = entries.filter(path ->
			{
				String name = path.getFileName().toString();
				return name.endsWith(RECORD_SUFFIX) && !name.endsWith(RECOVERY_SUFFIX);
			}).sorted().toList();
		}
		if (files.isEmpty())
			return List.of();

		ProjectPaths paths = recordPaths(campaignId);
		List<TrialRecord> records = new ArrayList<>();
		for (Path file : files)
		{
			TrialRecord record = JsonFiles.read(json, file, document -> codec.readRecord(document, paths), MALFORMED);
			if (!file.equals(recordFile(campaignId, record.key())))
			{
				throw new IOException("The trial record " + file + " belongs to a different trial. It records " +
					record.key());
			}
			records.add(record);
		}
		return List.copyOf(records);
	}

	@Override
	public void writeRecord(String campaignId, TrialRecord record) throws IOException
	{
		Path file = recordFile(campaignId, record.key());
		AtomicFiles.createDirectories(replacer, file.getParent());
		JsonFiles.replace(json, replacer, file, codec.writeRecord(record, project), afterStep);
	}

	@Override
	public Optional<TrialRecovery> readTrialRecovery(String campaignId, TrialKey key, int attemptOrdinal)
		throws IOException
	{
		requireCampaignId(campaignId);
		requireThat(attemptOrdinal, "attemptOrdinal").isPositive();
		Path file = trialFile(campaignId, key, RECOVERY_SUFFIX);
		if (Files.notExists(file))
			return Optional.empty();
		TrialRecovery recovery = readTrialRecoveryFile(campaignId, file, key);
		if (recovery.attemptOrdinal() == attemptOrdinal)
			return Optional.of(recovery);
		return Optional.empty();
	}

	@Override
	public void writeTrialRecovery(String campaignId, TrialRecovery recovery) throws IOException
	{
		requireCampaignId(campaignId);
		Path file = trialFile(campaignId, recovery.key(), RECOVERY_SUFFIX);
		TrialRecovery previous = null;
		if (!Files.notExists(file))
		{
			previous = readTrialRecoveryFile(campaignId, file, recovery.key());
			if (previous.equals(recovery))
				return;
		}
		TrialRecovery.requireSuccessor(previous, recovery);
		AtomicFiles.createDirectories(replacer, file.getParent());
		JsonFiles.replace(json, replacer, file, codec.writeTrialRecovery(recovery), afterStep);
	}

	@Override
	public List<TrialRecovery> listTrialRecoveries(String campaignId) throws IOException
	{
		requireCampaignId(campaignId);
		Path directory = heldOutDirectory(campaigns, campaignId).resolve(TRIALS);
		if (Files.notExists(directory))
			return List.of();
		List<TrialRecovery> recoveries = new ArrayList<>();
		try (Stream<Path> entries = Files.list(directory))
		{
			List<Path> files = entries.filter(path -> path.getFileName().toString().endsWith(RECOVERY_SUFFIX)).
				sorted().toList();
			for (Path file : files)
				recoveries.add(readTrialRecoveryFile(campaignId, file, null));
		}
		return List.copyOf(recoveries);
	}

	@Override
	public Optional<VerdictRecord> readVerdict(String campaignId, VerdictKey key) throws IOException
	{
		requireCampaignId(campaignId);
		requireThat(key, "key").isNotNull();
		Path file = verdictFile(campaignId, key);
		if (Files.notExists(file))
			return Optional.empty();
		return Optional.of(JsonFiles.read(json, file, VerdictRecordJson::read, MALFORMED));
	}

	@Override
	public VerdictRecord writeVerdict(String campaignId, VerdictKey key, VerdictRecord verdict) throws IOException
	{
		requireCampaignId(campaignId);
		requireThat(key, "key").isNotNull();
		requireThat(verdict, "verdict").isNotNull();
		Optional<VerdictRecord> stored = readVerdict(campaignId, key);
		if (stored.isPresent())
			return stored.get();
		Path file = verdictFile(campaignId, key);
		AtomicFiles.createDirectories(replacer, file.getParent());
		if (AtomicFiles.createOnce(replacer, file, JsonFiles.write(json, VerdictRecordJson.write(json, verdict)),
			afterStep))
			return verdict;
		return readVerdict(campaignId, key).orElseThrow(() -> new IOException("The verdict " + file +
			" was created by another writer but cannot be found"));
	}

	@Override
	public Optional<ObjectNode> readAssertionCheck(String campaignId, Sha256 key) throws IOException
	{
		requireCampaignId(campaignId);
		requireThat(key, "key").isNotNull();
		Path file = assertionCheckFile(campaignId, key);
		if (Files.notExists(file))
			return Optional.empty();
		return Optional.of(JsonFiles.read(json, file, document ->
		{
			JsonFields.requireObject(document, "$");
			return (ObjectNode) document;
		}, MALFORMED));
	}

	@Override
	public ObjectNode writeAssertionCheck(String campaignId, Sha256 key, ObjectNode record) throws IOException
	{
		requireThat(record, "record").isNotNull();
		ObjectNode stored = readAssertionCheck(campaignId, key).orElse(null);
		if (stored != null)
			return stored;

		Path file = assertionCheckFile(campaignId, key);
		ObjectNode snapshot = record.deepCopy();
		AtomicFiles.createDirectories(replacer, file.getParent());
		if (AtomicFiles.createOnce(replacer, file, JsonFiles.write(json, snapshot), afterStep))
			return snapshot;
		return readAssertionCheck(campaignId, key).orElseThrow(() -> new IOException("The assertion check " + file +
			" was created by another writer but cannot be found"));
	}

	@Override
	public Optional<LintRecord> readLintRecord(String campaignId, String testId) throws IOException
	{
		requireCampaignId(campaignId);
		requireTestId(testId);
		Path file = lintRecordFile(campaignId, testId);
		if (Files.notExists(file))
			return Optional.empty();
		try
		{
			return Optional.of(LintRecordFile.read(json, Files.readAllBytes(file), file.toString()));
		}
		catch (ScenarioFormatException e)
		{
			throw new IOException("The lint record " + file + " " + MALFORMED + ": " + e.getMessage(), e);
		}
	}

	@Override
	public void writeLintRecord(String campaignId, String testId, LintRecord record) throws IOException
	{
		requireCampaignId(campaignId);
		requireTestId(testId);
		requireThat(record, "record").isNotNull();
		Path file = lintRecordFile(campaignId, testId);
		StringWriter content = new StringWriter();
		LintRecordFile.write(json, record, content);
		AtomicFiles.createDirectories(replacer, file.getParent());
		AtomicFiles.replace(replacer, file, content.toString().getBytes(UTF_8), afterStep);
	}

	@Override
	public Map<String, TunedAssertionCache> readTunedAssertionCaches(String campaignId, String testId)
		throws IOException
	{
		requireCampaignId(campaignId);
		requireTestId(testId);
		Path tests = tunedCachesDirectory(campaignId, testId);
		Map<String, TunedAssertionCache> caches = new TreeMap<>();
		if (Files.notExists(tests))
			return caches;
		List<Path> folders;
		try (Stream<Path> listing = Files.list(tests))
		{
			folders = listing.filter(Files::isDirectory).toList();
		}
		for (Path folder : folders)
		{
			String assertionId = folder.getFileName().toString();
			Map<String, byte[]> files = new HashMap<>();
			try (Stream<Path> walk = Files.walk(folder))
			{
				for (Path file : walk.filter(Files::isRegularFile).toList())
				{
					files.put(folder.relativize(file).toString().replace('\\', '/'), Files.readAllBytes(file));
				}
			}
			try
			{
				TunedAssertionCacheFiles.readStored(json, assertionId, files).cache().
					ifPresent(cache -> caches.put(assertionId, cache));
			}
			catch (ScenarioFormatException e)
			{
				throw new IOException("The tuned-assertion cache " + folder + " " + MALFORMED + ": " + e.getMessage(),
					e);
			}
		}
		return caches;
	}

	@Override
	public void writeTunedAssertionCache(String campaignId, String testId, TunedAssertionCache cache)
		throws IOException
	{
		requireCampaignId(campaignId);
		requireTestId(testId);
		requireThat(cache, "cache").isNotNull();
		requireTestId(cache.assertionId());
		Path folder = tunedCachesDirectory(campaignId, testId).resolve(cache.assertionId());
		Map<String, byte[]> files = TunedAssertionCacheFiles.write(json, cache);
		Set<Path> written = new HashSet<>();
		for (Map.Entry<String, byte[]> file : files.entrySet())
		{
			Path target = folder.resolve(file.getKey());
			AtomicFiles.createDirectories(replacer, target.getParent());
			AtomicFiles.replace(replacer, target, file.getValue(), afterStep);
			written.add(target);
		}
		List<Path> stale;
		try (Stream<Path> walk = Files.walk(folder))
		{
			stale = walk.filter(Files::isRegularFile).filter(file -> !written.contains(file)).toList();
		}
		for (Path file : stale)
			Files.delete(file);
	}

	@Override
	public Optional<LintState> readLintState(String campaignId) throws IOException
	{
		requireCampaignId(campaignId);
		Path file = heldOutDirectory(campaigns, campaignId).resolve(LINT_STATE);
		if (Files.notExists(file))
			return Optional.empty();
		return Optional.of(JsonFiles.read(json, file, LintStateJson::read, MALFORMED));
	}

	@Override
	public void writeLintState(String campaignId, LintState state) throws IOException
	{
		requireCampaignId(campaignId);
		requireThat(state, "state").isNotNull();
		Path file = heldOutDirectory(campaigns, campaignId).resolve(LINT_STATE);
		AtomicFiles.createDirectories(replacer, file.getParent());
		JsonFiles.replace(json, replacer, file, LintStateJson.write(json, state), afterStep);
	}

	@Override
	public AuditLog readAuditLog(String campaignId) throws IOException
	{
		requireCampaignId(campaignId);
		Path file = heldOutDirectory(campaigns, campaignId).resolve(AUDIT_LOG);
		if (Files.notExists(file))
			return AuditLog.NONE;
		return JsonFiles.read(json, file, AuditLogJson::read, MALFORMED);
	}

	@Override
	public void writeAuditLog(String campaignId, AuditLog log) throws IOException
	{
		requireCampaignId(campaignId);
		requireThat(log, "log").isNotNull();
		Path file = heldOutDirectory(campaigns, campaignId).resolve(AUDIT_LOG);
		AtomicFiles.createDirectories(replacer, file.getParent());
		JsonFiles.replace(json, replacer, file, AuditLogJson.write(json, log), afterStep);
	}

	@Override
	public void appendSessionUsage(String campaignId, SessionUsageRecord record) throws IOException
	{
		requireCampaignId(campaignId);
		requireThat(record, "record").isNotNull();
		Path directory = directory(campaigns, campaignId).resolve(SESSION_USAGE);
		AtomicFiles.createDirectories(replacer, directory);
		AtomicLong next = nextUsageSequence.get(campaignId);
		if (next == null)
		{
			next = new AtomicLong(listSessionUsage(directory).size());
			AtomicLong existing = nextUsageSequence.putIfAbsent(campaignId, next);
			if (existing != null)
				next = existing;
		}
		Path file = directory.resolve(String.format(Locale.ROOT, "%010d%s", next.getAndIncrement(), RECORD_SUFFIX));
		if (!AtomicFiles.createOnce(replacer, file, JsonFiles.write(json, SessionUsageRecordJson.write(json, record)),
			afterStep))
			throw new IOException("The session usage record " + file + " already exists");
	}

	@Override
	public List<SessionUsageRecord> readSessionUsage(String campaignId) throws IOException
	{
		requireCampaignId(campaignId);
		Path directory = directory(campaigns, campaignId).resolve(SESSION_USAGE);
		List<SessionUsageRecord> records = new ArrayList<>();
		for (Path file : listSessionUsage(directory))
			records.add(JsonFiles.read(json, file, SessionUsageRecordJson::read, MALFORMED));
		return List.copyOf(records);
	}

	/**
	 * Lists the files of a campaign's session usage records.
	 *
	 * @param directory the campaign's session usage directory
	 * @return the files in the order in which their records were appended, or none if the directory does not exist
	 * @throws IOException if the directory cannot be listed
	 */
	private static List<Path> listSessionUsage(Path directory) throws IOException
	{
		if (Files.notExists(directory))
			return List.of();
		try (Stream<Path> entries = Files.list(directory))
		{
			return entries.filter(path -> path.getFileName().toString().endsWith(RECORD_SUFFIX)).sorted().toList();
		}
	}

	/**
	 * Returns the directory that holds the tuned-assertion caches of a prompt test, one folder for each assertion.
	 *
	 * @param campaignId the campaign's identifier
	 * @param testId     the prompt test's identifier
	 * @return the directory
	 */
	private Path tunedCachesDirectory(String campaignId, String testId)
	{
		return heldOutDirectory(campaigns, campaignId).resolve(TunedAssertionCacheFiles.FOLDER).resolve(testId);
	}

	/**
	 * Returns the file that holds the lint record of a prompt test.
	 *
	 * @param campaignId the campaign's identifier
	 * @param testId     the prompt test's identifier
	 * @return the file
	 */
	private Path lintRecordFile(String campaignId, String testId)
	{
		return heldOutDirectory(campaigns, campaignId).resolve(LINT_RECORDS).resolve(testId + RECORD_SUFFIX);
	}

	/**
	 * Returns the file that holds the verdict stored under a key.
	 *
	 * @param campaignId the campaign's identifier
	 * @param key the key
	 * @return the file
	 */
	private Path verdictFile(String campaignId, VerdictKey key)
	{
		return heldOutDirectory(campaigns, campaignId).resolve(VERDICTS).resolve(key.digest().hex() + RECORD_SUFFIX);
	}

	/**
	 * Returns the file that holds the assertion check stored under a key.
	 *
	 * @param campaignId the campaign's identifier
	 * @param key        the digest identifying the assertion check
	 * @return the file
	 */
	private Path assertionCheckFile(String campaignId, Sha256 key)
	{
		return heldOutDirectory(campaigns, campaignId).resolve(ASSERTION_CHECKS).resolve(key.hex() + RECORD_SUFFIX);
	}

	@Override
	public List<Header> listHeaders() throws IOException
	{
		List<Header> headers = new ArrayList<>();
		for (Path directory : campaignDirectories(campaigns))
		{
			if (!isCampaign(directory))
				continue;
			Path file = directory.resolve(HELD_OUT).resolve(SNAPSHOT);
			if (Files.notExists(file))
			{
				refuseOutsideHeldOut(directory);
				continue;
			}
			Header header = JsonFiles.read(json, file, document -> codec.readSnapshotHeader(document, project),
				MALFORMED);
			requireOwner(file, directory.getFileName().toString(), header);
			headers.add(header);
		}
		return headers;
	}

	@Override
	public Optional<DeliveryJournal> readJournal(String campaignId) throws IOException
	{
		Path file = directory(campaigns, campaignId).resolve(JOURNAL);
		if (Files.notExists(file))
			return Optional.empty();
		return Optional.of(JsonFiles.read(json, file, journalCodec::read, MALFORMED));
	}

	@Override
	public void replaceJournal(String campaignId, DeliveryJournal journal) throws IOException
	{
		Path directory = directory(campaigns, campaignId);
		AtomicFiles.createDirectories(replacer, directory);
		JsonFiles.replace(json, replacer, directory.resolve(JOURNAL), journalCodec.write(journal), afterStep);
	}

	/**
	 * Returns the conversion of the paths of a campaign's trial records.
	 *
	 * @param campaignId the campaign's identifier
	 * @return the conversion, which reads the records in this store's project, and moves an older record's absolute
	 *   paths from the project root that the campaign's snapshot recorded when this store first read it
	 * @throws IOException if the snapshot cannot be read
	 */
	private ProjectPaths recordPaths(String campaignId) throws IOException
	{
		if (project == null)
			return new ProjectPaths(null, null);
		Path recorded = recordedRoots.get(campaignId);
		if (recorded == null)
		{
			Path file = heldOutDirectory(campaigns, campaignId).resolve(SNAPSHOT);
			if (Files.exists(file))
			{
				Path read = JsonFiles.read(json, file, CampaignJson::recordedRoot, MALFORMED);
				recorded = Objects.requireNonNullElse(recordedRoots.putIfAbsent(campaignId, read), read);
			}
		}
		return new ProjectPaths(recorded, project);
	}

	/**
	 * Returns the file that holds a trial's record.
	 *
	 * @param campaignId the campaign's identifier
	 * @param key the trial's key
	 * @return the file
	 */
	private Path recordFile(String campaignId, TrialKey key)
	{
		return trialFile(campaignId, key, RECORD_SUFFIX);
	}

	/**
	 * Returns the path for the given kind of file belonging to the trial.
	 *
	 * @param campaignId the campaign's identifier
	 * @param key the trial's key
	 * @param suffix the file name ending that identifies the kind
	 * @return the path
	 */
	private Path trialFile(String campaignId, TrialKey key, String suffix)
	{
		String keyText = key.purpose().name() + "\n" + key.series() + "\n" + key.snapshot().hex() + "\n" +
			key.cell() + "\n" + key.sequence();
		return heldOutDirectory(campaigns, campaignId).resolve(TRIALS).resolve(Sha256.of(keyText.getBytes(UTF_8)).hex() +
			suffix);
	}

	/**
	 * Reads recovery state and verifies that the file belongs to the trial it names.
	 *
	 * @param campaignId the campaign's identifier
	 * @param file the recovery file
	 * @param key the requested key, or null when enumerating recovery records by file name
	 * @return the recovery state
	 * @throws IOException if the file is unreadable, is malformed, or belongs to a different trial
	 */
	private TrialRecovery readTrialRecoveryFile(String campaignId, Path file, TrialKey key) throws IOException
	{
		TrialRecovery recovery = JsonFiles.read(json, file, CampaignJson::readTrialRecovery, MALFORMED);
		if (key != null && key.equals(recovery.key()) ||
			key == null && file.equals(trialFile(campaignId, recovery.key(), RECOVERY_SUFFIX)))
		{
			return recovery;
		}
		throw new IOException("The trial recovery file " + file + " belongs to a different trial. It records " +
			recovery.key());
	}

	/**
	 * Refuses a campaign whose snapshot is stored directly in its campaign directory, as older formats stored it.
	 *
	 * @param directory the campaign directory
	 * @throws IOException if the directory holds a snapshot
	 */
	private void refuseOutsideHeldOut(Path directory) throws IOException
	{
		Path file = directory.resolve(SNAPSHOT);
		if (Files.notExists(file))
			return;
		// Reading the header refuses the snapshot's format with the message that names its version
		JsonFiles.read(json, file, document -> codec.readSnapshotHeader(document, project), MALFORMED);
		throw new IOException("The snapshot " + file + " is stored outside the campaign's " + HELD_OUT + " directory, " +
			"as older versions of CAT stored it. Start a new campaign.");
	}

	/**
	 * Checks that a snapshot belongs to the campaign whose directory holds it.
	 *
	 * @param file the snapshot
	 * @param campaignId the identifier that the directory names
	 * @param header the snapshot's header
	 * @throws IOException if the snapshot belongs to a different campaign
	 */
	private static void requireOwner(Path file, String campaignId, Header header) throws IOException
	{
		if (!header.id().equals(campaignId))
		{
			throw new IOException("The snapshot " + file + " belongs to campaign " + header.id() + ", not " +
				campaignId);
		}
	}
}
