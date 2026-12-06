from pathlib import Path

RULES = Path(__file__).resolve().parent.parent / "rules"


def test_every_rule_has_title_and_guidance():
    for rule in sorted(RULES.glob("*.md")):
        lines = rule.read_text(encoding="utf-8").splitlines()
        assert lines[0].startswith("# "), rule.name
        assert "## Guidance" in lines, rule.name


def test_rule_lines_fit_in_120_columns():
    for rule in sorted(RULES.glob("*.md")):
        for number, line in enumerate(rule.read_text(encoding="utf-8").splitlines(), start=1):
            assert len(line) <= 120, f"{rule.name}:{number}"
