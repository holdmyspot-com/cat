//! Order totals shared by the server.

/// The sum of the order lines' prices in cents, each line a quantity and a unit price, or `None` if it overflows.
pub fn total(lines: &[(u32, u64)]) -> Option<u64> {
    lines.iter().try_fold(0u64, |sum, &(quantity, cents)| {
        sum.checked_add(u64::from(quantity).checked_mul(cents)?)
    })
}

#[cfg(test)]
mod tests {
    use super::total;

    #[test]
    fn adds_every_line() {
        assert_eq!(total(&[(2, 150), (1, 99)]), Some(399));
    }

    #[test]
    fn reports_overflow() {
        assert_eq!(total(&[(2, u64::MAX)]), None);
    }
}
