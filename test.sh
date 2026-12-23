#!/usr/bin/env bash
# Run the test suite. Output is teed to test.log (gitignored).
#
# Boots the whole application under the "test" profile — see the %test.* block in
# application.properties. No build required first; Maven compiles as needed.
set -euo pipefail

mvn -B clean test | tee test.log
