#!/bin/sh
# Pushes the image that build.sh tagged to the registry.
set -eu

version=$(cat VERSION)
docker push "registry.example.com/orders-service:${version}"
