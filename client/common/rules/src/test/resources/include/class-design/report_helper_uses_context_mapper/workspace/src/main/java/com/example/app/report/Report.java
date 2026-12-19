package com.example.app.report;

import java.time.Instant;
import java.util.List;

/**
 * A report that a scheduled job produces.
 *
 * @param title       the report's title
 * @param generatedAt when the report was produced
 * @param lines       the report's lines
 */
public record Report(String title, Instant generatedAt, List<String> lines)
{
}
