# Product Decisions

## Design Goals

- Decide how CAT handles a security gap or platform support from the user's recorded decisions, without asking again
	about a case that they cover.

## Guidance

The user decided the following on 2026-12-29. Act on a decision that covers your case without asking, and tell the user
in one line which decision you applied.

### Security Gaps

Close a gap that lets a sandboxed session get something run or read outside its restrictions, even if some legitimate
setups stop working. Where a long-term solution can allow the safe actions and refuse only the unsafe ones, choose it
over a blanket refusal. The user's words: "Yes, but if there is a better long-term solution that allows safe actions
while restricting unsafe actions, then favor that approach over a blanket ban."

This decision already covers a gap that someone proposes to leave open: do not offer or apply "document the limit and
leave the gap". The user's words on 2027-01-01, about such a question: "didn't I answer a question like this before? If
so, investigate why you didn't generalize and remember my answer instead of asking me again."

### Platform Support

When possible, support every supported platform instead of documenting a limit. Leave out a feature that needs native
bindings until it is absolutely needed; the user may revisit this. Where platform support conflicts with the security
decision, the security decision wins. The user's words: "Yes. When possible, support every platform. The reason I opted
against adding support for a custom config path under Windows is that it required the use of native bindings. I don't
want to add native bindings until I absolutely need to. At some point, I might revisit this decision and add features
that require native bindings."
