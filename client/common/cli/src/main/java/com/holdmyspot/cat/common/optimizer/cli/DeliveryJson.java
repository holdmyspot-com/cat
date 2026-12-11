package com.holdmyspot.cat.common.optimizer.cli;

import com.holdmyspot.cat.common.optimizer.campaign.Applicability;
import com.holdmyspot.cat.common.optimizer.campaign.PromptCertificationParameter;
import com.holdmyspot.cat.common.optimizer.campaign.MeasurementCondition;
import com.holdmyspot.cat.common.optimizer.delivery.DeliveryResult;
import com.holdmyspot.cat.common.optimizer.execution.DeliveryReport;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryChange;
import com.holdmyspot.cat.common.optimizer.inventory.DeliveryConflict;
import com.holdmyspot.cat.common.optimizer.inventory.PathChange;
import com.holdmyspot.cat.common.optimizer.report.EnumNames;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.nio.file.Path;

/**
 * Renders a {@link DeliveryReport} into the command output schema.
 */
final class DeliveryJson
{
	/**
	 * Prevents instantiation.
	 */
	private DeliveryJson()
	{
	}

	/**
	 * Renders a delivery.
	 *
	 * @param report the delivery
	 * @param mapper the mapper that creates the nodes
	 * @return the JSON object
	 */
	static ObjectNode of(DeliveryReport report, JsonMapper mapper)
	{
		ObjectNode root = mapper.createObjectNode();
		switch (report.result())
		{
			case DeliveryResult.Delivered delivered ->
			{
				root.put("result", "delivered");
				// The delivery of a kept incumbent's prompt tests carries no label
				if (delivered.label() != null)
					root.put("label", delivered.label().label());
				applicability(root.putObject("applicability"), delivered.applicability());
				// Only a delivered prompt certification has an environment that it was measured in
				if (report.environment() != null)
					root.put("environment", String.join("\n", report.environment().lines()));
				writtenChanges(root.putArray("delivered_changes"), delivered.changes());
				paths(root.putArray("base_only_prompt_source_changes"), delivered.baseOnlyPromptSourceChanges());
				paths(root.putArray("base_only_changes"), delivered.baseOnlyChanges());
				root.put("diff", delivered.diff());
			}
			case DeliveryResult.Conflicted conflicted ->
			{
				root.put("result", "conflicted");
				ArrayNode array = root.putArray("conflicts");
				for (DeliveryConflict conflict : conflicted.conflicts())
				{
					ObjectNode node = array.addObject();
					node.put("kind", EnumNames.lowerCase(conflict.kind()));
					node.put("target", conflict.target().toString());
					node.put("path", conflict.path().toString());
					if (conflict.forkHash() != null)
					{
						node.put("fork_hash", conflict.forkHash());
						node.put("base_hash", conflict.baseHash());
					}
				}
			}
			case DeliveryResult.UnownedChange unowned ->
			{
				root.put("result", "unowned_change");
				ArrayNode array = root.putArray("changes");
				for (PathChange change : unowned.changes())
				{
					ObjectNode node = array.addObject();
					node.put("path", change.path().toString());
					node.put("kind", switch (change)
					{
						case PathChange.Added _ -> "added";
						case PathChange.Removed _ -> "removed";
						case PathChange.Modified _ -> "modified";
					});
				}
			}
			case DeliveryResult.ConcurrentEdit edit ->
			{
				root.put("result", "concurrent_edit");
				root.put("target", edit.change().target().toString());
				root.put("applied", edit.applied());
			}
			case DeliveryResult.VerificationFailed failed ->
			{
				root.put("result", "verification_failed");
				paths(root.putArray("mismatched"), failed.mismatched());
			}
		}
		return root;
	}

	/**
	 * Renders an applicability.
	 *
	 * @param node the node to fill
	 * @param applicability the applicability
	 */
	static void applicability(ObjectNode node, Applicability applicability)
	{
		node.put("status", EnumNames.lowerCase(applicability.status()));
		node.put("prompt_content_changed", applicability.promptContentChanged());
		ArrayNode changed = node.putArray("changed");
		for (MeasurementCondition condition : applicability.changed())
			changed.add(EnumNames.lowerCase(condition));
		for (PromptCertificationParameter parameter : applicability.parameters())
			changed.add(EnumNames.lowerCase(parameter));
		ArrayNode unchecked = node.putArray("unchecked");
		for (MeasurementCondition condition : applicability.unchecked())
			unchecked.add(EnumNames.lowerCase(condition));
	}

	/**
	 * Renders the changes that delivered the candidate, each with the kind of change it made to its path.
	 *
	 * @param array the array to fill
	 * @param changes the changes, in the order they were applied
	 */
	private static void writtenChanges(ArrayNode array, Iterable<DeliveryChange> changes)
	{
		for (DeliveryChange change : changes)
		{
			ObjectNode node = array.addObject();
			node.put("path", change.target().toString());
			node.put("kind", switch (change)
			{
				case DeliveryChange.Create _ -> "created";
				case DeliveryChange.Edit _ -> "edited";
				case DeliveryChange.Delete _ -> "deleted";
				case DeliveryChange.WriteLink _ -> "linked";
				case DeliveryChange.ReplaceLinkWithDirectory _ -> "replaced_link_with_directory";
			});
		}
	}

	/**
	 * Renders paths.
	 *
	 * @param array the array to fill
	 * @param paths the paths
	 */
	private static void paths(ArrayNode array, Iterable<Path> paths)
	{
		for (Path path : paths)
			array.add(path.toString());
	}
}
