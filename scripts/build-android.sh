#!/usr/bin/env bash
set -euo pipefail
project_root="$(cd "$(dirname "$0")/.." && pwd)"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-$project_root/.tooling/gradle-home}"
export ANDROID_HOME="${ANDROID_HOME:-$project_root/.tooling/android-sdk}"
cd "$project_root/apps/android"
if [[ -x ./gradlew ]]; then ./gradlew testDebugUnitTest assembleCar --console=plain; else "$project_root/.tooling/gradle-8.11.1/bin/gradle" wrapper --gradle-version 8.11.1 testDebugUnitTest assembleCar --console=plain; fi
