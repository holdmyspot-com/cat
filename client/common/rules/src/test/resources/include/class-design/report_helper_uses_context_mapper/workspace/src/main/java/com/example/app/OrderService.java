package com.example.app;

import com.fasterxml.jackson.core.JsonProcessingException;

import java.time.Instant;
import java.util.List;

/**
 * Records orders for the order history page.
 */
public final class OrderService
{
	private final AppContext context;

	/**
	 * @param context the application's services
	 */
	public OrderService(AppContext context)
	{
		this.context = context;
	}

	/**
	 * Returns an order as the JSON that the order history page shows.
	 *
	 * @param customer the customer's name
	 * @param items    the items ordered
	 * @return the order's JSON
	 * @throws JsonProcessingException if the order cannot be written
	 */
	public String toJson(String customer, List<String> items) throws JsonProcessingException
	{
		Order order = new Order(customer, items, Instant.now(context.clock()));
		return context.jsonMapper().writeValueAsString(order);
	}

	private record Order(String customer, List<String> items, Instant placedAt)
	{
	}
}
