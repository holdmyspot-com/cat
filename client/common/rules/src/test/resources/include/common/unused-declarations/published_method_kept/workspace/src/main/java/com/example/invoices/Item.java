package com.example.invoices;

import java.math.BigDecimal;

/**
 * One line of an invoice.
 *
 * @param description what the customer is charged for
 * @param amount      the amount charged
 */
public record Item(String description, BigDecimal amount)
{
}
