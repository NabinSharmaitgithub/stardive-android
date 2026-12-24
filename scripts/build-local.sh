#!/usr/bin/env bash
# Local build helper for this VM.
# - Gradle daemon communication needs IPv4 here (java.net.preferIPv4Stack).
# - Dependency downloads go through a local forward proxy configured in
#   ~/.gradle/gradle.properties (127.0.0.1:18080, see README). Gradle's
#   HTTP client cannot auth to this VM's egress proxy directly.
# On a normal machine / CI just use ./gradlew directly.
set -euo pipefail
cd "$(dirname "$0")/.."

export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/tools/jdk}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/workspace/tools/android-sdk}"
export PATH="$JAVA_HOME/bin:$PATH"
# Java's user.home is /root in this VM; keep Gradle state under $HOME so
# the user-level gradle.properties (proxy, generated from env) is found.
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$HOME/.gradle}"

GRADLE_BIN="${GRADLE_BIN:-$HOME/workspace/tools/gradle-8.13/bin/gradle}"
if [ -x ./gradlew ] && [ "${USE_WRAPPER:-0}" = "1" ]; then
  GRADLE_BIN="./gradlew"
fi

export GRADLE_OPTS="-Djava.net.preferIPv4Stack=true -Xmx1536m"
# The egress proxy re-signs TLS with a local CA; if a truststore containing
# it exists (see README "Building in this VM"), use it for downloads.
if [ -f "$HOME/.gradle/cacerts-with-egress.jks" ]; then
  GRADLE_OPTS="$GRADLE_OPTS -Djavax.net.ssl.trustStore=$HOME/.gradle/cacerts-with-egress.jks -Djavax.net.ssl.trustStorePassword=changeit"
  export GRADLE_OPTS
fi
exec "$GRADLE_BIN" --no-daemon -Djava.net.preferIPv4Stack=true "$@"
