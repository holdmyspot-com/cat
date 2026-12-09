package com.holdmyspot.cat.common.optimizer.campaign;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.runner.policy.ExtraPermissions;
import java.nio.file.Path;
import java.util.OptionalLong;
import java.util.Set;

/**
 * A campaign's identity, project and prompt target, the user's goal for the target, the extra permissions that the
 * user asked for the campaign's sessions, starting harness, evaluation harnesses, and lifecycle state.
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe.
 *
 * @param id                  the campaign's identity
 * @param root                the canonical project root
 * @param target              the canonical path of the prompt file or prompt system
 * @param harness             the harness that started and owns the campaign
 * @param lifecycle           indicates whether the campaign is active, cancelled, closed or finished
 * @param goal                the user's goal for the target, or {@code null} if the user stated no goal
 * @param extraPermissions    the writes and hosts that every session of the campaign needs beyond its own, as the
 *   user named them when the campaign started, or {@link ExtraPermissions#NONE}
 * @param evaluationHarnesses the nonempty set of harnesses that evaluate the target
 * @param auditSeed           the seed that draws which trials the audits of the campaign's assertion evaluators cover,
 *   or empty if the campaign has not drawn one yet
 */
public record Header(String id, Path root, Path target, Harness harness, Lifecycle lifecycle, String goal,
	ExtraPermissions extraPermissions, Set<Harness> evaluationHarnesses, OptionalLong auditSeed)
{
	/**
	 * Creates a header.
	 *
	 * @param id                  the campaign's identity
	 * @param root                the canonical project root
	 * @param target              the canonical path of the prompt file or prompt system
	 * @param harness             the harness that started and owns the campaign
	 * @param lifecycle           whether the campaign is active, cancelled, closed or finished
	 * @param goal                the user's goal for the target, or {@code null} if the user stated no goal
	 * @param extraPermissions    the writes and hosts that every session of the campaign needs beyond its own
	 * @param evaluationHarnesses the harnesses that evaluate the target
	 * @param auditSeed           the seed that draws which trials the audits cover, or empty if none was drawn yet
	 * @throws NullPointerException     if any argument other than {@code goal} is null or a harness is null
	 * @throws IllegalArgumentException if {@code id} or {@code goal} are blank or there are no harnesses
	 */
	public Header
	{
		requireThat(id, "id").isNotBlank();
		requireThat(root, "root").isNotNull();
		requireThat(target, "target").isNotNull();
		requireThat(harness, "harness").isNotNull();
		requireThat(lifecycle, "lifecycle").isNotNull();
		requireThat(extraPermissions, "extraPermissions").isNotNull();
		if (goal != null)
			requireThat(goal, "goal").isNotBlank();
		requireThat(evaluationHarnesses, "evaluationHarnesses").isNotEmpty();
		requireThat(auditSeed, "auditSeed").isNotNull();
		evaluationHarnesses = Set.copyOf(evaluationHarnesses);
	}

	/**
	 * Creates a header of a campaign that has not drawn an audit seed.
	 *
	 * @param id                  the campaign's identity
	 * @param root                the canonical project root
	 * @param target              the canonical path of the prompt file or prompt system
	 * @param harness             the harness that started and owns the campaign
	 * @param lifecycle           whether the campaign is active, cancelled, closed or finished
	 * @param goal                the user's goal for the target, or {@code null} if the user stated no goal
	 * @param extraPermissions    the writes and hosts that every session of the campaign needs beyond its own
	 * @param evaluationHarnesses the harnesses that evaluate the target
	 * @throws NullPointerException     if any argument other than {@code goal} is null or a harness is null
	 * @throws IllegalArgumentException if {@code id} or {@code goal} are blank or there are no harnesses
	 */
	public Header(String id, Path root, Path target, Harness harness, Lifecycle lifecycle, String goal,
		ExtraPermissions extraPermissions, Set<Harness> evaluationHarnesses)
	{
		this(id, root, target, harness, lifecycle, goal, extraPermissions, evaluationHarnesses, OptionalLong.empty());
	}

	/**
	 * Creates a campaign whose starting harness evaluates the target.
	 *
	 * @param id               the campaign's identity
	 * @param root             the canonical project root
	 * @param target           the canonical path of the prompt file or prompt system
	 * @param harness          the harness that started, owns, and evaluates the campaign
	 * @param lifecycle        whether the campaign is active, cancelled, closed or finished
	 * @param goal             the user's goal for the target, or {@code null} if the user stated no goal
	 * @param extraPermissions the writes and hosts that every session of the campaign needs beyond its own
	 * @throws NullPointerException     if any argument other than {@code goal} is null
	 * @throws IllegalArgumentException if {@code id} or {@code goal} are blank
	 */
	public Header(String id, Path root, Path target, Harness harness, Lifecycle lifecycle, String goal,
		ExtraPermissions extraPermissions)
	{
		this(id, root, target, harness, lifecycle, goal, extraPermissions, Set.of(harness));
	}

	/**
	 * Creates a header for a campaign whose sessions need no extra permissions.
	 *
	 * @param id the campaign's identity
	 * @param root the canonical project root
	 * @param target the canonical path of the prompt file or prompt system
	 * @param harness the harness that started the campaign
	 * @param lifecycle indicates whether the campaign is active, cancelled, closed or finished
	 * @param goal what the user wants the target to achieve, in the user's own words, or {@code null} if the user
	 *   stated no goal
	 * @throws NullPointerException if any argument other than {@code goal} is null
	 * @throws IllegalArgumentException if {@code id} or {@code goal} are blank
	 */
	public Header(String id, Path root, Path target, Harness harness, Lifecycle lifecycle, String goal)
	{
		this(id, root, target, harness, lifecycle, goal, ExtraPermissions.NONE);
	}

	/**
	 * Creates a header for a campaign whose user stated no goal.
	 *
	 * @param id the campaign's identity
	 * @param root the canonical project root
	 * @param target the canonical path of the prompt file or prompt system
	 * @param harness the harness that started the campaign
	 * @param lifecycle indicates whether the campaign is active, cancelled, closed or finished
	 * @throws NullPointerException if any argument is null
	 * @throws IllegalArgumentException if {@code id} is blank
	 */
	public Header(String id, Path root, Path target, Harness harness, Lifecycle lifecycle)
	{
		this(id, root, target, harness, lifecycle, null);
	}

	/**
	 * Returns this header with another lifecycle state.
	 *
	 * @param state the new state
	 * @return the updated header
	 * @throws NullPointerException if {@code state} is null
	 */
	public Header withLifecycle(Lifecycle state)
	{
		return new Header(id, root, target, harness, state, goal, extraPermissions, evaluationHarnesses, auditSeed);
	}

	/**
	 * Returns this header with the seed that draws which trials the audits cover.
	 *
	 * @param seed the seed
	 * @return the updated header
	 * @throws IllegalStateException if the header already holds an audit seed, which a campaign draws once
	 */
	public Header withAuditSeed(long seed)
	{
		if (auditSeed.isPresent())
			throw new IllegalStateException("The campaign already drew its audit seed");
		return new Header(id, root, target, harness, lifecycle, goal, extraPermissions, evaluationHarnesses,
			OptionalLong.of(seed));
	}
}
