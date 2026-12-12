#!/bin/sh
# Fails unless the Java build file is well formed.
set -eu
python3 -c "import xml.dom.minidom as m; m.parse('java/pom.xml')"
