package com.holdmyspot.cat.common.optimizer.cli.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.InstalledCopies;
import com.holdmyspot.cat.common.TemporaryDirectories;
import com.holdmyspot.cat.common.fakes.test.Yielding;
import com.holdmyspot.cat.common.optimizer.adapter.Bridge;
import com.holdmyspot.cat.common.optimizer.adapter.RunnerSessions;
import com.holdmyspot.cat.common.optimizer.campaign.Harness;
import com.holdmyspot.cat.common.optimizer.cli.CommandRefusedException;
import com.holdmyspot.cat.common.optimizer.cli.MainOptimizerCommandScope;
import com.holdmyspot.cat.common.optimizer.port.HostInterruptSignal;
import com.holdmyspot.cat.common.optimizer.port.ProfileInventory;
import com.holdmyspot.cat.common.optimizer.port.SessionPort;
import com.holdmyspot.cat.common.runner.AuthenticationOptions;
import com.holdmyspot.cat.common.runner.HarnessMarkers;
import com.holdmyspot.cat.common.runner.SessionRequestAccess;
import com.holdmyspot.cat.common.test.SessionHarnesses;
import com.holdmyspot.cat.common.test.SessionRecords;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Tests {@link MainOptimizerCommandScope}: the session directory that a command opens, and the retained-trial
 * preflight, which is the check of whether a command of a nested session, which may not start another session, can ask
 * about trials that its caller's request server retains.
 */
public final class MainOptimizerCommandScopeTest
{
	/**
	 * Creates the test.
	 */
	public MainOptimizerCommandScopeTest()
	{
	}

	/**
	 * Verifies that a command that opens the session's directory reports the link that it removed from it.
	 *
	 * @throws CommandRefusedException if the command is refused
	 * @throws IOException             if the test filesystem cannot be used
	 */
	@Test
	public void namesRemovedLink() throws CommandRefusedException, IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("optimizer-scope")).toRealPath();
			Path project = Files.createDirectory(root.resolve("project"));
			String sessionId = "ff46b68a-55dd-4224-89aa-065d419b8827";
			SessionRecords.write(SessionHarnesses.HARNESS_A, root.resolve("configuration"), sessionId, project);
			Path outside = Files.createDirectory(root.resolve("outside"));
			Path directory = Files.createDirectories(project.resolve(".cat/sessions").resolve(sessionId));
			Path link = Files.createSymbolicLink(directory.resolve("temp"), outside);
			List<String> notices = new ArrayList<>();

			try (NestedSessionScope scope = new NestedSessionScope(root,
				Map.of(SessionHarnesses.HARNESS_A.sessionVariable(), sessionId), notices::add))
			{
				scope.openSession();
			}

			requireThat(notices.toString(), "notices").contains("CAT removed a link at " + link);
		}
	}

	/**
	 * Verifies that a command of a nested session from which the request server withheld its caller's session requests
	 * gets no status lookup of retained trials, while a command of a nested session that spent its requests gets one.
	 *
	 * @throws IOException if the nested session's limits cannot be written or read
	 */
	@Test
	public void offersNoLookupForWithheldRequests() throws IOException
	{
		try (TemporaryDirectories cleanup = new TemporaryDirectories())
		{
			Path root = cleanup.add(Files.createTempDirectory("optimizer-scope")).toRealPath();
			Path limits = Files.createDirectory(root.resolve("responses")).resolve(SessionRequestAccess.LIMITS_FILE);
			// The reason as a runner writes it, which the reader recognizes by its wording
			String withheldReason = "this nested session allows no further sessions: CAT withheld the session requests " +
				"that its caller allows with --session-requests. A Codex session that this nested session requested would " +
				"run programs outside its caller's sandbox, and the check of those programs for its caller failed: the " +
				"codex program is writable";
			try (NestedSessionScope scope = new NestedSessionScope(root,
				Map.of(SessionRequestAccess.REQUESTS_VARIABLE, root.resolve("requests").toString()), _ -> {}))
			{
				// The lookup that spent requests get shows that the scope reads this limits file
				Files.writeString(limits, """
					{"format_version": 1, "requests_allowed": 1, "requests_used": 1}""");
				requireThat(scope.offersRetainedTrialLookup(), "lookupForSpentRequests").isTrue();

				Files.writeString(limits, """
					{"format_version": 1, "requests_allowed": 0, "requests_used": 0, "withheld_requests_reason": "%s"}""".
					formatted(withheldReason));
				requireThat(scope.offersRetainedTrialLookup(), "lookupForWithheldRequests").isFalse();
			}
		}
	}

	/**
	 * The command scope of a Claude Code session, whose retained-trial preflight and session directory the test can
	 * reach. Every other operation that a harness supplies throws {@code AssertionError}, because neither uses them.
	 */
	private static final class NestedSessionScope extends MainOptimizerCommandScope
	{
		/**
		 * The test's directory.
		 */
		private final Path root;

		/**
		 * Creates the scope.
		 *
		 * @param root        the test's directory, which holds the harness's configuration directory,
		 *                    {@code configuration}, and serves as the working directory
		 * @param environment the command's environment
		 * @param linkNotices receives the notice about links that opening the session directory removes
		 * @throws NullPointerException if any argument is null
		 */
		NestedSessionScope(Path root, Map<String, String> environment, Consumer<String> linkNotices)
		{
			super(Harness.CLAUDE, _ -> Optional.empty(), SessionHarnesses.HARNESS_A, new HarnessMarkers(List.of()),
				environment, root.resolve("configuration"), root, List.of(), Yielding.waiting(), AuthenticationOptions.DEFAULT,
				linkNotices);
			this.root = root;
		}

		@Override
		public Path home()
		{
			return root.resolve("home");
		}

		@Override
		public HostInterruptSignal interrupts()
		{
			throw unusedByPreflight();
		}

		@Override
		public ProfileInventory profiles()
		{
			throw unusedByPreflight();
		}

		@Override
		public SessionPort sessions()
		{
			throw unusedByPreflight();
		}

		@Override
		protected SessionPort harnessSessions(RunnerSessions.Settings settings, Bridge bridge)
		{
			throw unusedByPreflight();
		}

		@Override
		protected Path plugin()
		{
			throw unusedByPreflight();
		}

		@Override
		protected InstalledCopies installedCopies()
		{
			throw unusedByPreflight();
		}

		@Override
		protected Optional<String> userLoaderSettings()
		{
			throw unusedByPreflight();
		}

		@Override
		protected void validatePrograms()
		{
			throw unusedByPreflight();
		}

		/**
		 * Opens the CAT session directory of the session that runs the command, as a command that needs it does.
		 *
		 * @throws CommandRefusedException if the command is refused
		 * @throws IOException             if the directory cannot be opened
		 */
		void openSession() throws CommandRefusedException, IOException
		{
			openSessionDirectory();
		}

		/**
		 * Indicates whether the preflight offers a status lookup of retained trials.
		 *
		 * @return {@code true} if it offers one
		 * @throws IOException if the nested session's limits cannot be read
		 */
		boolean offersRetainedTrialLookup() throws IOException
		{
			return retainedTrialPreflight().isPresent();
		}

		/**
		 * Creates the failure of an operation that the preflight does not use.
		 *
		 * @return the failure
		 */
		private static AssertionError unusedByPreflight()
		{
			return new AssertionError("The test uses no other operation of the harness");
		}
	}
}
