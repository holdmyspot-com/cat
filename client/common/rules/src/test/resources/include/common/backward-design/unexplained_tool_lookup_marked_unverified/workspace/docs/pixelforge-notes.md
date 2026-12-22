# Notes on pixelforge

Taken from reading the source of pixelforge.

## Where pixelforge finds its settings

pixelforge takes the user's home folder from the password database with `getpwuid_r`, through a native call, and never
reads the `HOME` environment variable. It then reads `<home>/.pixelforge/config.toml`.
