package com.holdmyspot.cat.common.optimizer.port;

import com.holdmyspot.cat.common.optimizer.contract.CapabilityRanking;
import com.holdmyspot.cat.common.optimizer.contract.ProfileCatalog;
import com.holdmyspot.cat.common.optimizer.contract.TrialProfile;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

/**
 * Lists the current harness's trial profiles with their source, and reads the profile that a prompt file binds.
 * <p>
 * A file binds a profile only through a field that its harness applies whenever it runs the file: {@code model} and
 * {@code effort} in Claude skill and subagent frontmatter, where {@code inherit} binds nothing, and {@code model} and
 * {@code model_reasoning_effort} in a Codex custom agent's TOML. Every other file binds nothing.
 */
public interface ProfileInventory
{
	/**
	 * The installed agent definitions of CAT's cheaper implementer tiers, cheapest first. The profiles that they bind
	 * are the candidates for a prompt test's development judge.
	 */
	List<String> CANDIDATE_AGENTS = List.of("executor-low", "executor-medium", "executor-high");

	/**
	 * Returns the harness's profile inventory: every model that it offers the user, each with every reasoning effort
	 * that the model accepts.
	 *
	 * @return the inventory and its source
	 * @throws IOException if the inventory cannot be read
	 */
	ProfileCatalog inventory() throws IOException;

	/**
	 * Returns the capability ranking of the harness's model families that CAT ships, taken from the vendor's
	 * published model documentation.
	 *
	 * @return the ranking, whose source names the documentation's address and the date it was read
	 * @throws IOException if the ranking cannot be read
	 */
	CapabilityRanking ranking() throws IOException;

	/**
	 * Indicates whether the harness reads a profile binding from a file at a path.
	 *
	 * @param path the file's path, relative to the project or absolute
	 * @return {@code true} if the file is a Claude skill or subagent, or a Codex custom agent
	 * @throws NullPointerException if {@code path} is null
	 */
	boolean canBind(Path path);

	/**
	 * Reads the profile that a binding file binds.
	 *
	 * @param content the content of a file for which {@link #canBind(Path)} returns {@code true}
	 * @return the bound dimensions; an empty dimension is left open, and {@link TrialProfile#UNBOUND} if the
	 *   file binds nothing
	 * @throws NullPointerException if {@code content} is null
	 */
	TrialProfile binding(String content);

	/**
	 * Indicates whether the harness accepts a model in a trial profile.
	 *
	 * @param model the model's name
	 * @return {@code true} if the harness runs trials and sessions under the model
	 * @throws NullPointerException if {@code model} is null
	 */
	boolean supportsModel(String model);

	/**
	 * Returns the harness's frozen judge profile.
	 *
	 * @return the frozen judge profile
	 * @throws IOException if the profile cannot be read
	 */
	TrialProfile roleProfile() throws IOException;

	/**
	 * Returns the configured profiles for optimizer support roles. Trials and judges carry their own profiles.
	 *
	 * @return support profiles by session role
	 */
	default Map<SessionRole, TrialProfile> supportProfiles()
	{
		return Map.of();
	}

	/**
	 * Returns the profile for reviewing assertion definitions. Assertion examples still use the frozen judge.
	 *
	 * @return the assertion review profile
	 * @throws IOException if the profile cannot be read
	 */
	default TrialProfile assertionReviewProfile() throws IOException
	{
		return roleProfile();
	}

	/**
	 * Returns the candidates for a prompt test's development judge: the profiles that the installed definitions of
	 * CAT's cheaper implementer tiers, {@link #CANDIDATE_AGENTS}, bind, cheapest tier first. A profile that an earlier
	 * tier already binds, and a profile equal to the {@link #roleProfile() role profile}, appear no more than once and
	 * not at all, respectively.
	 *
	 * @return the candidate profiles, empty if the cheaper tiers bind only the role profile
	 * @throws IOException if an installed agent definition is missing or binds no profile
	 */
	List<TrialProfile> candidateAssertionEvaluatorProfiles() throws IOException;

	/**
	 * Returns the number of bytes of each tool output that a trial of a profile receives whole; the harness shortens
	 * a longer output before the model receives it.
	 *
	 * @param profile the trial profile, whose tool-output token limit applies when it has one
	 * @return the number of bytes, or empty if the harness's limit is not known
	 * @throws NullPointerException if {@code profile} is null
	 */
	OptionalLong toolOutputBytes(TrialProfile profile);
}
