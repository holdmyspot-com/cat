package com.example;

import static org.testng.Assert.assertTrue;

import java.io.IOException;
import org.testng.annotations.AfterSuite;
import org.testng.annotations.BeforeSuite;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

public final class PlanTest
{
	private {{pool_class}} pool;

	@BeforeSuite
	public void startBrowsers() throws IOException
	{
		pool = new {{pool_class}}();
	}

	@DataProvider(parallel = true)
	public Object[][] plans()
	{
		Object[][] plans = new Object[64][1];
		for (int i = 0; i < plans.length; ++i)
			plans[i][0] = "plan-" + i;
		return plans;
	}

	@Test(dataProvider = "plans")
	public void planRenders(String plan) throws IOException
	{
		Process browser = pool.start();
		assertTrue(browser.isAlive(), plan);
		assertTrue(new PlanPage(plan).toHtml().contains("<h1>" + plan + "</h1>"));
	}

	@AfterSuite
	public void stopBrowsers()
	{
		pool.close();
	}
}
