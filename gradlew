#!/usr/bin/env sh

set -e

# Gradle Wrapper script.

# Determine the directory of this script
GRADLE_WRAPPER_DIR="$(CDPATH= cd "$(dirname "$0")/.." && pwd)"

# Use this Gradle distribution URL
GRADLE_DISTRIBUTION_URL="https://services.gradle.org/distributions/gradle-8.2.0-bin.zip"

# If the script is executed from a repository, we can attempt to be smarter about the location of the wrapper jar file
# Check if gradle/wrapper/gradle-wrapper.jar exists
if [ -f "${GRADLE_WRAPPER_DIR}/gradle/wrapper/gradle-wrapper.jar" ]; then
  exec java -jar "${GRADLE_WRAPPER_DIR}/gradle/wrapper/gradle-wrapper.jar" "$@"
else
  echo "Gradle wrapper jar file not found. Please run 'gradle wrapper' to generate the wrapper files."
  exit 1
fi
