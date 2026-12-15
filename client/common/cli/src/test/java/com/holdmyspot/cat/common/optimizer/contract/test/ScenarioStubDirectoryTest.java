package com.holdmyspot.cat.common.optimizer.contract.test;

import static io.github.cowwoc.requirements13.java.DefaultJavaValidators.requireThat;

import com.holdmyspot.cat.common.optimizer.contract.Scenario;
import com.holdmyspot.cat.common.optimizer.contract.ScenarioFormatException;
import java.util.Optional;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Tests the {@code ## Environment} section of a {@code scenario.md}, which names the directory of stub programs that
 * a trial puts first on the agent's command search path.
 */
public final class ScenarioStubDirectoryTest
{
	/**
	 * The sections before the environment: one variable and one turn.
	 */
	private static final String BEFORE = """
		## Variables

		- **notes**: The release-notes file name

		## Scenario

		Summarize `docs/{{notes}}`.

		""";
	/**
	 * The assertions section that ends every scenario of this test.
	 */
	private static final String AFTER = """

		## Assertions

		### summary_given

		- **kind**: effect
		- **description**: The reply summarizes the notes.
		""";

	/**
	 * Creates the test fixture.
	 */
	public ScenarioStubDirectoryTest()
	{
	}

	/**
	 * Returns a scenario whose environment holds a {@code stub_directory} value.
	 *
	 * @param value the text after the key
	 * @return the scenario's content
	 */
	private static String withStubDirectory(String value)
	{
		return BEFORE + "## Environment\n\n- **stub_directory**: " + value + "\n" + AFTER;
	}

	/**
	 * Returns the problem that parsing reports.
	 *
	 * @param content a scenario that does not follow the format
	 * @return the exception's message
	 */
	private static String refusal(String content)
	{
		try
		{
			Scenario.parse(content);
		}
		catch (ScenarioFormatException e)
		{
			return e.getMessage();
		}
		throw new AssertionError("The scenario was accepted:\n" + content);
	}

	/**
	 * Verifies that the environment's {@code stub_directory} is read, and that rendering the scenario writes it back
	 * between the turns and the assertions.
	 *
	 * @throws ScenarioFormatException if the scenario is refused
	 */
	@Test
	public void readsAndRendersStubDirectory() throws ScenarioFormatException
	{
		// Requirement: R-I186
		Scenario scenario = Scenario.parse(withStubDirectory(".stubs/bin"));
		requireThat(scenario.stubDirectory(), "stubDirectory").isEqualTo(Optional.of(".stubs/bin"));

		String rendered = scenario.render();
		requireThat(rendered, "rendered").contains("## Environment\n\n- **stub_directory**: .stubs/bin\n");
		requireThat(rendered.indexOf("## Environment"), "environmentIndex").
			isGreaterThan(rendered.indexOf("## Scenario"));
		requireThat(rendered.indexOf("## Environment"), "environmentIndex").
			isLessThan(rendered.indexOf("## Assertions"));
		requireThat(Scenario.parse(rendered), "readBack").isEqualTo(scenario);
	}

	/**
	 * Verifies that a scenario without an environment has no stub directory and renders without the section.
	 *
	 * @throws ScenarioFormatException if the scenario is refused
	 */
	@Test
	public void absentEnvironmentLeavesScenarioUnchanged() throws ScenarioFormatException
	{
		// Requirement: R-I186
		Scenario scenario = Scenario.parse(BEFORE + AFTER.strip() + "\n");
		requireThat(scenario.stubDirectory(), "stubDirectory").isEqualTo(Optional.empty());
		requireThat(scenario.render(), "rendered").doesNotContain("Environment").doesNotContain("stub_directory");
	}

	/**
	 * Verifies that the environment section refuses a key that the scenario format does not define, and an empty
	 * section.
	 */
	@Test
	public void refusesOtherKeysAndEmptyEnvironment()
	{
		// Requirement: R-I186
		requireThat(refusal(BEFORE + "## Environment\n\n- **path**: .stubs\n" + AFTER), "otherKey").
			contains("the key path is not defined here").contains("stub_directory");
		requireThat(refusal(BEFORE + "## Environment\n\nThe stubs are in .stubs\n" + AFTER), "prose").
			contains("## Environment section holds only key-value pairs");
		requireThat(refusal(BEFORE + "## Environment\n" + AFTER), "empty").
			contains("## Environment section has no stub_directory");
	}

	/**
	 * Returns values that cannot name a directory inside a workspace, with a phrase of the problem that the message
	 * gives.
	 *
	 * @return the value and the phrase that the message contains
	 */
	@DataProvider
	public Object[][] invalidValues()
	{
		return new Object[][]
			{
				{"", "has no value"},
				{"../bin", "'..'"},
				{"stubs/../../bin", "'..'"},
				{"/usr/bin", "relative"},
				{"C:/stubs", "relative"},
				{"stubs\\bin", "'/'"},
				{"stubs//bin", "empty"},
				{"stubs/bin/", "empty"},
				{".", "'.'"},
				{"stubs/./bin", "'.'"},
				{"{{notes}}", "placeholder"},
				{"stubs/*", "not allowed in a file name"}
			};
	}

	/**
	 * Verifies that a value that is blank or that does not stay inside the workspace is refused at the line that
	 * holds it, with the reason.
	 *
	 * @param value   the {@code stub_directory} value
	 * @param problem a phrase that the problem contains
	 */
	@Test(dataProvider = "invalidValues")
	public void refusesValueOutsideTheWorkspace(String value, String problem)
	{
		// Requirement: R-I186
		String refusal = refusal(withStubDirectory(value));
		requireThat(refusal, "refusal").contains("Line ").contains("stub_directory").contains(problem);
	}
}
