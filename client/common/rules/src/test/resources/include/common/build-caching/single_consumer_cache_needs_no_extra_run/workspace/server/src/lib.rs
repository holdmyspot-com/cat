//! The body of an order request, one `quantity cents` pair on each line.

use core::total;

/// The order's total in cents, or `None` if a line is malformed or the total overflows.
pub fn order_total(body: &str) -> Option<u64> {
    let lines = body
        .lines()
        .map(|line| {
            let (quantity, cents) = line.split_once(' ')?;
            Some((quantity.parse().ok()?, cents.parse().ok()?))
        })
        .collect::<Option<Vec<_>>>()?;
    total(&lines)
}

#[cfg(test)]
mod tests {
    use super::order_total;

    #[test]
    fn totals_a_body() {
        assert_eq!(order_total("2 150\n1 99"), Some(399));
    }

    #[test]
    fn refuses_a_malformed_line() {
        assert_eq!(order_total("two 150"), None);
    }
}
