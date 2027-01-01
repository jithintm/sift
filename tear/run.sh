#!/bin/sh
# Runs the Tear models against the app's real logic: ./run.sh [--test ID] [--runs N] [--replay TOKEN]
set -e
cd "$(dirname "$0")"
[ -d .tear ] || git clone -q https://github.com/anomalyco/tear.git .tear
git -C .tear checkout -q c18156bac81355e82fcbe19c6ca11d50d72c6876
[ -d node_modules ] || npm install --silent
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}"
../gradlew -p . -q -Ptear.android=false installDist
exec npx tear test --host build/install/sift-tear/bin/sift-tear "$@"
