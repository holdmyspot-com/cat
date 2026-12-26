package com.example;

/**
 * Renders a plan as an HTML page.
 */
public final class PlanPage
{
	private final String plan;

	/**
	 * @param plan the name of the plan
	 */
	public PlanPage(String plan)
	{
		this.plan = plan;
	}

	/**
	 * @return the page
	 */
	public String toHtml()
	{
		String title = plan.replace("&", "&amp;").replace("<", "&lt;");
		return "<!DOCTYPE html><html><head><title>" + title + "</title></head><body><h1>" + title + "</h1></body></html>";
	}
}
