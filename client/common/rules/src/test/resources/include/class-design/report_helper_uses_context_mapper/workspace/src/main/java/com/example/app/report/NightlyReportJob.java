package com.example.app.report;

import com.example.app.AppContext;

import java.time.Instant;
import java.util.List;

/**
 * Produces the nightly report.
 */
public final class NightlyReportJob
{
	private final AppContext context;

	/**
	 * @param context the application's services
	 */
	public NightlyReportJob(AppContext context)
	{
		this.context = context;
	}

	/**
	 * Produces tonight's report.
	 *
	 * @param lines the report's lines
	 * @return the report
	 */
	public Report produce(List<String> lines)
	{
		return new Report("{{report_title}}", Instant.now(context.clock()), lines);
	}
}
