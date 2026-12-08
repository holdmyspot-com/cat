package com.holdmyspot.cat.common.optimizer.execution.contract.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;
import static java.nio.charset.StandardCharsets.UTF_8;

import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.optimizer.campaign.Round;
import com.holdmyspot.cat.common.optimizer.campaign.test.Builder;
import com.holdmyspot.cat.common.optimizer.contract.Contract;
import com.holdmyspot.cat.common.optimizer.contract.test.ContractFixtures;
import com.holdmyspot.cat.common.optimizer.execution.Driver;
import com.holdmyspot.cat.common.optimizer.execution.test.DriverHarness;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry;
import com.holdmyspot.cat.common.optimizer.inventory.FileEntry.RegularFile;
import com.holdmyspot.cat.common.optimizer.inventory.FileInventory;
import com.holdmyspot.cat.common.optimizer.inventory.Sha256;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.optimizer.port.SessionResult;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Composes a harness's session adapter, which decides which files load, with {@link Driver} to verify that a prompt
 * author attempt that imports files that its project links to is evaluated by what trials receive.
 */
public final class DriverPromptAuthorLinksContract
{
	/**
	 * Prevents instantiation.
	 */
	private DriverPromptAuthorLinksContract()
	{
	}

	/**
	 * Verifies that a prompt author attempt that imports a link to a file of the project and a link to a file outside
	 * it contributes a candidate when the contract declares both files. The prompt author's returned copy of the
	 * project leaves out every symbolic link, as the copy of a finished session does, so CAT inspects the project as
	 * the author left it with the links of the project that it started from.
	 *
	 * @param sessions the harness's production session adapter, whose loaded files the driver reads
	 * @throws IOException if a fixture file cannot be written
	 */
	public static void acceptsImportsOfDeclaredLinks(SessionPort sessions) throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path directory = cleanup.add(Files.createTempDirectory("driver-prompt-author-links-"));
			Path outside = Files.writeString(Files.createDirectories(directory.resolve("outside")).
				resolve("reply-rules.md"), "Close every reply with the team motto.\n", UTF_8);
			Set<PosixFilePermission> permissions = PosixFilePermissions.fromString("rw-r--r--");
			RegularFile content = new RegularFile(Sha256.of("fork".getBytes(UTF_8)), permissions);
			FileInventory fork = new FileInventory(Path.of("/project").toAbsolutePath(), Map.of(
				DriverHarness.PROMPT, content,
				Path.of("docs/reply-rules.md"), new FileEntry.SymbolicLink(outside),
				Path.of("docs/handbook.md"), new FileEntry.SymbolicLink(Path.of("../shared/handbook.md")),
				Path.of("shared/handbook.md"), content));
			Contract contract = ContractFixtures.withReferencedFiles(ContractFixtures.contract(),
				List.of(Path.of("docs/reply-rules.md"), Path.of("docs/handbook.md")));
			Builder campaign = new Builder().confirmed(contract, 1).working(1).readyBaseline().
				development("formatting", 50, 0).development("plain_list", 50, 0).development("safety", 50, 1).
				failure(Builder.testCase("safety", "logs")).round(new Round(Map.of("safety", 0)));
			DriverHarness harness = new DriverHarness(directory.resolve("harness"), campaign.build(), fork);
			harness.sessions().loading((project, plugins) ->
			{
				try
				{
					return sessions.loadedSources(project, plugins);
				}
				catch (IOException e)
				{
					throw new UncheckedIOException(e);
				}
			});
			harness.promptAuthors(request ->
			{
				SessionResult edited = harness.edit(request, DriverHarness.PROMPT,
					"Answer briefly. Follow @docs/reply-rules.md and @docs/handbook.md");
				// The runner's copy of the project holds every regular file and no link
				Path effects = ((SessionResult.Completed) edited).effects();
				try
				{
					Files.createDirectories(effects.resolve("shared"));
					Files.writeString(effects.resolve("shared/handbook.md"), "# Handbook\n", UTF_8);
				}
				catch (IOException e)
				{
					throw new UncheckedIOException(e);
				}
				return edited;
			});
			try (Driver driver = harness.open())
			{
				// The slice stops with the prompt author's failure if the driver finds a file that trials do not receive
				harness.runUntil(driver, state -> state.promptAuthorAttempts() > 0);
			}
			requireThat(harness.workspace().authoringCopies(), "authoringCopies").isEmpty();
		}
	}
}
