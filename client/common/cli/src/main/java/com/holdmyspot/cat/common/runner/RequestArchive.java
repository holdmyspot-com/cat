package com.holdmyspot.cat.common.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.PortableFiles;
import com.holdmyspot.cat.common.StubDirectory;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The archive in which a sandboxed session sends a session request: its manifest format, which the nested session's
 * runner and the session's request server share, and the operations that pack a request inside the sender's sandbox and
 * copy, extract and read it on the receiver's side. A request that a nested session's runner serves may choose fewer
 * fields than one that a request server serves, and the nested session's runner refuses by name each field that only
 * the server reads.
 * <p>
 * A sender packs only what its sandbox lets it read, leaving out the placeholders of files that it may not read: the
 * null device and the empty files that a sandbox leaves on the host (see {@link SandboxPlaceholders}). It follows no
 * link: a symbolic link in the project travels as a link, to its target's relative path where the target stays inside
 * the project and to the absolute real path of its target where the target lies outside it, and no file outside the
 * project travels. A receiver has the user's permissions, so it opens only the one archive, copies it without following
 * links, and extracts only plain files, directories and the project's links, within {@link RequestLimits}. It creates
 * the links after every file and directory, and refuses an entry whose path passes through a link and a link of the
 * workspace whose target leaves the workspace or holds {@code ..} after a name that is not an existing directory. A
 * link of the project to a target outside it is not a read the receiver has checked:
 * {@link #unpack(Path, Path, RequestLimits)} returns each such target, and the receiver may extend its session's read
 * access to it only where the sender's own policy lets the sender read it, and holds it read-only. Each of the
 * project's own files keeps its mode.
 * <p>
 * <b>Thread Safety:</b> This class is stateless and thread-safe.
 */
public final class RequestArchive
{
	/**
	 * The harnesses that a request may choose for its child.
	 */
	static final Set<String> HARNESSES = Set.of("claude", "codex");
	static final String EXTENSION = ".tar";
	static final String MANIFEST = "request.json";
	/**
	 * The name of the workspace input, which is both its manifest field and its archive entry. Its symbolic links whose
	 * targets stay inside it, whether or not they exist, travel as links.
	 */
	private static final String WORKSPACE = "workspace";
	/**
	 * The manifest field that names by its real path the folder that a request's {@code project} was packed from.
	 */
	private static final String ORIGINAL_PROJECT = "original_project";
	/**
	 * The manifest field that names by its real path the folder that a request's {@code workspace} was packed from.
	 */
	private static final String ORIGINAL_WORKSPACE = "original_workspace";
	/**
	 * The manifest field that names by its real path the file or folder that each of a request's
	 * {@code read_only_evidence} was packed from, in the same order. The broker withholds from the requested session
	 * what of the evidence a read denial covers where it lies.
	 */
	private static final String ORIGINAL_EVIDENCE = "original_read_only_evidence";
	/**
	 * The manifest field that lists a request's read-only evidence, and the folder of the archive that holds it.
	 */
	static final String READ_ONLY_EVIDENCE = "read_only_evidence";
	/**
	 * The prefix of the temporary file that a sender writes beside a request before renaming it into place.
	 */
	private static final String TEMPORARY_PREFIX = ".tmp-";
	/**
	 * The version of the manifest of a request made inside a nested session.
	 */
	static final int VERSION = 3;
	private static final int HOOK_COMPARISON_VERSION = 1;
	private static final Set<String> HOOK_COMPARISON_FIELDS = Set.of("format_version", "project", "plugins",
		TrialPluginInput.PROVENANCE_FIELD, SandboxProbes.FIELD);
	/**
	 * The most bytes of a manifest at every level, which a receiver reads into memory.
	 */
	static final int MAXIMUM_MANIFEST_BYTES = 65_536;
	/**
	 * The most bytes of one prompt of a request made inside a nested session, which a receiver reads into memory.
	 */
	static final int MAXIMUM_PROMPT_BYTES = 1_048_576;
	/**
	 * The most prompts or plugins of a request made inside a nested session.
	 */
	private static final int MAXIMUM_LAUNCH_INPUTS = 32;
	/**
	 * The null device: a sandbox mounts it over each file that a session may not read, and a launch that names it with
	 * {@code --output} discards its transcript.
	 */
	static final Path NULL_DEVICE = Path.of("/dev/null");
	/**
	 * The manifest field that holds a request's extra permissions.
	 */
	static final String EXTRA_PERMISSIONS = "extra_permissions";
	/**
	 * The manifest field that names the harness session that a request resumes, in a retained nested session of the
	 * requester's server. A request that names it carries no project.
	 */
	static final String RESUME = "resume";
	/**
	 * The manifest field that binds a streamed trial resume to a previously inspected retained checkpoint.
	 */
	static final String RETAINED_TRIAL_CLAIM = "retained_trial_claim";
	/**
	 * The manifest field that states that a prompt optimizer requests the session.
	 */
	static final String OPTIMIZER_SESSION = "optimizer_session";
	/**
	 * The manifest field that states that the requested session's copy of the project leaves out the files and folders
	 * that the project's Git ignore rules ignore, which the nested session fixes at its start.
	 */
	static final String SKIP_GITIGNORED = "skip_gitignored";
	/**
	 * The manifest field that names the harness home that the requested session uses, which the nested session fixes at
	 * its start.
	 */
	static final String HARNESS_HOME = "harness_home";
	/**
	 * The manifest field that names the directory of the workspace whose programs the requested session puts first on
	 * its agent's command search path, which the nested session fixes at its start.
	 */
	static final String STUB_DIRECTORY = "stub_directory";
	/**
	 * The manifest field that holds the JSON schema that the requested session's harness holds each final answer to.
	 */
	static final String ANSWER_SCHEMA = "answer_schema";
	/**
	 * The manifest field that names, for each of {@code plugins} in the same order, the absolute directory of the
	 * plugin's original files, which the request server checks before it runs the plugin's hooks outside the sandbox of
	 * a sandboxed requester.
	 */
	static final String PLUGIN_ORIGINALS = "plugin_originals";
	/**
	 * The manifest field that names the plugin of each of {@code plugins} that is a copy which CAT built for the trials
	 * of a plugin that the requester's project builds. The request server refuses such a request of a sandboxed
	 * requester.
	 */
	static final String PROJECT_BUILT_PLUGINS = "project_built_plugins";
	private static final Set<String> LAUNCH_FIELDS = Set.of("format_version", "harness", "project", "prompts",
		"plugins", "model", "effort", "session_transcripts", "install_cat", EXTRA_PERMISSIONS,
		StreamedRequest.INPUT_FIELD, "workspace", "read_only_evidence", "deny_read", "cat_deny_read", "instruction_files",
		"session_role", "tool_output_token_limit", "turn_copy", "held_out", RESUME, RETAINED_TRIAL_CLAIM,
		TrialPluginInput.PROVENANCE_FIELD, ResultProjectLinks.FIELD, OPTIMIZER_SESSION, STUB_DIRECTORY,
		ANSWER_SCHEMA, SKIP_GITIGNORED, PLUGIN_ORIGINALS, PROJECT_BUILT_PLUGINS, ORIGINAL_PROJECT, ORIGINAL_WORKSPACE,
		ORIGINAL_EVIDENCE);
	/**
	 * The manifest fields that a nested session fixed at its start, which a request that resumes the nested session's
	 * harness session may not name.
	 */
	private static final Set<String> FIXED_FIELDS = Set.of("project", "plugins", "install_cat", "workspace",
		"read_only_evidence", "deny_read", "cat_deny_read", "instruction_files", "session_role",
		"tool_output_token_limit", "agent",
		TrialPluginInput.PROVENANCE_FIELD, ResultProjectLinks.FIELD, HARNESS_HOME, STUB_DIRECTORY, SKIP_GITIGNORED,
		PLUGIN_ORIGINALS, PROJECT_BUILT_PLUGINS, ORIGINAL_PROJECT, ORIGINAL_WORKSPACE, ORIGINAL_EVIDENCE);
	/**
	 * The manifest field that names the source home whose harness folders hold the requested session's credential.
	 */
	private static final String HOME = "home";
	/**
	 * The manifest fields that a session's request server reads and the nested session's runner refuses, because the
	 * nested session's runner chooses them for the sessions that it starts.
	 */
	private static final Set<String> SERVED_FIELDS = Set.of("agent", "session_requests", "request_depth",
		"capacity_wait", "max_concurrency", HOME, HARNESS_HOME, SandboxProbes.FIELD);
	private static final Set<PosixFilePermission> FILE_MODE = PosixFilePermissions.fromString("rw-r--r--");
	private static final Set<PosixFilePermission> PROGRAM_MODE = PosixFilePermissions.fromString("rwxr-xr-x");
	/**
	 * The mode of a directory of the project.
	 */
	private static final Set<PosixFilePermission> DIRECTORY_MODE = PROGRAM_MODE;
	/**
	 * Publishes a request made inside a nested session with archive-relative manifest paths, packing prompt texts after
	 * the request's prompt files. The request's {@code workspace} and {@code read_only_evidence}, when it names them,
	 * travel inside the archive too; the workspace's symbolic links whose targets stay inside the workspace travel as
	 * links with the same targets, even if a target is missing, as a draft's link to a file that the project supplies.
	 * A target that holds {@code ..} after a name that is not an existing directory does not count as staying inside.
	 * The manifest also names the directory of each plugin's original files, and each plugin that CAT built for the
	 * trials of a plugin that the project builds (see {@link PluginCopyRecords}). It also names the real folders that the
	 * project and the workspace were packed from, so that the runner can tell which of their files is a key file that the
	 * session must not read, and the real path that each evidence was packed from, so that the broker can tell what of it
	 * a read denial covers. A request whose {@code deny_read} names a path is refused when a directory that it packs
	 * holds a Windows junction, which could lead to that path.
	 *
	 * @param json        the manifest mapper
	 * @param destination the final request file
	 * @param request     the launcher options; receives archive-relative paths
	 * @param prompts     the prompt texts that follow the request's prompt files, in order
	 * @param nullDevice  the null device, which a sandbox mounts over each file that the session may not read; the
	 *                    request leaves those files out of the trees that it carries
	 * @param limits      the bounds that the archive must stay within
	 * @throws SessionRefusedException if the request is refused at a junction
	 * @throws IOException             if an input path passes through a symbolic link, a plugin or evidence input
	 *                                 contains one, the workspace contains one that is absolute, leads outside it or has
	 *                                 {@code ..} after a name that is not an existing directory, a link in the project
	 *                                 leads to a target that is missing, that the sandbox does not let the session read
	 *                                 or that holds the project, an input is special, oversized, or cannot be packed, or
	 *                                 a record of a plugin cannot be read
	 */
	static void pack(JsonMapper json, Path destination, ObjectNode request, List<String> prompts, Path nullDevice,
		RequestLimits limits) throws IOException
	{
		Set<Path> skipped = RequestServer.ownEntries(destination.toAbsolutePath().getParent().toRealPath().
			getParent());
		ProjectTree.JunctionPolicy junctionPolicy;
		if (request.path("deny_read").isEmpty())
			junctionPolicy = ProjectTree.JunctionPolicy.FOLLOW;
		else
			junctionPolicy = ProjectTree.JunctionPolicy.REFUSE;
		publish(json, destination, limits, (archive, budget) ->
		{
			// A resumed nested session keeps the project that its start copied
			if (!request.has(RESUME))
			{
				Path project = Path.of(request.path("project").asString());
				packProject(archive, project, budget, nullDevice, skipped, junctionPolicy);
				request.put(ORIGINAL_PROJECT, project.toRealPath().toString());
				request.put("project", "project");
			}
			for (String field : new String[]{"prompts", "plugins"})
			{
				ArrayNode paths = request.withArray(field);
				if (paths.size() > MAXIMUM_LAUNCH_INPUTS)
					throw new IOException("Request accepts at most " + MAXIMUM_LAUNCH_INPUTS + " inputs: " + field);
				if (field.equals("plugins") && !paths.isEmpty())
					putPluginRecords(request, paths);
				for (int index = 0; index < paths.size(); ++index)
				{
					Path source = Path.of(paths.get(index).asString());
					String name = field + "/" + index;
					if (field.equals("prompts"))
						packFile(archive, source, name, MAXIMUM_PROMPT_BYTES, budget);
					else
						packTree(archive, source, name, false, budget, nullDevice, skipped, junctionPolicy);
					paths.set(index, json.getNodeFactory().stringNode(name));
				}
			}
			if (request.has(WORKSPACE))
			{
				Path workspace = Path.of(request.path(WORKSPACE).asString());
				packTree(archive, workspace, WORKSPACE, true, budget, nullDevice, skipped, junctionPolicy);
				request.put(ORIGINAL_WORKSPACE, workspace.toRealPath().toString());
				request.put(WORKSPACE, WORKSPACE);
			}
			if (request.has(READ_ONLY_EVIDENCE))
			{
				ArrayNode evidence = request.withArray(READ_ONLY_EVIDENCE);
				if (evidence.size() > MAXIMUM_LAUNCH_INPUTS)
				{
					throw new IOException("Request accepts at most " + MAXIMUM_LAUNCH_INPUTS +
						" inputs: " + READ_ONLY_EVIDENCE);
				}
				ArrayNode originals = request.putArray(ORIGINAL_EVIDENCE);
				for (int index = 0; index < evidence.size(); ++index)
				{
					Path source = Path.of(evidence.get(index).asString());
					String name = evidenceEntry(index);
					if (Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS))
						packTree(archive, source, name, false, budget, nullDevice, skipped, junctionPolicy);
					else
						packFile(archive, source, name, limits.entryBytes(), budget);
					originals.add(source.toRealPath().toString());
					evidence.set(index, json.getNodeFactory().stringNode(name));
				}
			}
			ArrayNode names = request.withArray("prompts");
			if (names.size() + prompts.size() > MAXIMUM_LAUNCH_INPUTS)
				throw new IOException("Request accepts at most " + MAXIMUM_LAUNCH_INPUTS + " inputs: prompts");
			for (String prompt : prompts)
			{
				String name = "prompts/" + names.size();
				packBytes(archive, prompt.getBytes(StandardCharsets.UTF_8), name, MAXIMUM_PROMPT_BYTES, budget);
				names.add(name);
			}
			return request;
		});
	}

	/**
	 * Names in a launch manifest the directory of the original files of each plugin that the request carries: the
	 * directory that a plugin was copied from, or the plugin's own directory if it is not a recorded copy. Also names
	 * the plugin of each of them that CAT built for the trials of a plugin that the project builds.
	 *
	 * @param request the manifest, which receives the directories and names
	 * @param plugins the plugins' directories on this machine, in the manifest's order
	 * @throws IOException if a record of a plugin cannot be read
	 */
	private static void putPluginRecords(ObjectNode request, ArrayNode plugins) throws IOException
	{
		ArrayNode originals = request.putArray(PLUGIN_ORIGINALS);
		List<String> projectBuilt = new ArrayList<>();
		for (int index = 0; index < plugins.size(); ++index)
		{
			Path plugin = Path.of(plugins.get(index).asString()).toAbsolutePath().normalize();
			originals.add(PluginCopyRecords.findOriginal(plugin).orElse(plugin).toString());
			PluginCopyRecords.findProjectBuilt(plugin).ifPresent(projectBuilt::add);
		}
		if (projectBuilt.isEmpty())
			return;
		ArrayNode names = request.putArray(PROJECT_BUILT_PLUGINS);
		for (String name : projectBuilt)
			names.add(name);
	}

	/**
	 * Returns the archive name of the evidence input at the given position.
	 *
	 * @param index the position in the read-only evidence list
	 * @return the entry name
	 */
	static String evidenceEntry(int index)
	{
		return READ_ONLY_EVIDENCE + "/" + index;
	}

	/**
	 * Publishes a request whose archive holds its manifest and nothing else.
	 *
	 * @param json        the manifest mapper
	 * @param destination the final request file
	 * @param manifest    the request's document
	 * @param limits      the bounds that the archive must stay within
	 * @throws IOException if the archive exceeds {@code limits} or cannot be written or renamed into place
	 */
	static void packDocument(JsonMapper json, Path destination, ObjectNode manifest, RequestLimits limits)
		throws IOException
	{
		publish(json, destination, limits, (_, _) -> manifest);
	}

	/**
	 * Captures the comparison inputs with project link handling and the regular plugin archive layout.
	 *
	 * @param json the request mapper
	 * @param destination the final request archive
	 * @param request the comparison inputs
	 * @throws IOException if the workspace or any plugin cannot be packed
	 */
	static void packHookComparison(JsonMapper json, Path destination, HookComparisonRequest request) throws IOException
	{
		packHookComparison(json, destination, request, _ ->
		{
		});
	}

	/**
	 * Captures the comparison inputs as {@link #packHookComparison(JsonMapper, Path, HookComparisonRequest)} does,
	 * letting the requester add to the manifest before the archive is published.
	 *
	 * @param json        the request mapper
	 * @param destination the final request archive
	 * @param request     the comparison inputs
	 * @param stamp       adds the requester's fields to the manifest
	 * @throws IOException if the workspace or any plugin cannot be packed
	 */
	static void packHookComparison(JsonMapper json, Path destination, HookComparisonRequest request,
		Consumer<ObjectNode> stamp) throws IOException
	{
		if (request.plugins().size() > MAXIMUM_LAUNCH_INPUTS)
			throw new IOException("Too many plugin inputs for a hook comparison request");
		ObjectNode manifest = json.createObjectNode().put("format_version", HOOK_COMPARISON_VERSION).
			put("project", HookComparisonRequest.PROJECT_DIRECTORY);
		stamp.accept(manifest);
		ArrayNode plugins = manifest.putArray("plugins");
		TrialPluginInput.writeProvenance(request.plugins(), manifest);
		Set<Path> skipped = RequestServer.ownEntries(destination.toAbsolutePath().getParent().toRealPath().
			getParent());
		publish(json, destination, RequestLimits.UNBOUNDED, (archive, budget) ->
		{
			// A hook comparison denies reading no path
			ProjectTree.JunctionPolicy junctionPolicy = ProjectTree.JunctionPolicy.FOLLOW;
			packProject(archive, request.workspace(), budget, NULL_DEVICE, skipped, junctionPolicy);
			for (TrialPluginInput plugin : request.plugins())
			{
				String name = "plugins/" + plugins.size();
				packTree(archive, plugin.path(), name, false, budget, NULL_DEVICE, skipped, junctionPolicy);
				plugins.add(name);
			}
			return manifest;
		});
	}

	/**
	 * Validates a captured comparison without accepting caller-selected commands, host paths or a native home.
	 *
	 * @param json the request mapper
	 * @param inputs the extracted request
	 * @return the comparison inputs
	 * @throws IOException if the request contains an invalid field or workspace layout
	 */
	static HookComparisonRequest readHookComparison(JsonMapper json, Path inputs) throws IOException
	{
		JsonNode value = manifest(json, inputs, HOOK_COMPARISON_FIELDS, "A hook comparison request",
			HOOK_COMPARISON_VERSION, "Unsupported hook comparison request format");
		String project = HookComparisonRequest.PROJECT_DIRECTORY;
		String session = HookComparisonRequest.SESSION_DIRECTORY;
		String trial = HookComparisonRequest.TRIAL_DIRECTORY;
		Path root = entry(value, inputs, project, Kind.DIRECTORY);
		Path productionSide = extracted(root, session, Kind.DIRECTORY);
		Path trialSide = extracted(root, trial, Kind.DIRECTORY);
		extracted(productionSide, project, Kind.DIRECTORY);
		extracted(trialSide, project, Kind.DIRECTORY);
		requireOnly(root, Set.of(session, trial));
		requireOnly(productionSide, Set.of(project));
		requireOnly(trialSide, Set.of(project));
		List<Path> paths = namedEntries(value, inputs, "plugins", Kind.DIRECTORY, MAXIMUM_LAUNCH_INPUTS);
		return new HookComparisonRequest(root,
			TrialPluginInput.readProvenance(paths, value.path(TrialPluginInput.PROVENANCE_FIELD)));
	}

	/**
	 * Prevents comparison inputs from supplying a native home or other side-wide data.
	 *
	 * @param directory an envelope or comparison side
	 * @param names the directory's permitted entries
	 * @throws IOException if an entry is unexpected or cannot be listed
	 */
	private static void requireOnly(Path directory, Set<String> names) throws IOException
	{
		try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory))
		{
			for (Path entry : entries)
			{
				if (!names.contains(entry.getFileName().toString()))
					throw new IOException("Unexpected hook comparison workspace entry: " + entry.getFileName());
			}
		}
	}

	/**
	 * Writes an archive beside its destination, checks it as its receiver will, and renames it into place.
	 *
	 * @param json        the manifest mapper
	 * @param destination the final request file
	 * @param limits      the bounds that the archive must stay within
	 * @param contents    packs the request's inputs and returns its manifest
	 * @throws IOException if packing fails, the archive exceeds {@code limits}, or it cannot be renamed into place
	 */
	private static void publish(JsonMapper json, Path destination, RequestLimits limits, Contents contents)
		throws IOException
	{
		Path temporary = Files.createTempFile(destination.getParent(), TEMPORARY_PREFIX,
			EXTENSION);
		try
		{
			try (OutputStream bytes = Files.newOutputStream(temporary);
				TarArchiveOutputStream archive = new TarArchiveOutputStream(bytes))
			{
				archive.setLongFileMode(TarArchiveOutputStream.LONGFILE_GNU);
				// Star's binary size field lets an entry exceed the 8 GiB of the octal field without the PAX headers that
				// the receiver refuses.
				archive.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_STAR);
				Budget budget = new Budget(limits);
				ObjectNode request = contents.write(archive, budget);
				byte[] manifest = json.writeValueAsBytes(request);
				budget.add(manifest.length, MAXIMUM_MANIFEST_BYTES);
				TarArchiveEntry entry = new TarArchiveEntry(MANIFEST);
				entry.setSize(manifest.length);
				archive.putArchiveEntry(entry);
				archive.write(manifest);
				archive.closeArchiveEntry();
			}
			if (Files.size(temporary) > limits.archiveBytes())
				throw new IOException("Request archive exceeds " + limits.archiveBytes() + " bytes");
			try (InputStream bytes = Files.newInputStream(temporary);
				TarArchiveInputStream archive = new BoundedTarInput(bytes, limits))
			{
				Set<Path> seen = new HashSet<>();
				for (TarArchiveEntry entry = archive.getNextEntry(); entry != null; entry = archive.getNextEntry())
				{
					Path path = resolveEntry(destination.getParent(), entry.getName());
					if (!seen.add(path))
						throw new IOException("Duplicate request archive entry: " + entry.getName());
					if (entry.isSymbolicLink())
						linkTarget(destination.getParent(), path, entry);
					archive.transferTo(OutputStream.nullOutputStream());
				}
			}
			Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
		}
		finally
		{
			Files.deleteIfExists(temporary);
		}
	}

	/**
	 * Returns the identifiers of the request archives that a directory holds, skipping files that their senders are
	 * still writing.
	 *
	 * @param directory the directory that senders publish request archives to
	 * @param prefix    the start of a request archive's name before its identifier
	 * @return the identifier of each file named {@code <prefix><id>.tar} whose identifier could name a directory, in
	 *   ascending order; names that start with a period are skipped
	 * @throws NullPointerException if any of the arguments are null
	 * @throws IOException          if the directory cannot be listed
	 */
	public static List<String> pendingIds(Path directory, String prefix) throws IOException
	{
		requireThat(directory, "directory").isNotNull();
		requireThat(prefix, "prefix").isNotNull();
		List<String> ids = new ArrayList<>();
		try (DirectoryStream<Path> files = Files.newDirectoryStream(directory))
		{
			for (Path file : files)
			{
				String name = file.getFileName().toString();
				if (name.startsWith(".") || !name.startsWith(prefix) || !name.endsWith(EXTENSION))
					continue;
				String id = name.substring(prefix.length(), name.length() - EXTENSION.length());
				try
				{
					SessionRequestCli.validateId(id);
				}
				catch (IllegalArgumentException _)
				{
					// Such a name cannot name a response directory. No sender generates one.
					continue;
				}
				ids.add(id);
			}
		}
		Collections.sort(ids);
		return ids;
	}

	/**
	 * Copies a published file into a private file of the receiver, opening it without following links and
	 * refusing it unless it is a regular file with one name.
	 *
	 * @param source      the published file
	 * @param destination the new private copy
	 * @param limits      the bounds whose {@link RequestLimits#archiveBytes()} the file must stay within
	 * @throws NullPointerException if any of the arguments are null
	 * @throws RequestArchiveBusyException if another handle to the file is open on Windows, where the file is opened
	 *                              exclusively so that no writer can change it while it is read
	 * @throws IOException          if the file is a link, is not a regular file, has another name, exceeds
	 *                              {@code limits}, or cannot be copied
	 */
	public static void copy(Path source, Path destination, RequestLimits limits) throws IOException
	{
		requireThat(source, "source").isNotNull();
		requireThat(destination, "destination").isNotNull();
		requireThat(limits, "limits").isNotNull();
		ArchiveSource.copy(source, destination, limits.archiveBytes());
	}

	/**
	 * Packs the project directory and its descendants, leaving out the sandbox placeholders of files that the session
	 * may not read and the request server's own entries. A symbolic link whose target stays inside the project
	 * travels as a link with the same target; any other link travels as a link to the absolute real path of its
	 * target, and nothing outside the project travels. Each of the project's own files carries its mode.
	 *
	 * @param archive        the destination archive
	 * @param source         the readable project directory
	 * @param budget         the request's cumulative limits
	 * @param nullDevice     the null device, which a sandbox mounts over each file that the session may not read
	 * @param skipped        the real paths of the entries that the archive leaves out with their descendants
	 * @param junctionPolicy what packing does at a junction below {@code source} that it does not leave out
	 * @throws SessionRefusedException if {@code junctionPolicy} refuses a junction that the project holds
	 * @throws IOException             if the project's path passes through a symbolic link, a link in the project leads
	 *                                 to a target that is missing, that the sandbox does not let the session read or
	 *                                 that holds the project, or the project is oversized or unreadable
	 */
	private static void packProject(TarArchiveOutputStream archive, Path source, Budget budget, Path nullDevice,
		Set<Path> skipped, ProjectTree.JunctionPolicy junctionPolicy) throws IOException
	{
		checkAncestors(source);
		if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS))
			throw new IOException("Input must be a directory: " + source);
		long maximum = budget.limits.entryBytes();
		ProjectTree.copy(source.toAbsolutePath().normalize(), nullDevice, skipped::contains, junctionPolicy,
			new ProjectTree.Writer()
		{
			@Override
			public void directory(Path relative, Path directory) throws IOException
			{
				budget.add(0, maximum);
				TarArchiveEntry entry = new TarArchiveEntry(entryName(relative) + "/");
				entry.setMode(modeBits(DIRECTORY_MODE));
				archive.putArchiveEntry(entry);
				archive.closeArchiveEntry();
			}

			@Override
			public void file(Path relative, Path file) throws IOException
			{
				packFile(archive, file, entryName(relative), maximum, budget, FileKind.PROJECT);
			}

			@Override
			public void link(Path relative, Path target) throws IOException
			{
				budget.add(0, maximum);
				TarArchiveEntry entry = new TarArchiveEntry(entryName(relative), TarConstants.LF_SYMLINK);
				entry.setLinkName(ArchiveLinkTarget.text(target));
				archive.putArchiveEntry(entry);
				archive.closeArchiveEntry();
			}

			/**
			 * Returns the archive name of a path in the project.
			 *
			 * @param relative the path relative to the project
			 * @return its name
			 */
			private String entryName(Path relative)
			{
				String name = relative.toString().replace(relative.getFileSystem().getSeparator(), "/");
				if (name.isEmpty())
					return "project";
				return "project/" + name;
			}
		});
	}

	/**
	 * Packs one plain directory and its descendants without following symbolic links, leaving out the sandbox
	 * placeholders of files that the session may not read and the request server's own entries.
	 *
	 * @param archive        the destination archive
	 * @param source         the readable directory
	 * @param name           its archive name
	 * @param links          {@code true} if a symbolic link of the directory travels as a link with the same target, as
	 *                       the links of a draft directory and of a trial's workspace files do, provided that the target
	 *                       is relative, leaves the directory neither as text nor through a link, and holds {@code ..}
	 *                       only after names that lead to existing directories; the target need not exist. {@code false}
	 *                       if the directory may hold no link
	 * @param budget         the request's cumulative limits
	 * @param nullDevice     the null device, which a sandbox mounts over each file that the session may not read
	 * @param skipped        the real paths of the entries that the archive leaves out with their descendants
	 * @param junctionPolicy what packing does at a junction below {@code source} that it does not leave out
	 * @throws SessionRefusedException if {@code junctionPolicy} refuses a junction that the directory holds
	 * @throws IOException             if the input is unsafe, oversized or unreadable, or holds a symbolic link that is
	 *                                 not allowed: any link when {@code links} is {@code false}, otherwise a link whose
	 *                                 target is absolute, leaves the directory as text or through a link, holds
	 *                                 {@code ..} after a name that does not lead to an existing directory, or passes
	 *                                 through too many links
	 */
	private static void packTree(TarArchiveOutputStream archive, Path source, String name, boolean links,
		Budget budget, Path nullDevice, Set<Path> skipped, ProjectTree.JunctionPolicy junctionPolicy) throws IOException
	{
		checkAncestors(source);
		if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS))
			throw new IOException("Input must be a directory without symbolic links: " + source);
		Path realSource = source.toRealPath(LinkOption.NOFOLLOW_LINKS);
		Path root = source.toAbsolutePath().normalize();
		Files.walkFileTree(source, new SimpleFileVisitor<>()
		{
			@Override
			public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
				throws IOException
			{
				if (skipped.contains(realSource.resolve(source.relativize(directory))))
					return FileVisitResult.SKIP_SUBTREE;
				junctionPolicy.requireAllowed(source, directory, attributes);
				budget.add(0, budget.limits.entryBytes());
				archive.putArchiveEntry(new TarArchiveEntry(entryName(directory) + "/"));
				archive.closeArchiveEntry();
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException
			{
				if (skipped.contains(realSource.resolve(source.relativize(file))))
					return FileVisitResult.CONTINUE;
				junctionPolicy.requireAllowed(source, file, attributes);
				if (links && attributes.isSymbolicLink())
					packLink(file);
				else if (!SandboxPlaceholders.isAbsent(file, attributes, nullDevice))
					packFile(archive, file, entryName(file), budget.limits.entryBytes(), budget);
				return FileVisitResult.CONTINUE;
			}

			/**
			 * Packs a symbolic link as a link with the same target.
			 *
			 * @param link the link
			 * @throws IOException if the link's target is absolute, leaves the directory as text or through a link, holds
			 *                     {@code ..} after a name that does not lead to an existing directory or passes through
			 *                     too many links, or the link cannot be written
			 */
			private void packLink(Path link) throws IOException
			{
				Path target = Files.readSymbolicLink(link);
				// A draft's link may lead to a file that the project supplies, so that its target is missing here
				if (!ProjectTree.staysInsideWhetherOrNotItExists(root, link.toAbsolutePath().normalize().getParent(),
					target))
				{
					throw new IOException("Input path contains a symbolic link that is absolute, leads outside " + name +
						", or has \"..\" after a name that is not an existing directory: " + link + " -> " + target);
				}
				budget.add(0, budget.limits.entryBytes());
				TarArchiveEntry entry = new TarArchiveEntry(entryName(link), TarConstants.LF_SYMLINK);
				entry.setLinkName(ArchiveLinkTarget.text(target));
				archive.putArchiveEntry(entry);
				archive.closeArchiveEntry();
			}

			/**
			 * Returns the archive name of a path in the tree.
			 *
			 * @param path the path
			 * @return its name
			 */
			private String entryName(Path path)
			{
				String relative = source.relativize(path).toString().replace(source.getFileSystem().getSeparator(), "/");
				if (relative.isEmpty())
					return name;
				return name + "/" + relative;
			}
		});
	}

	/**
	 * Packs exactly one bounded regular file that is not part of the project, preserving its executable permission.
	 *
	 * @param archive the destination
	 * @param source  the input file
	 * @param name    its archive name
	 * @param maximum the content bound
	 * @param budget  cumulative limits
	 * @throws IOException if the file is unsafe, changes size or cannot be read
	 */
	private static void packFile(TarArchiveOutputStream archive, Path source, String name, long maximum,
		Budget budget) throws IOException
	{
		packFile(archive, source, name, maximum, budget, FileKind.INPUT);
	}

	/**
	 * Packs exactly one bounded regular file with the mode that its kind travels with.
	 *
	 * @param archive the destination
	 * @param source  the input file
	 * @param name    its archive name
	 * @param maximum the content bound
	 * @param budget  cumulative limits
	 * @param kind    the kind of the file
	 * @throws IOException if the file is unsafe, changes size or cannot be read
	 */
	private static void packFile(TarArchiveOutputStream archive, Path source, String name, long maximum,
		Budget budget, FileKind kind) throws IOException
	{
		checkAncestors(source);
		BasicFileAttributes attributes = Files.readAttributes(source, BasicFileAttributes.class,
			LinkOption.NOFOLLOW_LINKS);
		if (!attributes.isRegularFile())
			throw new IOException("Input must be a regular file without symbolic links or special types: " + source);
		budget.add(attributes.size(), maximum);
		TarArchiveEntry entry = new TarArchiveEntry(name);
		entry.setSize(attributes.size());
		Set<PosixFilePermission> permissions = PortableFiles.mode(source);
		boolean program = permissions.contains(PosixFilePermission.OWNER_EXECUTE);
		int mode = switch (kind)
		{
			case INPUT ->
			{
				if (program)
					yield modeBits(PROGRAM_MODE);
				yield modeBits(FILE_MODE);
			}
			case PROJECT -> modeBits(permissions);
		};
		entry.setMode(mode);
		archive.putArchiveEntry(entry);
		try (InputStream input = Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS))
		{
			copy(input, archive, attributes.size());
			if (input.read() != -1)
				throw new IOException("Input grew while packing: " + source);
		}
		archive.closeArchiveEntry();
	}

	/**
	 * Packs one bounded file from its contents.
	 *
	 * @param archive the destination
	 * @param content the file's contents
	 * @param name    its archive name
	 * @param maximum the content bound
	 * @param budget  cumulative limits
	 * @throws IOException if the contents exceed a bound or cannot be written
	 */
	private static void packBytes(TarArchiveOutputStream archive, byte[] content, String name, long maximum,
		Budget budget) throws IOException
	{
		budget.add(content.length, maximum);
		TarArchiveEntry entry = new TarArchiveEntry(name);
		entry.setSize(content.length);
		entry.setMode(modeBits(FILE_MODE));
		archive.putArchiveEntry(entry);
		archive.write(content);
		archive.closeArchiveEntry();
	}

	/**
	 * Rejects a symbolic link in any existing input path component below the file system's root directory.
	 * <p>
	 * On a POSIX file system only the administrator may change the root directory's entries, so neither the session
	 * nor its parent can plant or retarget a link there; the operating system's own links there, such as macOS's
	 * {@code /var} and {@code /tmp}, are accepted. The root of a Windows drive lets every user add entries, so there
	 * every link is rejected.
	 *
	 * @param source the input path
	 * @throws IOException if a component that the session or its parent may change is a symbolic link
	 */
	private static void checkAncestors(Path source) throws IOException
	{
		Path absolute = source.toAbsolutePath();
		boolean administratorOwnsRoot = absolute.getFileSystem().supportedFileAttributeViews().contains("posix");
		Path component = absolute.getRoot();
		for (Path name : absolute)
		{
			component = component.resolve(name);
			boolean rootEntry = component.getNameCount() == 1;
			if (Files.isSymbolicLink(component) && !(rootEntry && administratorOwnsRoot))
				throw new IOException("Input path contains a symbolic link: " + source);
		}
	}

	/**
	 * Extracts only ordinary files, directories and the symbolic links of the project and of the workspace from a
	 * private archive copy, creating the links after every file and directory. Every file of the project gets the mode
	 * of its entry, and its owner may read it. A link of the project may lead to a file or directory outside the
	 * project, as the sender's link did, and is created as a link to the absolute path that the entry names: the
	 * receiver copies nothing from there, and does not follow the link. The receiver does not know whether the sender
	 * could read that target, because a sender can write any target into an archive, so it is returned for the
	 * receiver to check. A link of the workspace may have a target that does not exist, as a draft's link to a file
	 * that the project supplies, provided that {@code ..} in it follows only names that lead to existing directories.
	 * <p>
	 * A refused or failed extraction deletes everything in {@code target} and keeps {@code target} itself.
	 *
	 * @param source the private archive
	 * @param target the private empty destination
	 * @param limits the bounds that the archive must stay within
	 * @return the absolute target of each link of the project that leads outside it, in archive order; none of them
	 *   has been checked, or followed
	 * @throws IOException if an entry is malformed, unsafe or exceeds request limits, a link lies outside the project
	 *                     and the workspace, a link of the project has a relative target that leaves the project or
	 *                     does not exist, a link of the workspace has a target that leaves the workspace or holds
	 *                     {@code ..} after a name that does not lead to an existing directory, a link leads back to
	 *                     itself, a link has a target longer than {@value ProjectTree#MAXIMUM_TARGET_BYTES} bytes in
	 *                     UTF-8, the targets resolved to check the links hold more than
	 *                     {@value ProjectTree#MAXIMUM_TARGET_NAMES} names in total or their lookups take more than
	 *                     {@value ProjectTree#MAXIMUM_LOOKUP_STEPS} steps, or an entry's path passes through a link
	 */
	public static List<Path> unpack(Path source, Path target, RequestLimits limits) throws IOException
	{
		return unpack(source, target, limits, _ -> false);
	}

	/**
	 * Extracts a request into a new directory, as {@link #unpack(Path, Path, RequestLimits)} does, except for the
	 * entries to leave out, which count toward the limits and are checked like the others.
	 *
	 * @param source  the broker-owned archive copy
	 * @param target  an empty private directory
	 * @param limits  the bounds that the archive must stay within
	 * @param omitted a test of an entry's path relative to {@code target}, which holds for an entry to leave out
	 * @return the absolute target of each link of the project that leads outside it, in archive order
	 * @throws IOException if {@link #unpack(Path, Path, RequestLimits)} would fail
	 */
	static List<Path> unpack(Path source, Path target, RequestLimits limits, Predicate<Path> omitted)
		throws IOException
	{
		requireThat(source, "source").isNotNull();
		requireThat(target, "target").isNotNull();
		requireThat(limits, "limits").isNotNull();
		requireThat(omitted, "omitted").isNotNull();
		try (Rollback rollback = new Rollback(target))
		{
			List<Path> outsideTargets = extract(source, target, limits, omitted);
			rollback.keep();
			return outsideTargets;
		}
	}

	/**
	 * Extracts the entries of an archive into an empty directory, and leaves what it created there if it fails.
	 *
	 * @param source  the broker-owned archive copy
	 * @param target  an empty private directory
	 * @param limits  the bounds that the archive must stay within
	 * @param omitted a test of an entry's path relative to {@code target}, which holds for an entry to leave out
	 * @return the absolute target of each link of the project that leads outside it, in archive order
	 * @throws IOException if {@link #unpack(Path, Path, RequestLimits)} would fail
	 */
	private static List<Path> extract(Path source, Path target, RequestLimits limits, Predicate<Path> omitted)
		throws IOException
	{
		Budget budget = new Budget(limits);
		Set<Path> seen = new HashSet<>();
		Map<Path, Path> links = new LinkedHashMap<>();
		Map<Path, Path> outsideLinks = new LinkedHashMap<>();
		Path directory = target.toAbsolutePath().normalize();
		Path project = directory.resolve("project");
		try (InputStream bytes = Files.newInputStream(source);
			TarArchiveInputStream archive = new BoundedTarInput(bytes, limits))
		{
			for (TarArchiveEntry entry = archive.getNextEntry(); entry != null; entry = archive.getNextEntry())
			{
				Path path = resolveEntry(target, entry.getName());
				if (!seen.add(path))
					throw new IOException("Duplicate request archive entry: " + entry.getName());
				byte type = entry.getLinkFlag();
				boolean plainType = type == '0' || type == 0 || type == '5' || type == TarConstants.LF_SYMLINK;
				if (!plainType || entry.isSparse() || !entry.isCheckSumOK())
				{
					throw new IOException("Request archive entry is not a plain file, directory or symbolic link: " +
						entry.getName());
				}
				long maximum = maximumBytes(entry, limits);
				budget.add(entry.getSize(), maximum);
				if (omitted.test(directory.relativize(path)))
					continue;
				boolean inProject = path.startsWith(project) && !path.equals(project);
				if (type == '5')
				{
					if (entry.getSize() != 0)
						throw new IOException("Request archive directory has content: " + entry.getName());
					Files.createDirectories(path);
					continue;
				}
				Files.createDirectories(path.getParent());
				if (type == TarConstants.LF_SYMLINK)
				{
					Path linkTarget = linkTarget(target, path, entry);
					if (linkTarget.isAbsolute())
						outsideLinks.put(path, linkTarget);
					else
						links.put(path, linkTarget);
					continue;
				}
				try (OutputStream output = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW))
				{
					copy(archive, output, entry.getSize());
				}
				Set<PosixFilePermission> mode;
				if (inProject)
				{
					// A file of the project itself keeps the mode that it has in the sender's project, which the sender
					// could read
					mode = permissions(entry.getMode());
					mode.add(PosixFilePermission.OWNER_READ);
				}
				else
				{
					mode = EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
					if ((entry.getMode() & modeBits(Set.of(PosixFilePermission.OWNER_EXECUTE))) != 0)
						mode.add(PosixFilePermission.OWNER_EXECUTE);
				}
				PortableFiles.setMode(path, mode);
			}
		}
		requireNoEntryBelowLink(directory, seen, links, outsideLinks);
		Path workspace = directory.resolve(WORKSPACE);
		Map<Path, Path> projectLinks = new LinkedHashMap<>();
		Map<Path, Path> workspaceLinks = new LinkedHashMap<>();
		for (Entry<Path, Path> link : links.entrySet())
		{
			if (link.getKey().startsWith(workspace))
				workspaceLinks.put(link.getKey(), link.getValue());
			else
				projectLinks.put(link.getKey(), link.getValue());
		}
		ProjectTree.createLinks(project, "project", projectLinks, false);
		ProjectTree.createLinks(workspace, WORKSPACE, workspaceLinks, true);
		// The targets are outside the extracted project, so no relative link depends on them
		for (Entry<Path, Path> link : outsideLinks.entrySet())
			Files.createSymbolicLink(link.getKey(), link.getValue());
		return List.copyOf(outsideLinks.values());
	}

	/**
	 * Requires that no entry's path passes through a symbolic link of the archive.
	 *
	 * @param directory    the extraction directory
	 * @param entries      the path of each entry, below {@code directory}
	 * @param links        the links with a relative target, by their paths
	 * @param outsideLinks the links with an absolute target, by their paths
	 * @throws IOException if an entry lies below a link
	 */
	private static void requireNoEntryBelowLink(Path directory, Set<Path> entries, Map<Path, Path> links,
		Map<Path, Path> outsideLinks) throws IOException
	{
		// A folder in this set and every folder above it are no links, so that each folder is checked once, however many
		// entries lie below it
		Set<Path> checked = new HashSet<>();
		for (Path path : entries)
		{
			for (Path ancestor = path.getParent(); !ancestor.equals(directory) && checked.add(ancestor);
				ancestor = ancestor.getParent())
			{
				if (links.containsKey(ancestor) || outsideLinks.containsKey(ancestor))
				{
					throw new IOException("Request archive entry " + directory.relativize(path) + " passes through the " +
						"symbolic link " + directory.relativize(ancestor));
				}
			}
		}
	}

	/**
	 * Reads the manifest of a request's archive without extracting anything. Each entry up to the manifest must stay
	 * within the bounds that extraction applies.
	 *
	 * @param source the broker-owned archive copy
	 * @param limits the bounds that the archive must stay within
	 * @return the manifest's content
	 * @throws IOException if the archive holds no manifest, exceeds a bound or cannot be read
	 */
	static byte[] readManifest(Path source, RequestLimits limits) throws IOException
	{
		Budget budget = new Budget(limits);
		try (InputStream bytes = Files.newInputStream(source);
			TarArchiveInputStream archive = new BoundedTarInput(bytes, limits))
		{
			for (TarArchiveEntry entry = archive.getNextEntry(); entry != null; entry = archive.getNextEntry())
			{
				long maximum = maximumBytes(entry, limits);
				budget.add(entry.getSize(), maximum);
				if (entry.getName().equals(MANIFEST))
					return archive.readNBytes((int) entry.getSize());
			}
		}
		throw new IOException("Request archive requires " + MANIFEST);
	}

	/**
	 * Returns the largest size that an entry of a request's archive may have, which depends on what the entry holds.
	 *
	 * @param entry  the entry
	 * @param limits the bounds that the archive must stay within
	 * @return the size in bytes
	 */
	private static long maximumBytes(TarArchiveEntry entry, RequestLimits limits)
	{
		if (entry.getName().equals(MANIFEST))
			return MAXIMUM_MANIFEST_BYTES;
		if (entry.getName().startsWith("prompts/"))
			return MAXIMUM_PROMPT_BYTES;
		return limits.entryBytes();
	}

	/**
	 * Returns the real path that each read-only evidence of a launch request was packed from, as its manifest names it.
	 *
	 * @param manifest the manifest
	 * @return the paths, in the order of the request's evidence
	 * @throws IOException if the manifest names them in another form than a list of absolute paths
	 */
	static List<Path> readOriginalEvidence(JsonNode manifest) throws IOException
	{
		return absolutePaths(manifest, ORIGINAL_EVIDENCE);
	}

	/**
	 * Returns the paths that a launch request's own {@code --deny-read} names.
	 *
	 * @param manifest the request's manifest
	 * @return the paths
	 * @throws IOException if the manifest names them in another form than a list of absolute paths
	 */
	static List<Path> readDeniedReads(JsonNode manifest) throws IOException
	{
		return absolutePaths(manifest, "deny_read");
	}

	/**
	 * Returns the target of a symbolic link entry, which only the project and the workspace hold.
	 *
	 * @param target the extraction directory
	 * @param path   the link's resolved path below {@code target}
	 * @param entry  the link entry
	 * @return the link's target, which is absolute only for a link of the project to a target outside it
	 * @throws IOException if the link lies outside the project and the workspace, has content, names a target that is
	 *                     platform-specific, invalid or longer than {@value ProjectTree#MAXIMUM_TARGET_BYTES} bytes in
	 *                     UTF-8, or is a link of the workspace to an absolute target or a link of the project to an
	 *                     absolute target that is not normalized
	 */
	private static Path linkTarget(Path target, Path path, TarArchiveEntry entry) throws IOException
	{
		Path base = target.toAbsolutePath().normalize();
		Path project = base.resolve("project");
		Path workspace = base.resolve(WORKSPACE);
		boolean inProject = path.startsWith(project) && !path.equals(project);
		boolean inWorkspace = path.startsWith(workspace) && !path.equals(workspace);
		if (!inProject && !inWorkspace)
		{
			throw new IOException("Request archive symbolic link " + entry.getName() + " lies outside the project and " +
				"the workspace");
		}
		if (entry.getSize() != 0)
			throw new IOException("Request archive symbolic link has content: " + entry.getName());
		String link = entry.getLinkName();
		// Before the target is kept until every entry is read, so that each kept target is short
		if (inProject)
			ProjectTree.requireTargetWithinLimit("project", project.relativize(path), link);
		else
			ProjectTree.requireTargetWithinLimit(WORKSPACE, workspace.relativize(path), link);
		ArchiveLinkTarget.Kind kind = ArchiveLinkTarget.classify(link, Platform.current());
		if (kind == ArchiveLinkTarget.Kind.REFUSED)
		{
			throw new IOException("Request archive symbolic link " + entry.getName() + " has an empty or " +
				"platform-specific target: " + link);
		}
		Path parsed;
		try
		{
			parsed = Path.of(link);
		}
		catch (InvalidPathException e)
		{
			throw new IOException("Request archive symbolic link " + entry.getName() + " has an invalid target: " +
				link, e);
		}
		if (kind == ArchiveLinkTarget.Kind.RELATIVE)
			return parsed;
		if (!parsed.isAbsolute())
		{
			throw new IOException("Request archive symbolic link " + entry.getName() + " has an invalid target: " +
				link);
		}
		if (!inProject || !parsed.equals(parsed.normalize()))
		{
			throw new IOException("Request archive symbolic link " + entry.getName() + " has an absolute target " +
				"that only a link of the project may have, as a normalized path: " + link);
		}
		return parsed;
	}

	/**
	 * Converts readable permissions at the tar API boundary.
	 *
	 * @param permissions the POSIX permissions
	 * @return the tar mode bits
	 */
	private static int modeBits(Set<PosixFilePermission> permissions)
	{
		int bits = 0;
		for (PosixFilePermission permission : permissions)
			bits |= 0400 >> permission.ordinal();
		return bits;
	}

	/**
	 * Converts the permission bits of a tar mode at the tar API boundary.
	 *
	 * @param bits the tar mode bits
	 * @return the POSIX permissions that they grant
	 */
	private static Set<PosixFilePermission> permissions(int bits)
	{
		Set<PosixFilePermission> permissions = EnumSet.noneOf(PosixFilePermission.class);
		for (PosixFilePermission permission : PosixFilePermission.values())
		{
			if ((bits & (0400 >> permission.ordinal())) != 0)
				permissions.add(permission);
		}
		return permissions;
	}

	/**
	 * Resolves an archive name without accepting platform-specific or parent path syntax.
	 *
	 * @param target the extraction directory
	 * @param name   the archive name
	 * @return a descendant of the extraction directory
	 * @throws IOException if the name is unsafe
	 */
	private static Path resolveEntry(Path target, String name) throws IOException
	{
		if (name.isBlank() || name.startsWith("/") || name.contains("\\") || name.contains(":"))
			throw new IOException("Request archive path must be relative: " + name);
		for (String component : name.split("/"))
		{
			if (component.equals("..") || component.equals("."))
				throw new IOException("Request archive path contains a parent or dot component: " + name);
		}
		Path directory = target.toAbsolutePath().normalize();
		Path path = directory.resolve(name).normalize();
		if (path.equals(directory) || !path.startsWith(directory))
			throw new IOException("Request archive path escapes inputs: " + name);
		return path;
	}

	/**
	 * Copies an exact byte count with bounded working memory.
	 *
	 * @param input  the source
	 * @param output the destination
	 * @param size   the byte count
	 * @throws IOException if the stream ends early or writing fails
	 */
	private static void copy(InputStream input, OutputStream output, long size) throws IOException
	{
		byte[] buffer = new byte[8192];
		long remaining = size;
		while (remaining > 0)
		{
			int read = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
			if (read == -1)
				throw new IOException("Request input ends before its declared size");
			output.write(buffer, 0, read);
			remaining -= read;
		}
	}

	/**
	 * The kinds of regular file that a request carries, which differ in the mode that they travel with.
	 */
	private enum FileKind
	{
		/**
		 * A prompt, plugin, workspace or evidence file, which travels with only its executable permission.
		 */
		INPUT,
		/**
		 * A file of the project itself, which travels with its mode.
		 */
		PROJECT
	}

	/**
	 * Checks physical headers before Commons Compress can dispatch metadata or recurse into another header.
	 * Only GNU long names and long link targets are needed by the writer; PAX and sparse metadata are outside this
	 * protocol.
	 */
	private static final class BoundedTarInput extends TarArchiveInputStream
	{
		private final Budget budget;
		private boolean longName;
		private boolean longLink;

		/**
		 * Wraps a private archive stream.
		 *
		 * @param input  the bounded archive bytes
		 * @param limits the bounds that the archive must stay within
		 */
		private BoundedTarInput(InputStream input, RequestLimits limits)
		{
			super(input);
			this.budget = new Budget(limits);
		}

		@Override
		protected byte[] readRecord() throws IOException
		{
			byte[] record = super.readRecord();
			if (isEOFRecord(record))
				return record;
			TarArchiveEntry entry = new TarArchiveEntry(record);
			byte type = entry.getLinkFlag();
			boolean name = type == TarConstants.LF_GNUTYPE_LONGNAME;
			boolean link = type == TarConstants.LF_GNUTYPE_LONGLINK;
			boolean plain = type == '0' || type == 0 || type == '5' || type == TarConstants.LF_SYMLINK;
			if (!entry.isCheckSumOK() || (!plain && !name && !link) || (name && longName) || (link && longLink))
				throw new IOException("Request archive contains invalid or unsupported physical headers");
			long maximum = budget.limits.entryBytes();
			if (name || link)
				maximum = MAXIMUM_MANIFEST_BYTES;
			budget.add(entry.getSize(), maximum);
			longName = (longName || name) && !plain;
			longLink = (longLink || link) && !plain;
			return record;
		}
	}

	/**
	 * Applies the same payload and entry limits on both sides of the archive boundary.
	 */
	private static final class Budget
	{
		private final RequestLimits limits;
		private int entries;
		private long bytes;

		/**
		 * Creates an empty account.
		 *
		 * @param limits the request's entry-count and total-size bounds
		 */
		private Budget(RequestLimits limits)
		{
			this.limits = limits;
		}

		/**
		 * Accounts for one entry before reading or writing its content.
		 *
		 * @param size    the entry's byte count
		 * @param maximum the entry's content bound
		 * @throws IOException if any request bound is exceeded
		 */
		private void add(long size, long maximum) throws IOException
		{
			entries += 1;
			if (entries > limits.entries() || size < 0 || size > maximum || size > limits.totalBytes() - bytes)
				throw new IOException("Request exceeds entry count, per-entry or total size bounds: " + size + " bytes");
			bytes += size;
		}
	}

	/**
	 * Deletes what an extraction created, unless the extraction is kept.
	 */
	private static final class Rollback implements AutoCloseable
	{
		private final Path target;
		private boolean kept;

		/**
		 * Creates a rollback of an extraction.
		 *
		 * @param target the extraction directory, empty before the extraction
		 */
		private Rollback(Path target)
		{
			this.target = target;
		}

		/**
		 * Keeps what was extracted.
		 */
		private void keep()
		{
			kept = true;
		}

		@Override
		public void close() throws IOException
		{
			if (!kept)
				TemporaryDirectories.deleteContents(target);
		}
	}

	/**
	 * Reads the manifest of an extracted request made inside a nested session.
	 *
	 * @param json    the manifest mapper
	 * @param inputs  the private directory that {@link #unpack(Path, Path, RequestLimits)} extracted the request into
	 * @param omitted the test of the entries that the extraction left out
	 * @return the request, with its prompts' text already read, and without the read-only evidence of which nothing was
	 *   extracted because it was left out
	 * @throws IOException              if the manifest is malformed, chooses a field that a request inside a nested
	 *                                  session may not choose, or names an entry that is missing or of the wrong type
	 * @throws IllegalArgumentException if the request names no model or no effort
	 */
	static LaunchRequest readLaunch(JsonMapper json, Path inputs, Predicate<Path> omitted) throws IOException
	{
		return readLaunch(json, inputs, false, omitted);
	}

	/**
	 * Reads the manifest of an extracted request that a session's command made to the session's request server. Such a
	 * request may also choose the requested session's agent, its own session requests and their depth, its capacity
	 * wait and its concurrency ceiling, which the nested session's runner chooses inside a nested session.
	 *
	 * @param json    the manifest mapper
	 * @param inputs  the private directory that {@link #unpack(Path, Path, RequestLimits)} extracted the request into
	 * @param omitted the test of the entries that the extraction left out
	 * @return the request, with its prompts' text already read, and without the read-only evidence of which nothing was
	 *   extracted because it was left out
	 * @throws IOException              if the manifest is malformed, chooses a field that the request may not choose,
	 *                                  or names an entry that is missing or of the wrong type
	 * @throws IllegalArgumentException if the request names no agent and no model or no effort
	 */
	static LaunchRequest readServed(JsonMapper json, Path inputs, Predicate<Path> omitted) throws IOException
	{
		return readLaunch(json, inputs, true, omitted);
	}

	/**
	 * Reads the manifest of an extracted request.
	 *
	 * @param json    the manifest mapper
	 * @param inputs  the private directory that {@link #unpack(Path, Path, RequestLimits)} extracted the request into
	 * @param served  {@code true} for a request to a session's request server, {@code false} for one inside a nested
	 *   session
	 * @param omitted the test of the entries that the extraction left out
	 * @return the request, with its prompts' text already read
	 * @throws IOException              if the manifest is malformed, chooses a field that the request may not choose,
	 *                                  or names an entry that is missing or of the wrong type
	 * @throws IllegalArgumentException if the request names no agent and no model or no effort
	 */
	private static LaunchRequest readLaunch(JsonMapper json, Path inputs, boolean served, Predicate<Path> omitted)
		throws IOException
	{
		Set<String> allowed = LAUNCH_FIELDS;
		String level = "A request inside a nested session";
		if (served)
		{
			allowed = new HashSet<>(LAUNCH_FIELDS);
			allowed.addAll(SERVED_FIELDS);
			level = "A session request";
		}
		JsonNode value = manifest(json, inputs, allowed, level, VERSION,
			"Request manifest requires format_version " + VERSION);
		String harness = harness(value);
		Optional<String> resume = optionalText(value, RESUME);
		Path project = null;
		if (resume.isPresent())
		{
			if (!NestedSessionManager.HARNESS_SESSION_ID.matcher(resume.get()).matches())
				throw new IOException(RESUME + " must name a harness session: " + resume.get());
			for (String field : FIXED_FIELDS)
			{
				JsonNode fixed = value.path(field);
				if (!fixed.isMissingNode() && !(fixed.isArray() && fixed.isEmpty()))
				{
					throw new IOException("A request that resumes a session may not choose " + field + ", which the " +
						"nested session fixed at its start");
				}
			}
		}
		else
			project = entry(value, inputs, "project", Kind.DIRECTORY);
		List<TrialPluginInput> plugins = TrialPluginInput.readProvenance(
			namedEntries(value, inputs, "plugins", Kind.DIRECTORY, MAXIMUM_LAUNCH_INPUTS),
			value.path(TrialPluginInput.PROVENANCE_FIELD));
		List<Path> promptFiles = namedEntries(value, inputs, "prompts", Kind.FILE, MAXIMUM_LAUNCH_INPUTS);
		boolean streamed = value.has(StreamedRequest.INPUT_FIELD);
		String input = value.path(StreamedRequest.INPUT_FIELD).stringValue("");
		boolean conversation = input.equals(StreamedRequest.CONVERSATION);
		if (streamed && !input.equals(StreamedRequest.STREAM) && !conversation)
		{
			throw new IOException("Request accepts only \"" + StreamedRequest.STREAM + "\" or \"" +
				StreamedRequest.CONVERSATION + "\" as its " + StreamedRequest.INPUT_FIELD);
		}
		Optional<RetainedTrialClaim> claim = Optional.empty();
		boolean turnCopy = flag(value, "turn_copy");
		if (value.has(RETAINED_TRIAL_CLAIM))
		{
			if (resume.isEmpty() || !input.equals(StreamedRequest.STREAM) || !turnCopy)
				throw new IOException("A retained trial checkpoint claim requires a streamed resume with turn copies");
			claim = Optional.of(RetainedTrialClaim.read(value.path(RETAINED_TRIAL_CLAIM), harness, resume.get()));
		}
		if (streamed && !promptFiles.isEmpty())
			throw new IOException("A request whose records follow it carries no prompts: prompts");
		if (!streamed && promptFiles.isEmpty())
			throw new IOException("Request requires at least one prompt: prompts");
		List<String> prompts = new ArrayList<>();
		for (Path prompt : promptFiles)
			prompts.add(Files.readString(prompt, StandardCharsets.UTF_8));
		String model = optionalText(value, "model").orElse("");
		String effort = optionalText(value, "effort").orElse("");
		Optional<String> agent = optionalText(value, "agent");
		if (agent.isEmpty())
			HarnessRunnerOptions.requireProfile(harness, model, effort);
		Optional<Path> workspace = Optional.empty();
		if (value.has(WORKSPACE))
			workspace = Optional.of(entry(value, inputs, WORKSPACE, Kind.DIRECTORY));
		List<Path> evidence = namedEntries(value, inputs, READ_ONLY_EVIDENCE, Kind.ANY, MAXIMUM_LAUNCH_INPUTS, omitted);
		int originals = readOriginalEvidence(value).size();
		int named = value.path(READ_ONLY_EVIDENCE).size();
		if (originals != named)
		{
			throw new IOException(ORIGINAL_EVIDENCE + " must name the original of each of " + READ_ONLY_EVIDENCE +
				": it names " + originals + " for " + named);
		}
		Optional<Integer> toolOutputTokenLimit = count(value, "tool_output_token_limit");
		if (toolOutputTokenLimit.isPresent() && toolOutputTokenLimit.get() <= 0)
			throw new IOException("tool_output_token_limit must be positive");
		Optional<String> resultProjectLinks = optionalText(value, ResultProjectLinks.FIELD);
		if (resultProjectLinks.isPresent() && !ResultProjectLinks.isDirectoryName(resultProjectLinks.get()))
			throw new IOException(ResultProjectLinks.FIELD + " must name one project directory");
		AuthenticationOptions authentication = new AuthenticationOptions(
			optionalText(value, HOME).map(AuthenticationOptions::parseHome), false);
		Optional<Path> harnessHome = optionalText(value, HARNESS_HOME).map(Path::of);
		if (harnessHome.isPresent() && !harnessHome.get().isAbsolute())
			throw new IOException(HARNESS_HOME + " must name an absolute folder: " + harnessHome.get());
		Optional<String> stubDirectory = optionalText(value, STUB_DIRECTORY);
		if (stubDirectory.isPresent())
		{
			String problem = StubDirectory.problem(stubDirectory.get());
			if (problem != null)
				throw new IOException(STUB_DIRECTORY + " " + stubDirectory.get() + " is invalid: " + problem);
			if (workspace.isEmpty())
				throw new IOException(STUB_DIRECTORY + " names a directory of the workspace, which the request lacks");
		}
		Optional<String> answerSchema = Optional.empty();
		if (value.has(ANSWER_SCHEMA))
		{
			JsonNode schema = value.get(ANSWER_SCHEMA);
			if (!schema.isObject())
				throw new IOException(ANSWER_SCHEMA + " must be a JSON object");
			answerSchema = Optional.of(schema.toString());
		}
		return new LaunchRequest(harness, project, plugins, prompts, model, effort, flag(value, "session_transcripts"),
			flag(value, "install_cat"), extraPermissions(value), streamed, conversation, workspace, evidence,
			readDeniedReads(value), absolutePaths(value, "cat_deny_read"),
			optionalText(value, "instruction_files"), optionalText(value, "session_role"),
			toolOutputTokenLimit, turnCopy, agent,
			nonNegative(value, "session_requests").orElse(0), nonNegative(value, "request_depth").orElse(0),
			nonNegative(value, "capacity_wait"), positive(value, "max_concurrency"), flag(value, "held_out"), resume,
			claim, resultProjectLinks.map(Path::of), authentication, flag(value, OPTIMIZER_SESSION), harnessHome,
			stubDirectory, answerSchema, flag(value, SKIP_GITIGNORED), absolutePaths(value, PLUGIN_ORIGINALS),
			pluginNames(value, PROJECT_BUILT_PLUGINS), absolutePath(value, ORIGINAL_PROJECT),
			absolutePath(value, ORIGINAL_WORKSPACE));
	}

	/**
	 * Reads an optional field that holds a whole number that is zero or more.
	 *
	 * @param value the manifest
	 * @param field the field
	 * @return the number, or empty when the field is absent
	 * @throws IOException if the field is present but not such a number
	 */
	private static Optional<Integer> nonNegative(JsonNode value, String field) throws IOException
	{
		Optional<Integer> number = count(value, field);
		if (number.isPresent() && number.get() < 0)
			throw new IOException(field + " may not be negative");
		return number;
	}

	/**
	 * Reads an optional field that holds a whole number that is one or more.
	 *
	 * @param value the manifest
	 * @param field the field
	 * @return the number, or empty when the field is absent
	 * @throws IOException if the field is present but not such a number
	 */
	private static Optional<Integer> positive(JsonNode value, String field) throws IOException
	{
		Optional<Integer> number = count(value, field);
		if (number.isPresent() && number.get() <= 0)
			throw new IOException(field + " must be positive");
		return number;
	}

	/**
	 * Reads an optional field that holds one absolute path.
	 *
	 * @param value the manifest
	 * @param field the field
	 * @return the path, or empty when the field is absent
	 * @throws IOException if the field is present but not an absolute path
	 */
	private static Optional<Path> absolutePath(JsonNode value, String field) throws IOException
	{
		Optional<String> text = optionalText(value, field);
		if (text.isEmpty())
			return Optional.empty();
		Path path;
		try
		{
			path = Path.of(text.get());
		}
		catch (InvalidPathException e)
		{
			throw new IOException(field + " must be an absolute path: " + e.getInput(), e);
		}
		if (!path.isAbsolute())
			throw new IOException(field + " must be an absolute path: " + path);
		return Optional.of(path);
	}

	/**
	 * Reads an optional field that lists absolute paths.
	 *
	 * @param value the manifest
	 * @param field the field
	 * @return the paths, or an empty list when the field is absent
	 * @throws IOException if the field is present but not an array of absolute paths
	 */
	private static List<Path> absolutePaths(JsonNode value, String field) throws IOException
	{
		if (!value.has(field))
			return List.of();
		JsonNode array = value.path(field);
		if (!array.isArray() || array.size() > MAXIMUM_LAUNCH_INPUTS)
			throw new IOException(field + " must be an array of at most " + MAXIMUM_LAUNCH_INPUTS + " absolute paths");
		List<Path> paths = new ArrayList<>();
		for (JsonNode element : array)
		{
			if (!element.isString())
				throw new IOException(field + " must be an array of absolute paths: " + element);
			Path path;
			try
			{
				path = Path.of(element.asString());
			}
			catch (InvalidPathException e)
			{
				throw new IOException(field + " must be an array of absolute paths: " + e.getInput(), e);
			}
			if (!path.isAbsolute())
				throw new IOException(field + " must be an array of absolute paths: " + path);
			paths.add(path);
		}
		return paths;
	}

	/**
	 * Reads an optional field that lists the names of plugins.
	 *
	 * @param value the manifest
	 * @param field the field
	 * @return the names, or an empty list when the field is absent
	 * @throws IOException if the field is present but not an array of names that are not blank
	 */
	private static List<String> pluginNames(JsonNode value, String field) throws IOException
	{
		if (!value.has(field))
			return List.of();
		JsonNode array = value.path(field);
		if (!array.isArray() || array.size() > MAXIMUM_LAUNCH_INPUTS)
			throw new IOException(field + " must be an array of at most " + MAXIMUM_LAUNCH_INPUTS + " plugin names");
		List<String> names = new ArrayList<>();
		for (JsonNode element : array)
		{
			String name = element.stringValue("");
			if (name.isBlank())
				throw new IOException(field + " must be an array of plugin names: " + element);
			names.add(name);
		}
		return names;
	}

	/**
	 * Reads the extra permissions that a manifest asks for.
	 *
	 * @param value the manifest
	 * @return the permissions, or none if the manifest has no such field
	 * @throws IOException if the field is not a valid document of extra permissions
	 */
	private static ExtraPermissions extraPermissions(JsonNode value) throws IOException
	{
		if (!value.has(EXTRA_PERMISSIONS))
			return ExtraPermissions.NONE;
		return ExtraPermissions.fromDocument(value.get(EXTRA_PERMISSIONS), "The request's " + EXTRA_PERMISSIONS);
	}

	/**
	 * Reads an extracted manifest and refuses a field that its level does not allow.
	 *
	 * @param json            the manifest mapper
	 * @param inputs          the extracted request
	 * @param allowed         the fields that the level allows
	 * @param level           names the level's requests in a refusal
	 * @param version         the level's {@code format_version}
	 * @param versionMismatch the refusal of a manifest of another {@code format_version}
	 * @return the manifest object
	 * @throws IOException if the manifest is missing, is not a JSON object of {@code version}, or chooses a field
	 *                     outside {@code allowed}
	 */
	private static JsonNode manifest(JsonMapper json, Path inputs, Set<String> allowed, String level, int version,
		String versionMismatch) throws IOException
	{
		Path file = inputs.resolve(MANIFEST);
		if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS))
			throw new IOException("Request archive requires " + MANIFEST);
		JsonNode value;
		try
		{
			value = json.readTree(Files.readAllBytes(file));
		}
		catch (JacksonException e)
		{
			throw new IOException("Request manifest is not valid JSON: " + e.getOriginalMessage(), e);
		}
		if (!value.isObject())
			throw new IOException("Request manifest must be a JSON object");
		if (!value.path("format_version").isInt() || value.path("format_version").intValue() != version)
			throw new IOException(versionMismatch);
		for (String field : value.propertyNames())
		{
			if (!allowed.contains(field))
				throw new IOException(level + " may not choose " + field);
		}
		return value;
	}

	/**
	 * Reads a request's harness.
	 *
	 * @param value the manifest
	 * @return the harness
	 * @throws IOException if it is missing or not one of {@link #HARNESSES}
	 */
	private static String harness(JsonNode value) throws IOException
	{
		String harness = optionalText(value, "harness").orElse("");
		if (!HARNESSES.contains(harness))
			throw new IOException("Unsupported requested harness: " + harness);
		return harness;
	}

	/**
	 * Reads an optional text field.
	 *
	 * @param value the manifest
	 * @param field the field
	 * @return its text, or empty when the field is absent
	 * @throws IOException if the field is present but not text
	 */
	private static Optional<String> optionalText(JsonNode value, String field) throws IOException
	{
		if (!value.has(field))
			return Optional.empty();
		if (!value.path(field).isString())
			throw new IOException("Request field must be text: " + field);
		return Optional.of(value.path(field).asString());
	}

	/**
	 * Reads an optional boolean field.
	 *
	 * @param value the manifest
	 * @param field the field
	 * @return its value, or {@code false} when the field is absent
	 * @throws IOException if the field is present but not a boolean
	 */
	private static boolean flag(JsonNode value, String field) throws IOException
	{
		if (!value.has(field))
			return false;
		if (!value.path(field).isBoolean())
			throw new IOException(field + " must be a boolean");
		return value.path(field).booleanValue();
	}

	/**
	 * Reads an optional integer field.
	 *
	 * @param value the manifest
	 * @param field the field
	 * @return its value, or empty when the field is absent
	 * @throws IOException if the field is present but not an {@code int}
	 */
	private static Optional<Integer> count(JsonNode value, String field) throws IOException
	{
		if (!value.has(field))
			return Optional.empty();
		if (!value.path(field).isInt())
			throw new IOException(field + " must be an integer");
		return Optional.of(value.path(field).intValue());
	}

	/**
	 * Resolves a field that must name the archive entry of the same name.
	 *
	 * @param value  the manifest
	 * @param inputs the extracted request
	 * @param field  the field, which is also the entry's name
	 * @param kind   the entry's required type
	 * @return the extracted entry
	 * @throws IOException if the field does not name its entry, or the entry is missing or of the wrong type
	 */
	private static Path entry(JsonNode value, Path inputs, String field, Kind kind) throws IOException
	{
		if (!value.path(field).isString() || !value.path(field).asString().equals(field))
			throw new IOException(field + " must name the archive entry " + field);
		return extracted(inputs, field, kind);
	}

	/**
	 * Resolves a field that must list the archive entries {@code <field>/0}, {@code <field>/1} and so on, in order.
	 *
	 * @param value   the manifest
	 * @param inputs  the extracted request
	 * @param field   the field
	 * @param kind    each entry's required type
	 * @param maximum the most entries
	 * @return the extracted entries, or an empty list when the field is absent
	 * @throws IOException if the field is not such a list, or an entry is missing or of the wrong type
	 */
	private static List<Path> namedEntries(JsonNode value, Path inputs, String field, Kind kind, int maximum)
		throws IOException
	{
		return namedEntries(value, inputs, field, kind, maximum, _ -> false);
	}

	/**
	 * Resolves a field that lists archive entries, as {@link #namedEntries(JsonNode, Path, String, Kind, int)} does,
	 * where the extraction left entries out.
	 *
	 * @param value   the manifest
	 * @param inputs  the extracted request
	 * @param field   the field
	 * @param kind    each entry's required type
	 * @param maximum the most entries
	 * @param omitted the test of the entries that the extraction left out
	 * @return the extracted entries, without each entry that was left out and of which nothing was extracted
	 * @throws IOException if the field is not such a list, or an entry is missing or of the wrong type
	 */
	private static List<Path> namedEntries(JsonNode value, Path inputs, String field, Kind kind, int maximum,
		Predicate<Path> omitted) throws IOException
	{
		if (!value.has(field))
			return List.of();
		JsonNode array = value.path(field);
		if (!array.isArray() || array.size() > maximum)
		{
			String bound = "";
			if (maximum != Integer.MAX_VALUE)
				bound = " of at most " + maximum;
			throw new IOException("Request requires an array" + bound + " of paths: " + field);
		}
		List<Path> paths = new ArrayList<>();
		for (int index = 0; index < array.size(); ++index)
		{
			JsonNode element = array.get(index);
			String expected = field + "/" + index;
			if (!element.isString() || !element.asString().equals(expected))
				throw new IOException("Request input must name its ordered archive entry: " + expected);
			// An entry that is left out still exists if a part of it is extracted
			if (omitted.test(Path.of(expected)) && Files.notExists(inputs.resolve(expected), LinkOption.NOFOLLOW_LINKS))
				continue;
			paths.add(extracted(inputs, expected, kind));
		}
		return paths;
	}

	/**
	 * Resolves an extracted entry and checks its type.
	 *
	 * @param inputs the extracted request
	 * @param name   the entry's name
	 * @param kind   its required type
	 * @return the entry
	 * @throws IOException if the entry is missing or of the wrong type
	 */
	private static Path extracted(Path inputs, String name, Kind kind) throws IOException
	{
		Path path = inputs.resolve(name);
		boolean directory = Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS);
		boolean file = Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS);
		boolean matches = switch (kind)
		{
			case DIRECTORY -> directory;
			case FILE -> file;
			case ANY -> directory || file;
		};
		if (!matches)
			throw new IOException("Request archive input is missing or has the wrong type: " + name);
		return path;
	}

	/**
	 * The type that a manifest field requires of its archive entry.
	 */
	private enum Kind
	{
		/**
		 * A directory.
		 */
		DIRECTORY,
		/**
		 * A regular file.
		 */
		FILE,
		/**
		 * A directory or a regular file.
		 */
		ANY
	}

	/**
	 * Packs a request's inputs into its archive.
	 */
	@FunctionalInterface
	private interface Contents
	{
		/**
		 * Packs the inputs.
		 *
		 * @param archive the archive
		 * @param budget  the request's cumulative limits
		 * @return the manifest, whose paths name the entries packed
		 * @throws IOException if an input cannot be packed
		 */
		ObjectNode write(TarArchiveOutputStream archive, Budget budget) throws IOException;
	}

	/**
	 * An extracted request made inside a nested session.
	 *
	 * @param harness              the selected harness
	 * @param project              the extracted project, or {@code null} for a request that resumes a session
	 * @param plugins              the extracted plugins
	 * @param prompts              the prompts' text in turn order
	 * @param model                the selected model
	 * @param effort               the selected effort
	 * @param sessionTranscripts   indicates whether native transcripts are requested
	 * @param installCat           indicates whether CAT is installed in the requested session's home
	 * @param extraPermissions     the writes and hosts that the requested session needs beyond its harness's
	 * @param streamed             indicates whether the request's records follow it, as {@link StreamedRequest}
	 *                             publishes them, instead of its prompts
	 * @param conversation         indicates whether the streamed records are a conversation's, whose session stays open
	 *                             after a turn fails
	 * @param workspace            the extracted workspace files, or empty if the request names none
	 * @param readOnlyEvidence     the extracted evidence files and directories that the session may read but not change
	 * @param deniedReads          the paths that the {@code --deny-read} of the requesting launch names, which the
	 *                             session may not read
	 * @param catDeniedReads       the paths that the {@code --cat-deny-read} of the requesting launch names, which the
	 *                             session may not read either
	 * @param instructionFiles     the instruction files that the session loads, or empty for its harness's default
	 * @param sessionRole          the role of the session, which its harness maps to its launch settings, or empty for
	 *                             the harness's defaults
	 * @param toolOutputTokenLimit the most tokens of one tool's output, or empty for its harness's default
	 * @param turnCopy             indicates whether the requester reads a copy of the session's project and initial
	 *                             project at the end of each turn that completes
	 * @param agent                the agent whose definition gives the session's model and effort, or empty if the
	 *                             request names them; only a request to a session's request server names one
	 * @param sessionRequests      how many sessions the requested session may request in turn; only a request to a
	 *                             session's request server names a number other than {@code 0}
	 * @param requestDepth         how many levels below the requested session's requests may request sessions in turn
	 * @param capacityWait         the most seconds that the requested session waits for capacity, or empty for the
	 *                             requester's choice
	 * @param maximumConcurrency   the most sessions that run at once, or empty for the requester's choice
	 * @param heldOut              indicates whether the session belongs to the held-out part, which runs in slots of
	 *                             its own; a request that does not say so is not held out
	 * @param resume               the harness session that the request resumes in a retained nested session, or empty for
	 *                             a request that starts a session; a request that resumes one has no {@code project}
	 * @param retainedTrialClaim   the required checkpoint of a guarded trial resume, or empty for another launch
	 * @param resultProjectLinks   the name of a project directory whose link declarations are needed in the result
	 * @param authentication       the requester's choice of the source home; only a request to a
	 *                             session's request server makes one, and a request that makes none chooses the
	 *                             runner's own home folder
	 * @param optimizerSession     indicates whether a prompt optimizer requests the session, which requires the
	 *                             requester to have a sandbox
	 * @param harnessHome          the absolute harness home that the session uses as its configuration folder, or empty
	 *                             for an isolated one; only a request to a session's request server names one
	 * @param stubDirectory        the directory of the workspace, relative to its root and written with {@code /}, whose
	 *                             programs the session puts first on its agent's command search path, or empty to keep
	 *                             the agent's command search path
	 * @param answerSchema         the JSON schema that the session's harness holds each final answer to, as JSON text, or
	 *                             empty if the answers follow no schema
	 * @param skipGitignored       indicates whether the session's copy of the project leaves out the files and folders
	 *                             that the project's Git ignore rules ignore; a request that does not say so keeps them
	 * @param pluginOriginals      the directory of each plugin's original files, in the order of {@code plugins}, or an
	 *                             empty list when the request names none
	 * @param projectBuiltPlugins  the names of the plugins whose copies in {@code plugins} CAT built for the trials of a
	 *                             plugin that the requester's project builds
	 * @param originalProject      the real folder that {@code project} was packed from, or empty if the request names
	 *                             none, as one that resumes a session does
	 * @param originalWorkspace    the real folder that {@code workspace} was packed from, or empty if the request names
	 *                             none
	 */
	record LaunchRequest(String harness, Path project, List<TrialPluginInput> plugins, List<String> prompts, String model,
		String effort, boolean sessionTranscripts, boolean installCat, ExtraPermissions extraPermissions,
		boolean streamed, boolean conversation, Optional<Path> workspace, List<Path> readOnlyEvidence,
		List<Path> deniedReads, List<Path> catDeniedReads, Optional<String> instructionFiles, Optional<String> sessionRole,
		Optional<Integer> toolOutputTokenLimit, boolean turnCopy, Optional<String> agent, int sessionRequests,
		int requestDepth,
		Optional<Integer> capacityWait, Optional<Integer> maximumConcurrency, boolean heldOut, Optional<String> resume,
		Optional<RetainedTrialClaim> retainedTrialClaim, Optional<Path> resultProjectLinks,
		AuthenticationOptions authentication, boolean optimizerSession, Optional<Path> harnessHome,
		Optional<String> stubDirectory, Optional<String> answerSchema, boolean skipGitignored,
		List<Path> pluginOriginals, List<String> projectBuiltPlugins, Optional<Path> originalProject,
		Optional<Path> originalWorkspace)
	{
	}

	/**
	 * Prevents construction.
	 */
	private RequestArchive()
	{
	}
}
