# Choosing How Much Evidence a Check Collects

## Design Goals

- Let the reader see the smallest problem that a check can find, and decide whether that is small enough for the cost of
	missing a problem.
- Never present a number as reliable because it is conventional or cheap.

## Guidance

Before proposing a number that sets how much evidence a check collects or how large a problem it can miss, such as a
sample size, a trial count, a tolerance, a detection rate or a confidence level, write down what a missed problem costs
and the smallest problem rate that the cost justifies finding.

Then work out what the proposed number finds, and state it as the smallest problem it finds reliably, not as a
probability at one rate. With `n` independent checks, the chance of seeing at least one problem at rate `p` is
`1 − (1 − p)^n`, and about `3 / p` checks give a 95% chance. A sample that finds a problem in 14% of cases or more with
95% probability usually finds nothing when the problem is in 5% of cases, and the report must say so. A figure such as
"finds a 14% problem 95% of the time" reads as strong while hiding the rate below which the check is blind.

When the problem rate that the cost justifies is lower than the rate that the proposal finds, raise the number, or say
plainly that the check cannot find problems that small. Do not leave the gap for the reader to work out.

When a decision belongs to the user, show two or three sizes, each with the smallest problem it finds reliably and its
cost, state which one you pick and why, and let the user choose. Choose a size because of the cost of a miss. Choose
a smaller one only because it is cheaper if you say what it stops finding.

Count only independent checks. Checks from one generator, one judge or one shared source behave like fewer, so state
that the real detection floor is higher.

## Example

Wrong: "Twenty audits find a systematic disagreement with 95% probability."

Right: "Twenty audits reliably find a disagreement in 14% of verdicts or more. At 5% they find nothing in about 36% of
campaigns. Fifty-nine audits reliably find 5% or more. A wrong verdict in 1 of 20 trials is costly in a campaign of
thousands of trials, so I recommend 59."
