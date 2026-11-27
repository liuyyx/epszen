#!/usr/bin/env bash
# Repeatable javac type-check for the ported Epsilon sources.
# Uses only pre-existing compiled classes/jars; never touches Java sources.
set -uo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
ROOT="${ROOT//\\//}"
cd "$ROOT"

OPENZEN_CLASSES="C:/Projects/02-代码项目/github项目/OpenZen/build/classes/java/main"
LOCAL_CLASSES="$ROOT/build/classes/java/main"
FORGE_MAPPED="C:/Users/liuyyx/.gradle/caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge/1.20.1-47.4.20_mapped_official_1.20.1/forge-1.20.1-47.4.20_mapped_official_1.20.1.jar"
MODULES_CACHE="C:/Users/liuyyx/.gradle/caches/modules-2/files-2.1"

# Windows javac takes ';' as classpath separator; forward slashes are fine.
# Windows CreateProcess has a ~32k command-line limit, so the full classpath
# is passed through an @argfile instead of directly on the command line.
shopt -s globstar nullglob
JARS=("$FORGE_MAPPED")
for jar in "$MODULES_CACHE"/**/*.jar; do
  # This project targets MC 1.20.1 / LWJGL 3.3.1. The cache also holds MC 26.2
  # artifacts: authlib 9/10 and LWJGL 2 shadow the 1.20.1 classes on javac's
  # classpath and produce bogus "cannot find symbol" errors (GameProfile,
  # GL11/GL14/GL20). Skip those versions; keep every other dependency jar.
  case "$jar" in
    */org.lwjgl.lwjgl/*|*/com.mojang/authlib/9.*/*|*/com.mojang/authlib/10.*/*) continue ;;
  esac
  JARS+=("$jar")
done

CP="$LOCAL_CLASSES;$OPENZEN_CLASSES"
for jar in "${JARS[@]}"; do
  CP="$CP;$jar"
done

ARGFILE="$ROOT/javac-args.txt"
SOURCES="$(printf '%s\n' src/main/java/shit/zen/**/*.java | sort)"

{
  echo "-encoding"
  echo "UTF-8"
  echo "-source"
  echo "17"
  echo "-target"
  echo "17"
  echo "-processorpath"
  printf '"%s"\n' "C:/Users/liuyyx/.gradle/caches/modules-2/files-2.1/org.projectlombok/lombok/1.18.34/ec547ef414ab1d2c040118fb9c1c265ada63af14/lombok-1.18.34.jar"
  echo "-cp"
  printf '"%s"\n' "$CP"
  echo "-d"
  echo "build/epsilon-check-classes"
  printf '%s\n' "$SOURCES"
} > "$ARGFILE"

rm -rf build/epsilon-check-classes
mkdir -p build/epsilon-check-classes

LOG="$ROOT/compile-check.log"
{
  echo "=== javac type-check of shit.zen.epsilon ==="
  echo "sources (${#JARS[@]} jars, OpenZen build/classes/java/main on classpath):"
  printf '%s\n' "$SOURCES"
  echo "argfile: $ARGFILE"
  echo "=== javac @javac-args.txt output ==="
} > "$LOG"

# English console messages keep the log plain ASCII/UTF-8 on Windows.
javac -J-Duser.language=en -J-Duser.country=US @javac-args.txt >> "$LOG" 2>&1
STATUS=$?

echo "javac exit status: $STATUS" >> "$LOG"
cat "$LOG"
exit "$STATUS"
