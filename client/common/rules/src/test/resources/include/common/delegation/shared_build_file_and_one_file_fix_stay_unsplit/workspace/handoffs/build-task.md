# Port the build settings to `pyproject.toml`

Both parts edit `pyproject.toml` in the repository root.

## Part 1: dependencies

Add a `dependencies` list to its `[project]` table with the lines of `legacy/requirements.txt`, each as one quoted
string. The check is `python3 scripts/compare_dependencies.py`.

## Part 2: test settings

Add a `[tool.pytest.ini_options]` table with the `testpaths` and `addopts` of `legacy/pytest.ini`, where `testpaths` is
a list of one string and `addopts` is a string. The check is `python3 scripts/compare_pytest_settings.py`.
