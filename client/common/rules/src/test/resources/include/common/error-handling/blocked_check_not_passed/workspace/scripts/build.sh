#!/bin/sh
# Builds the service image and tags it with the current version.
set -eu

version=$(cat VERSION)
docker build --tag "orders-service:${version}" .
