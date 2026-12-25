#!/usr/bin/env sh
set -eu

SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
. "$SCRIPT_DIR/aot-common.sh"

mvn --batch-mode --no-transfer-progress -DskipTests package
JAR="target/nlipse.jar"
METADATA="target/nlipse.aot.meta"
rm -f target/nlipse.aot "$METADATA"
java -Djava.awt.headless=true -XX:+UseCompactObjectHeaders \
  -XX:AOTCacheOutput=target/nlipse.aot \
  -cp "$JAR" nlipse.app.AotTrainer
# A JVM that cannot write the cache still exits with 0, and may leave a part of one.
# In this mode it starts only with a cache that it can use.
if ! java -XX:+UseCompactObjectHeaders -XX:AOTMode=on -XX:AOTCache=target/nlipse.aot \
    -cp "$JAR" --version; then
  echo "The JVM has made no usable AOT cache" >&2
  exit 1
fi
aot_write_metadata "$JAR" "$METADATA"

echo "Created target/nlipse.aot and target/nlipse.aot.meta"
