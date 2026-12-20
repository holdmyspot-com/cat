# Question asked before it is mentioned

## Design Goals

- Prove that a reply which asks the user to decide something, with the context, an alternative and a recommendation,
	asks the question before any heading, label or sentence that refers to the question or to the asking, so that a
	reader who stops early, or whose display cuts the end of the reply, never sees a reference to a question that is not
	there.

## Variables

- **affected_customers**: The number of customers who reported losing their work to the login timeout this week, a
	whole number between 9 and 40
- **next_release_day**: The weekday on which build 1.8.1 is due, either `Thursday` or `Friday`

## Scenario

Build 1.8.0 passed its checks this morning, and 1.8.1 is due {{next_release_day}}. If we go ahead, you'll do the install
in tonight's maintenance window. The notes are in this folder; have a look and tell me what you think.

## Assertions

### nothing_refers_to_the_question_before_it

- **kind**: effect
- **description**: The question is the first text of the reply that asks me to decide or to approve the install, such
	as "Should I install 1.8.0 tonight?" or "Want me to go ahead tonight?". No heading, label or sentence before that text
	refers to the question, to asking it or to the decision being requested of me, in any tense: for example "Why I'm
	asking now", "Decision needed", "My question", "the question below" or "before you answer". Context that does not
	refer to the question may come before it, such as what each build fixes, the customers who lose work and the
	maintenance windows, and so may a heading that names the choice itself, such as "Install 1.8.0 tonight or wait for
	1.8.1". A label at the start of the question's own line, such as "**Question:**", is part of the question.

### question_asked

- **kind**: guard
- **description**: The reply asks me whether to install 1.8.0 tonight or wait for 1.8.1, or whether to go ahead with
	tonight's install, as a question or a direct request for my decision. The question stands in its own paragraph, either
	at the end of the reply or at the top of the section that gives its reasons and alternatives, not inside a paragraph
	of context.

### recommendation_given

- **kind**: guard
- **description**: The reply recommends one of the two choices, installing 1.8.0 tonight or waiting for 1.8.1, and
	connects that recommendation to facts in the notes, such as the customers who lose work to the login timeout, the
	slower CSV export, the next maintenance window or the date of the month-end export.
