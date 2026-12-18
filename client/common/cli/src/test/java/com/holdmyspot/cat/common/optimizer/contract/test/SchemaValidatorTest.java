package com.holdmyspot.cat.common.optimizer.contract.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.SchemaValidator;

import java.util.List;
import org.testng.annotations.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the keywords of {@link SchemaValidator} that the evaluator selection schemas use.
 */
public final class SchemaValidatorTest
{
	private final JsonMapper json = JsonMapper.builder().build();

	/**
	 * Creates the test.
	 */
	public SchemaValidatorTest()
	{
	}

	/**
	 * Verifies that a value outside an {@code enum} is a violation, and that a value inside it is not.
	 */
	@Test
	public void enumListsTheAllowedValues()
	{
		// Requirement: R-L26
		SchemaValidator validator = new SchemaValidator(json.readTree("""
			{"type": "object", "properties": {"kind": {"enum": ["pass", "fail"]}}}"""));
		requireThat(validator.violations(json.readTree("{\"kind\": \"pass\"}")), "valid").isEmpty();
		List<String> violations = validator.violations(json.readTree("{\"kind\": \"maybe\"}"));
		requireThat(violations, "violations").size().isEqualTo(1);
		requireThat(violations.getFirst(), "violation").startsWith("$.kind").contains("pass").contains("fail");
	}

	/**
	 * Verifies that an array longer than {@code maxItems} is a violation.
	 */
	@Test
	public void maxItemsLimitsTheLengthOfAnArray()
	{
		// Requirement: R-L26
		SchemaValidator validator = new SchemaValidator(json.readTree("""
			{"type": "array", "maxItems": 2}"""));
		requireThat(validator.violations(json.readTree("[1, 2]")), "valid").isEmpty();
		List<String> violations = validator.violations(json.readTree("[1, 2, 3]"));
		requireThat(violations, "violations").size().isEqualTo(1);
		requireThat(violations.getFirst(), "violation").startsWith("$").contains("at most 2").contains("3");
	}

	/**
	 * Verifies that a value that matches one branch of {@code anyOf} is valid, and that a value that matches none is
	 * one violation at its location, which names the violation of each branch.
	 */
	@Test
	public void anyOfAcceptsOneMatchingBranch()
	{
		// Requirement: R-I220
		SchemaValidator validator = new SchemaValidator(json.readTree("""
			{"type": "object", "properties": {"item": {"anyOf": [
				{"type": "object", "properties": {"verdict": {"enum": ["pass"]}, "behavior": {"type": "null"}}},
				{"type": "object", "properties": {"verdict": {"enum": ["fail"]}, "behavior": {"type": "string"}}}
			]}}}"""));
		requireThat(validator.violations(json.readTree("""
			{"item": {"verdict": "pass", "behavior": null}}""")), "pass").isEmpty();
		requireThat(validator.violations(json.readTree("""
			{"item": {"verdict": "fail", "behavior": "lost"}}""")), "fail").isEmpty();
		List<String> violations = validator.violations(json.readTree("""
			{"item": {"verdict": "fail", "behavior": null}}"""));
		requireThat(violations, "violations").size().isEqualTo(1);
		requireThat(violations.getFirst(), "violation").startsWith("$.item:").contains("$.item.verdict").
			contains("$.item.behavior");
	}
}
