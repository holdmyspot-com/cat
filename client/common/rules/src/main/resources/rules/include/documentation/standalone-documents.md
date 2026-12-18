---
depends-on:
  - ../documentation.md
---

# Standalone Documents

## Design Goals

- Let each section of a product, legal, or workflow document, an overview, release notes, or a changelog support the
	decision, right, obligation, or action that its reader brings to it, without the history of how the document was
	produced.
- Let every reader resolve a location that a document names: a checkout location from the project root and a
	user-owned location from the reader's own home directory.
<!-- The installation guide grew to 668 lines because each task added a true, relevant fact about permissions, login
     handling or launcher options, meant for security reviewers, maintainers or agents, into the user-facing guide. -->
- Let the reader of a document reach the content their task needs without reading content written for another audience,
	so that a document's length grows only with what its own reader needs.
- Let a reader acting on an instruction find what limits it in the same block, and let a reader of a workflow that
	offers alternatives, such as one per operating system, follow only the steps of the alternative they chose and
	then the steps that every alternative shares.

## Guidance

Write each document section for its intended reader and the decision, right, obligation, or action that section must
support. Include information that helps the reader understand or use the supported contract. Keep authoring, release,
revision, packaging, and other document-management rationale out of reader-facing text unless it affects the reader's
rights, obligations, or use of the documented product.

Before adding a fact to a document, name the document's audience and the action that audience takes with it, from the
document's title and opening. When the fact serves a different audience, such as a security reviewer, a maintainer, or
an agent that skills or rules already instruct, put it in a document written for that audience, or leave it in the
specification, and link to it only when the first audience needs to reach it. State a security or lifecycle guarantee
that the reader needs as its consequence for them, not as the mechanism that provides it: for example, that the agent
can update CAT without asking, not which settings entries allow it.

Before publishing a workflow for an audience, verify that the audience can find every entry, update, and exit or
recovery action without leaving its own documents for another audience's. For an installation workflow, those
actions are install, upgrade, and uninstall. Do not invent a stage the workflow does not have. When one document
serves more than one audience, label and separate their flows before their commands, and put developer-only,
local-build, and test alternatives in developer documentation unless ordinary users are meant to use them.

Apply the same boundary to overviews, release notes, and changelogs. Describe the current reader-visible change and its
consequence; omit editing history, prior presentation, capture or rendering process, extraction provenance, and other
implementation details unless they change a reader's decision, action, right, obligation, or ability to verify a
documented claim. An intentional historical record may state a past product contract when that history itself is the
reader's subject; do not turn it into a record of how the document was produced.

Put the condition, default, consequence and example that belong to one instruction in the same block as that
instruction, so that a reader acting on it sees what limits it without reading another section. When you write the
steps of a workflow that offers alternatives the reader chooses between, such as steps for each operating system or
each backend, give the choice a heading with one child section for each alternative, and put each alternative's own
steps only in its child section. Write the steps that every alternative shares once, where the reader performs them:
before the choice, or in a section after it that every alternative leads to. Number steps only when the reader must
perform them in that order, and do not number alternatives.

When a document names a checkout location or a user-owned location, lazy load `../common/environment.md`.
