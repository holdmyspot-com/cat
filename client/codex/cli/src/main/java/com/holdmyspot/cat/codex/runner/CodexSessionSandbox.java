package com.holdmyspot.cat.codex.runner;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.codex.installer.CodexWindowsSandbox;
import com.holdmyspot.cat.codex.installer.CodexWriteGrants;
import com.holdmyspot.cat.codex.layout.CodexSystemFolder;
import com.holdmyspot.cat.common.BoundedInput;
import com.holdmyspot.cat.common.Platform;
import com.holdmyspot.cat.common.runner.policy.ChildPolicy;
import com.holdmyspot.cat.common.runner.policy.SessionRefusedException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.MissingNode;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * Decides whether a Codex configuration on native Windows selects a Windows sandbox implementation. Codex confines a
 * session in a sandbox on Linux, macOS and native Windows, where each of its implementations, {@code elevated},
 * {@code unelevated} and {@code mxc}, counts as a sandbox. A configuration that selects none makes Codex run the
 * session read-only and reject every command, so such a session is refused.
 */
public final class CodexSessionSandbox
{
	/**
	 * The most bytes of a Codex configuration or requirements file that CAT reads.
	 */
	private static final int MAXIMUM_FILE_BYTES = 1_048_576;
	/**
	 * The Windows implementation that cannot deny a read.
	 */
	private static final String UNELEVATED = "unelevated";
	/**
	 * The Windows implementation that denies a folder through an entry that its descendants inherit.
	 */
	private static final String ELEVATED = "elevated";

	/**
	 * Refuses a Codex session on native Windows whose effective configuration selects no Windows sandbox
	 * implementation, under which Codex runs the session read-only and rejects every command. The session's
	 * {@code [windows] sandbox} is the one of the configuration that it takes it from, or if that sets none, the
	 * machine-wide configuration's, unless the machine-wide managed configuration, on a platform that has one, sets it.
	 * The machine-wide requirements select {@code mxc} when they set {@code require_mxc}, and select an implementation
	 * that their {@code allowed_sandbox_implementations} lists when no configuration selects one. Any implementation
	 * that a configuration selects is accepted; Codex refuses a value that it does not know with its own reason.
	 *
	 * @param configuration the Codex configuration that the session takes its {@code [windows] sandbox} from, which
	 *                      may not exist
	 * @param system        the machine-wide folder, which holds the configuration layers and the requirements
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if the effective configuration selects no implementation, or if a file cannot be
	 *                                 parsed
	 * @throws IOException             if a file cannot be read, or the registry cannot tell which requirements file
	 *                                 Codex reads
	 */
	public static void requireSelectedImplementation(Path configuration, CodexSystemFolder system) throws IOException
	{
		requireThat(configuration, "configuration").isNotNull();
		requireThat(system, "system").isNotNull();
		JsonNode requirements = windowsTable(system.requirements());
		if (requirements.path("require_mxc").asBoolean(false))
			return;
		// The managed layer's value overrides the session's own, which overrides the machine-wide configuration's
		List<Path> layers = new ArrayList<>();
		system.managedConfig().ifPresent(layers::add);
		layers.add(configuration);
		layers.add(system.config());
		for (Path layer : layers)
		{
			if (!windowsTable(layer).path("sandbox").isMissingNode())
				return;
		}
		JsonNode allowed = requirements.path("allowed_sandbox_implementations");
		if (allowed.isArray() && !allowed.isEmpty())
			return;
		throw new SessionRefusedException("CAT does not start the session: no Codex configuration selects a Windows " +
			"sandbox implementation, so Codex would run the session read-only and reject every command. Add " +
			"[windows] sandbox = \"mxc\", which CAT recommends, \"elevated\" or \"unelevated\" to " + configuration +
			", then start the session again.");
	}

	/**
	 * Returns how the configuration that Codex runs commands under denies them reads. Codex's {@code unelevated} Windows
	 * implementation cannot deny a read and refuses a configuration that denies one, so commands that Codex runs in it
	 * are denied none. Its {@code elevated} implementation denies a folder through an entry that the folder's descendants
	 * inherit, and a denied ancestor of the commands' working folder makes them fail with error 267, so under it they are
	 * denied the entries beside the chain to their working folder. Under another implementation, one whose
	 * implementation CAT cannot tell, and off native Windows, they are denied their folders whole.
	 * <p>
	 * The implementation is the one that {@link CodexWindowsSandbox#implementation} reads from the asking session's
	 * selection, which the configuration carries as its own settings, under the machine-wide configuration, managed
	 * configuration and requirements.
	 * <p>
	 * Refuses commands that would be denied no read although the policy of the session that asks for them denies a
	 * read, whether or not the denied path exists, because they could read what the asking session cannot. So
	 * {@link ReadDenials#NONE} is returned only where the asking session is denied no read.
	 *
	 * @param platform      the platform that the commands run on
	 * @param selection     the asking session's settings that select the Windows sandbox implementation, by dotted
	 *                      setting name
	 * @param system        the machine-wide folder
	 * @param deniedToAsker the paths that the asking session's own policy denies reading
	 * @return how the commands are denied reads
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if the Windows sandbox implementation cannot deny a read and
	 *                                 {@code deniedToAsker} holds a path
	 */
	public static ReadDenials readDenials(Platform platform, Map<String, String> selection, CodexSystemFolder system,
		List<Path> deniedToAsker) throws SessionRefusedException
	{
		requireThat(platform, "platform").isNotNull();
		requireThat(selection, "selection").isNotNull();
		requireThat(system, "system").isNotNull();
		requireThat(deniedToAsker, "deniedToAsker").isNotNull();
		if (!platform.isWindows() || system.fallbackCause().isPresent())
			return ReadDenials.WHOLE_FOLDERS;
		List<String> overrides = new ArrayList<>();
		for (Map.Entry<String, String> setting : selection.entrySet())
			overrides.add(setting.getKey() + "=" + setting.getValue());
		// The commands' own configuration holds only the selection, so no other user configuration applies
		CodexWriteGrants.Launch launch = new CodexWriteGrants.Launch(overrides, Optional.empty(), Optional.empty(),
			false, List.of(), true);
		Optional<String> implementation = CodexWindowsSandbox.implementation(system, system.config(), launch);
		if (implementation.equals(Optional.of(ELEVATED)))
			return ReadDenials.BESIDE_THE_CHAIN;
		if (!implementation.equals(Optional.of(UNELEVATED)))
			return ReadDenials.WHOLE_FOLDERS;
		if (deniedToAsker.isEmpty())
			return ReadDenials.NONE;

		String count = "";
		if (deniedToAsker.size() > 1)
			count = " (one of " + deniedToAsker.size() + " such paths)";
		throw new SessionRefusedException("CAT does not run the commands: Codex's unelevated Windows sandbox cannot " +
			"deny a read, and the asking session is denied reading " + deniedToAsker.getFirst() + count + ", which the " +
			"commands could then read. Set [windows] sandbox = \"mxc\" or \"elevated\" in the Codex configuration, or " +
			"remove the read denials of the asking session, then try again.");
	}

	/**
	 * Returns how the configuration of a session that a launch starts or resumes denies its commands reads: as
	 * {@link #readDenials} returns it for the bound's selection and the asking session's read denials when the bound has
	 * a sandbox, and {@link ReadDenials#WHOLE_FOLDERS} when it has none. A denial that only the launch or CAT adds is no
	 * reason to refuse.
	 *
	 * @param platform the platform that the session runs on
	 * @param bound    the policy that bounds the launch
	 * @param system   the machine-wide folder
	 * @return how the session is denied reads
	 * @throws NullPointerException    if any of the arguments are null
	 * @throws SessionRefusedException if the session's Windows sandbox implementation cannot deny a read and
	 *                                 {@code bound} holds a read denial of the asking session's own policy
	 */
	public static ReadDenials launchReadDenials(Platform platform, ChildPolicy bound, CodexSystemFolder system)
		throws SessionRefusedException
	{
		requireThat(platform, "platform").isNotNull();
		requireThat(bound, "bound").isNotNull();
		requireThat(system, "system").isNotNull();
		if (!bound.sandboxed())
			return ReadDenials.WHOLE_FOLDERS;
		return readDenials(platform, bound.sandboxSelection(), system, bound.parentReadDenials());
	}

	/**
	 * How the configuration of a session denies its commands reads.
	 */
	public enum ReadDenials
	{
		/**
		 * The session is denied no read.
		 */
		NONE,
		/**
		 * The session is denied the existing entries beside the chain from a results folder to its working folder, and
		 * not the folders that hold the chain.
		 */
		BESIDE_THE_CHAIN,
		/**
		 * The session is denied each folder that its caller denies, and the results folder, as one path.
		 */
		WHOLE_FOLDERS
	}

	/**
	 * Returns the {@code [windows]} table of a Codex configuration or requirements file.
	 *
	 * @param file the file, which may not exist
	 * @return the table, or a missing node if the file or the table does not exist
	 * @throws SessionRefusedException if the file cannot be parsed
	 * @throws IOException             if the file cannot be read
	 */
	private static JsonNode windowsTable(Path file) throws IOException
	{
		if (!Files.isRegularFile(file))
			return MissingNode.getInstance();
		String text = BoundedInput.readUtf8(file, MAXIMUM_FILE_BYTES, "Codex configuration");
		try
		{
			return TomlMapper.builder().build().readTree(text).path("windows");
		}
		catch (JacksonException e)
		{
			throw new SessionRefusedException("CAT does not start the session: it cannot parse " + file + ", so it " +
				"cannot tell which Windows sandbox implementation Codex runs the session in. Fix the file, then start " +
				"the session again.", e);
		}
	}

	/**
	 * Prevents instantiation.
	 */
	private CodexSessionSandbox()
	{
	}
}
