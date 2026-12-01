package com.holdmyspot.cat.common.installer.activation;

import java.util.List;

/**
 * What a harness tells the user about the review of CAT's hooks after install: the prompt that the harness will
 * show, which is expected, and the problems that make the harness ask when the user might not expect it.
 *
 * @param notices  the sentences that tell the user which hooks the harness will ask them to review, which is normal
 *                 behaviour and not a problem
 * @param warnings the sentences that tell the user that CAT could not ask the harness for the hashes of its hooks, or
 *                 that the harness did not list a hook as CAT trusts it, so the harness may ask for a review that the
 *                 user does not expect
 */
public record HookTrustSentences(List<String> notices, List<String> warnings)
{
	/**
	 * The sentences of a harness that runs plugin hooks without a review, or whose hooks all keep the approval that
	 * the user gave.
	 */
	public static final HookTrustSentences NONE = new HookTrustSentences(List.of(), List.of());

	/**
	 * Creates the sentences.
	 *
	 * @param notices  the expected prompts
	 * @param warnings the failures to ask or to record
	 * @throws NullPointerException if any of the arguments are null
	 */
	public HookTrustSentences
	{
		notices = List.copyOf(notices);
		warnings = List.copyOf(warnings);
	}
}
