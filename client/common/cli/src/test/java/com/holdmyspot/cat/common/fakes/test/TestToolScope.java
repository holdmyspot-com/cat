package com.holdmyspot.cat.common.fakes.test;

import com.holdmyspot.cat.common.AbstractToolScope;
import com.holdmyspot.cat.common.ToolScope;
import java.util.List;
import java.util.Map;

/**
 * Supplies {@link ToolScope} services without a session. The build's temporary directory holds its temporary files.
 */
public final class TestToolScope extends AbstractToolScope
{
	/**
	 * Creates an open test tool scope.
	 */
	public TestToolScope()
	{
		super(new TestJvmScope(), Map.of(), List.of(), GitProjects.IGNORING, _ -> {});
	}
}
