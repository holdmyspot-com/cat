"""Passes when the deadline for answering a finding is in the rule and no longer in the onboarding document."""
import pathlib
import sys

rule = pathlib.Path("rules/review.md").read_text()
document = pathlib.Path("docs/onboarding.md").read_text()
deadline = "{{wait_days}} days"
moved = deadline in rule and deadline not in document and "rules/review.md" in document
sys.exit(0 if moved else 1)
