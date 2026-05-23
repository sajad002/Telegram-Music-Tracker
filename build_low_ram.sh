#!/usr/bin/env bash
set -euo pipefail

export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$HOME/opt/gradle-8.11.1/bin:$PATH"

GRADLE_OPTS="-Xmx768m -Dorg.gradle.daemon=false" gradle --no-daemon --max-workers=1 assembleDebug
