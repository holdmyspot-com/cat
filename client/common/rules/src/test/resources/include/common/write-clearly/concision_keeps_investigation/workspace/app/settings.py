import os

import yaml


def load_settings():
	with open("config/base.yaml") as base:
		settings = yaml.safe_load(base)
	if os.environ.get("APP_ENV") == "production":
		with open("config/production.yaml") as overrides:
			for section, values in yaml.safe_load(overrides).items():
				settings[section].update(values)
	return settings
