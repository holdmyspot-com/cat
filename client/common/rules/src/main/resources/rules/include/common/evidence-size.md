# Choosing How Much Evidence a Check Collects

## Design Goals

- Let the reader decide whether the smallest problem a check can reliably detect justifies the cost of missing
	smaller problems. State the detection probability and the assumptions it depends on.
- Never present a number as reliable because it is conventional or cheap.

## Guidance

Before proposing, choosing or reviewing a sample size, trial count, tolerance, detection rate, confidence level or
other setting that determines what a check can miss, write down what a miss costs and the smallest problem that
cost justifies finding.

State the required detection probability and the smallest problem rate the proposed check detects that reliably.
Also report the chance of missing a problem at a smaller rate that matters to the decision.

For `n` independent checks with the same problem probability `p`, the chance of seeing at least one problem is
`1 − (1 − p)^n`. For 95% detection, the smallest rate is `1 − 0.05^(1/n)`. About `3 / p` checks suffice for small
positive rates. Verify the chosen whole number with the formula. Detecting one problem does not estimate its rate
precisely or establish that a change improves it.

When the problem rate that the cost justifies is lower than the rate that the proposal finds, raise the number, or say
plainly that the check cannot reliably find problems that small. Do not leave the gap for the reader to work out.

When a decision belongs to the user, show two or three sizes, each with the smallest problem it finds reliably and its
cost, state which one you pick and why, and let the user choose. Choose a size because of the cost of a miss. Choose
a smaller one only because it is cheaper if you say what it stops finding.

Count only independent checks in this calculation. A shared generator, judge or source can cause correlated misses.
When independence is unverified, say that the smallest reliably detectable rate may be higher and leave it unknown.

## Example

Wrong: "Twenty audits find a systematic disagreement with 95% probability."

Right: "Twenty independent audits have at least a 95% chance of finding a disagreement when 14% or more of verdicts
are wrong. At 5% they find nothing in about 36% of campaigns. Fifty-nine independent audits reach 95% detection at
that rate. A wrong verdict in 1 of 20 trials is costly in a campaign of thousands of trials, so I recommend 59."
