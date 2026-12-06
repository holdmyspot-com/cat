package com.holdmyspot.cat.common.runner.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.fakes.test.RetiredNames;
import com.holdmyspot.cat.common.runner.AuthenticationEvidence;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.testng.annotations.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests that the evidence of a session's authentication records the source home and its parts, and no class of login.
 */
public final class AuthenticationEvidenceTest
{
	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * Verifies that evidence is written with its home and parts and no class of login, and reads back unchanged.
	 *
	 * @throws IOException if the written record cannot be read back
	 */
	@Test
	public void writesNoClass() throws IOException
	{
		// Requirement: R-I118
		AuthenticationEvidence evidence = new AuthenticationEvidence(Path.of("/home/user"),
			List.of(".claude/settings.json"));

		ObjectNode written = evidence.toJson(json);

		requireThat(written.propertyNames().stream().toList(), "fields").isEqualTo(List.of("home", "parts"));
		requireThat(AuthenticationEvidence.fromJson(written), "reread").isEqualTo(evidence);
	}

	/**
	 * Verifies that a record that an earlier release wrote, with a class of login, is read and the class ignored.
	 *
	 * @throws IOException if the record cannot be read
	 */
	@Test
	public void ignoresClassOfEarlierRecord() throws IOException
	{
		// Requirement: R-I118
		JsonNode record = json.readTree("{\"home\": \"/home/user\", \"parts\": [\"a\"], \"" + RetiredNames.RECORD_FIELD +
			"\": \"api_key\"}");

		AuthenticationEvidence evidence = AuthenticationEvidence.fromJson(record);

		requireThat(evidence, "evidence").isEqualTo(new AuthenticationEvidence(Path.of("/home/user"), List.of("a")));
	}
}
