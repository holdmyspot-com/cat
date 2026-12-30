package com.holdmyspot.cat.common.runner.policy.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.TestJvmScope;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.ParentWrites;
import com.holdmyspot.cat.common.runner.policy.PolicyBoundFile;
import com.holdmyspot.cat.common.runner.policy.RunnerInputFile;
import com.holdmyspot.cat.common.runner.policy.WriteUncertainty;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests that a child's policy reaches its runner unchanged through its {@link PolicyBoundFile}, and that the runner
 * refuses a file that is not exactly such a document.
 */
public final class PolicyBoundFileTest
{
	// The first root of the file system, as JSON text, so that the paths below are absolute on every platform
	private static final String ROOT = FileSystems.getDefault().getRootDirectories().iterator().next().toString().
		replace("\\", "\\\\");
	private static final String SESSION = "\"" + ROOT + "session\"";
	private static final String SECRET = "\"" + ROOT + "secret\"";
	private static final String OTHER = "\"" + ROOT + "other\"";
	private static final String PARENT_WRITES = """
		,"parent_writes":[{"write_roots":[@OTHER@],"write_denials":[],"protected_sources":[],\
		"write_uncertainties":["may_write_more"]}]""".replace("@OTHER@", OTHER);
	private static final String VALID = """
		{"format_version":5,"confining_session_folders":[@SESSION@],"sandboxed":true,"write_roots":[@SESSION@],\
		"write_denials":[],"read_denials":[@SECRET@],\
		"parent_read_denials":[@SECRET@],"read_reallowances":[],"parent_read_reallowances":[],\
		"hosts":["model.example"],"allow_local_binding":false,"sandbox_selection":{}@PARENT_WRITES@}""".
		replace("@SESSION@", SESSION).replace("@SECRET@", SECRET).replace("@PARENT_WRITES@", PARENT_WRITES);
	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public PolicyBoundFileTest()
	{
	}

	/**
	 * Verifies that the policy that a launcher writes is the policy that its runner reads.
	 *
	 * @throws IOException if the file cannot be written or read
	 */
	@Test
	public void runnerReadsWrittenPolicy() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "policy-bound-"));
			ChildPolicy policy = new ChildPolicy(List.of(root.resolve("session"), root.resolve("cache")),
				List.of(root.resolve("session/protected")), List.of(root.resolve("secret")),
				List.of(root.resolve("secret/shared")), Set.of("model.example", "localhost"), true);
			List<String> arguments = PolicyBoundFile.boundArguments(json, List.of(), root, policy);

			requireThat(read(root.resolve(PolicyBoundFile.FILE_NAME), arguments), "read").isEqualTo(policy);
		}
	}

	/**
	 * Verifies that a bound carries the folders that confine the child's reads, so that the checks of the runner that
	 * reads it refuse other sessions' folders.
	 *
	 * @throws IOException if the file cannot be written or read
	 */
	@Test
	public void runnerReadsConfinement() throws IOException
	{
		// Requirement: R-I261
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "policy-bound-"));
			ChildPolicy policy = new ChildPolicy(List.of(root.resolve("session")), List.of(), List.of(), List.of(),
				Set.of("model.example"), false).confinedTo(List.of(root.resolve("session")));
			List<String> arguments = PolicyBoundFile.boundArguments(json, List.of(), root, policy);

			requireThat(read(root.resolve(PolicyBoundFile.FILE_NAME), arguments), "read").isEqualTo(policy);
		}
	}

	/**
	 * Verifies that a bound says whether the parent's sandbox is on, and carries the parent's selection of its
	 * harness's sandbox, so that the runner gives the child the parent's type of sandbox.
	 *
	 * @throws IOException if the file cannot be written or read
	 */
	@Test
	public void runnerReadsParentsSandboxType() throws IOException
	{
		// Requirement: R-I42
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "policy-bound-"));
			ChildPolicy sandboxed = new ChildPolicy(List.of(root.resolve("session")), List.of(), List.of(), List.of(),
				Set.of("model.example"), false).withSandboxSelection(Map.of("windows.sandbox", "elevated",
					"features.prefer_mxc", "true"));
			ChildPolicy unsandboxed = new ChildPolicy(List.of(root.resolve("session")), List.of(), List.of(),
				List.of(), Set.of("model.example"), false).unsandboxed();
			for (ChildPolicy policy : List.of(sandboxed, unsandboxed))
			{
				// Each bound goes into its own directory, because a bound is written only where no file exists
				Path directory = root.resolve("sandboxed-" + policy.sandboxed());
				List<String> arguments = PolicyBoundFile.boundArguments(json, List.of(), directory, policy);

				ChildPolicy read = read(directory.resolve(PolicyBoundFile.FILE_NAME), arguments);
				requireThat(read, "read").isEqualTo(policy);
				requireThat(read.sandboxed(), "sandboxed").isEqualTo(policy.sandboxed());
			}
		}
	}

	/**
	 * Verifies that a bound carries what the commands above the child's session may write, so that the runner can tell
	 * which programs they could have replaced.
	 *
	 * @throws IOException if the file cannot be written or read
	 */
	@Test
	public void runnerReadsParentWrites() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "policy-bound-"));
			ChildPolicy policy = new ChildPolicy(List.of(root.resolve("session")), List.of(), List.of(), List.of(),
				Set.of("model.example"), false).withParentWrites(List.of(
					new ParentWrites(List.of(root.resolve("project")), List.of(root.resolve("project/denied")),
						List.of(root.resolve("project/settings")), Set.of(WriteUncertainty.MAY_WRITE_MORE,
							WriteUncertainty.MAY_WRITE_LESS)),
					new ParentWrites(List.of(), List.of(), List.of(), Set.of())));
			List<String> arguments = PolicyBoundFile.boundArguments(json, List.of(), root, policy);

			requireThat(read(root.resolve(PolicyBoundFile.FILE_NAME), arguments), "read").isEqualTo(policy);
		}
	}

	/**
	 * Supplies documents that are not policy bounds, each with a word that the refusal names.
	 *
	 * @return the document and the word
	 */
	@DataProvider
	public Object[][] invalidDocuments()
	{
		return new Object[][]
			{
				{"[]", "object"},
				{"{", "JSON"},
				{VALID.replace("\"format_version\":5", "\"format_version\":1"), "format_version"},
				// The version that had no parent_read_denials, whatever else the document holds
				{VALID.replace("\"format_version\":5", "\"format_version\":2"), "format_version"},
				// The version that had no parent_writes
				{VALID.replace("\"format_version\":5", "\"format_version\":3"), "format_version"},
				// The version that had no confining_session_folders
				{VALID.replace("\"format_version\":5", "\"format_version\":4"), "format_version"},
				{VALID.replace("\"confining_session_folders\":[" + SESSION + "],", ""), "confining_session_folders"},
				{VALID.replace("\"confining_session_folders\":[" + SESSION, "\"confining_session_folders\":[\"session\""),
					"absolute"},
				{VALID.replace(PARENT_WRITES, ""), "parent_writes"},
				{VALID.replace(PARENT_WRITES, ",\"parent_writes\":{}"), "parent_writes"},
				{VALID.replace(PARENT_WRITES, ",\"parent_writes\":[1]"), "parent_writes"},
				{VALID.replace("\"protected_sources\":[],", ""), "protected_sources"},
				{VALID.replace("\"protected_sources\":[],", "\"protected_sources\":[],\"extra\":1,"), "extra"},
				{VALID.replace("may_write_more", "may_write_anything"), "may_write_anything"},
				{VALID.replace(OTHER, "\"other\""), "absolute"},
				{VALID.replace("\"parent_read_denials\":[" + SECRET + "],", ""), "parent_read_denials"},
				{VALID.replace("\"parent_read_reallowances\":[],", ""), "parent_read_reallowances"},
				// A parent read denial that is no read denial
				{VALID.replace("\"parent_read_denials\":[" + SECRET + "]", "\"parent_read_denials\":[" + OTHER + "]"),
					"parentReadDenials"},
				{VALID.replace("\"sandboxed\":true,", ""), "sandboxed"},
				{VALID.replace("\"sandboxed\":true", "\"sandboxed\":\"yes\""), "sandboxed"},
				{VALID.replace("\"sandbox_selection\":{}", "\"sandbox_selection\":{\"windows.sandbox\":1}"),
					"sandbox_selection"},
				{VALID.replace(",\"allow_local_binding\":false", ""), "allow_local_binding"},
				{VALID.substring(0, VALID.length() - 1) + ",\"extra\":1}", "extra"},
				{VALID.replace(SESSION, "\"session\""), "absolute"},
				{VALID.replace("[\"model.example\"]", "[1]"), "hosts"},
				{VALID.replace("\"write_roots\":[" + SESSION + "]", "\"write_roots\":[]"), "writeRoots"},
				{VALID.replace("false,", "\"no\","), "allow_local_binding"}
			};
	}

	/**
	 * Verifies that a runner refuses a file that is not a version 5 policy bound with exactly its fields, naming what
	 * is wrong.
	 *
	 * @param document the file's content
	 * @param word     a word that the refusal names
	 * @throws IOException if the file cannot be written
	 */
	@Test(dataProvider = "invalidDocuments")
	public void refusesInvalidDocument(String document, String word) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "policy-bound-"));
			Path file = Files.writeString(root.resolve(PolicyBoundFile.FILE_NAME), document);
			try
			{
				PolicyBoundFile.read(json, file, Sha256.of(Files.readAllBytes(file)).hex());
				throw new AssertionError("The document was read: " + document);
			}
			catch (IOException e)
			{
				requireThat(e.getMessage(), "message").contains(word).contains(file.toString());
			}
		}
	}

	/**
	 * Verifies that the runner of a bounded session bounds each session that the bounded session requests by the
	 * bounded session's own policy, in a file that the requested session's runner is told about, so that the requested
	 * session keeps every write that the bounded session may make, such as a shared cache outside its results folder,
	 * and gets nothing wider.
	 *
	 * @throws IOException if the files cannot be written or read
	 */
	@Test
	public void requestedSessionGetsRequestingPolicy() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "policy-bound-")).toRealPath();
			Path sessionFolder = Files.createDirectory(root.resolve("session"));
			Path cache = Files.createDirectory(root.resolve("cache"));
			Path secret = Files.createDirectory(root.resolve("secret"));
			Path requestedRoot = Files.createDirectories(root.resolve("requested/results"));
			Path directory = Files.createDirectories(root.resolve("requested/response"));
			ChildPolicy policy = new ChildPolicy(List.of(sessionFolder, cache), List.of(), List.of(secret), List.of(),
				Set.of("model.example"), false);
			List<String> arguments = List.of("--results", requestedRoot.toString(), "--model", "model-a");

			List<String> bounded = PolicyBoundFile.boundArguments(json, arguments, directory, policy);

			Path file = directory.resolve(PolicyBoundFile.FILE_NAME);
			requireThat(bounded, "bounded").isEqualTo(List.of("--results", requestedRoot.toString(), "--model",
				"model-a", PolicyBoundFile.OPTION, file.toString(), RunnerInputFile.digestOption(PolicyBoundFile.OPTION),
				Sha256.of(Files.readAllBytes(file)).hex()));
			requireThat(read(file, bounded), "bound").isEqualTo(policy);
		}
	}

	/**
	 * Verifies that the bound of a session that a bounded session requests records what the bounded session's commands
	 * may write, so that the requested session's launch runs no program that they could have replaced.
	 *
	 * @throws IOException if the files cannot be written or read
	 */
	@Test
	public void requestedSessionRecordsRequesterWrites() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories();
			TestJvmScope jvm = new TestJvmScope())
		{
			Path root = cleanup.add(Files.createTempDirectory(jvm.temporaryDirectory(), "policy-bound-"));
			ChildPolicy requester = new ChildPolicy(List.of(root.resolve("session")), List.of(), List.of(), List.of(),
				Set.of("model.example"), false);

			List<String> arguments = PolicyBoundFile.requestedArguments(json, List.of(), root, requester);

			requireThat(read(root.resolve(PolicyBoundFile.FILE_NAME), arguments).parentWrites(), "parentWrites").
				isEqualTo(List.of(new ParentWrites(List.of(root.resolve("session")), List.of(), List.of(), Set.of())));
			requireThat(PolicyBoundFile.requestedArguments(json, List.of(), root, null), "withoutRequester").isEmpty();
		}
	}

	/**
	 * Reads a policy bound as its runner does.
	 *
	 * @param file      the bound's file
	 * @param arguments the arguments that the runner was given
	 * @return the policy
	 * @throws IOException if the file cannot be read
	 */
	private ChildPolicy read(Path file, List<String> arguments) throws IOException
	{
		String digest = RunnerInputFile.digest(arguments.toArray(String[]::new), PolicyBoundFile.OPTION).orElseThrow();
		return PolicyBoundFile.read(json, file, digest);
	}
}
