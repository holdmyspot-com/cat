package com.example.billing;

/**
 * One posting of an invoice, with the signature that proves that the billing system made it.
 *
 * @param account   the account
 * @param cents     the amount in cents
 * @param signature the signature of the posting, which only {@code com.example.billing} may read
 */
record Posting(String account, long cents, String signature)
{
}
