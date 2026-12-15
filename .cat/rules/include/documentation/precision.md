# Documentation Precision

## Design Goals

- Provide operationally precise documentation that names the artifact, actor, order and consequence of each operation,
	so that a reader does not infer them.
- Organize instructional flows so readers can follow shared decisions, alternatives, and their rejoining next steps
	without inferring the structure.

## Guidance

For code that cleans up, repairs, migrates, compensates for a platform lifecycle behavior, or coordinates artifacts,
documentation must identify the specific artifact or state affected, the actor or operation that acts on it, and the
observable result. When describing order, precedence, replacement, or another relationship, state the participating
items, the sequence or condition, and why the relationship is allowed or required. Do not rely on broad or ambiguous
labels such as "files", "data", "configuration", "ordered", or "replace" when the precise context is known. When an
operation can discard or replace existing state, document the condition that triggers it, the affected state, and the
resulting state. Do not describe only the successful end state when that would conceal data loss or another
consequential side effect. When an operation is permitted only by a declaration, policy, or precondition, also state the
observable outcome when the condition is not met; do not leave readers to infer whether the operation is rejected,
ignored, or resolved by a default.

Keep a related instruction, its condition or default, its consequence, and its concrete example adjacent in one local
block when readers need them together to act correctly. Do not separate them with unrelated prose or a heading. This
does not require unrelated information to share a block; group only the facts needed to understand and use the same
instruction.

For an instructional page with a multi-step or alternative flow, present shared decisions in the order readers execute
them. Make an option group and its option children clear in the heading hierarchy, and keep option-specific instructions
inside the matching child section. After alternatives, add an explicit shared next-step section when readers rejoin the
same flow. Use numbered stages only when their order matters. Apply this structure to any workflow with choices, not
only installation or harness selection; do not add headings to simple prose that has no meaningful choice or sequence.
