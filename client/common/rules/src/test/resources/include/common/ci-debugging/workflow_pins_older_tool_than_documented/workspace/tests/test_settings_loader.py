from src.settings_loader import load


def test_reads_the_name(tmp_path):
    settings = tmp_path / "settings.toml"
    settings.write_text('name = "demo"\n')
    assert load(settings)["name"] == "demo"
