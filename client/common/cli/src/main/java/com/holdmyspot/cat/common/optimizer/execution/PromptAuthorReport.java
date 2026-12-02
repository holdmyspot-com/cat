package com.holdmyspot.cat.common.optimizer.execution;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The complete final report of a prompt author session.
 *
 * @param neededEdits the edits that lie outside the editable files
 * @param manifest the prompt author's classifications and change evidence
 * @param conflicts the conflicts requiring the user's resolution
 */
public record PromptAuthorReport(List<NeededEdit> neededEdits, PromptAuthorManifest manifest,
	List<PromptAuthorConflict> conflicts)
{
	/**
	 * Creates the report.
	 *
	 * @param neededEdits the edits that lie outside the editable files
	 * @param manifest the classifications and change evidence
	 * @param conflicts the conflicts requiring the user's resolution
	 * @throws NullPointerException if an argument or a collection element is null
	 */
	public PromptAuthorReport
	{
		neededEdits = List.copyOf(neededEdits);
		conflicts = List.copyOf(conflicts);
		requireThat(manifest, "manifest").isNotNull();
	}

	/**
	 * Lists the needed edits that name something other than a requirement of the contract.
	 *
	 * @param requirements the identifiers of the contract's requirements
	 * @return one problem per such edit, each starting with the edit's JSON path; empty if every edit names a
	 *   requirement
	 * @throws NullPointerException if {@code requirements} is null
	 */
	public List<String> unknownRequirements(Set<String> requirements)
	{
		requireThat(requirements, "requirements").isNotNull();
		List<String> problems = new ArrayList<>();
		for (int index = 0; index < neededEdits.size(); ++index)
		{
			String requirement = neededEdits.get(index).requirement();
			if (!requirements.contains(requirement))
			{
				problems.add("$.needed_edits[" + index + "].requirement is '" + requirement +
					"', which is not the identifier of a requirement of the contract");
			}
		}
		return problems;
	}
}
