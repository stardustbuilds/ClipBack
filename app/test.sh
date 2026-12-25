#!/bin/bash
# Runs the core checks on a desktop JVM.
set -euo pipefail; cd "$(dirname "$0")"; mkdir -p out/unit
"$KOTLIN/bin/kotlinc" -nowarn -include-runtime -d out/unit/t.jar src/main/kotlin/app/clipback/core/*.kt src/test/kotlin/*.kt
java -cp out/unit/t.jar CoreTestKt src/main/assets/model/tokens.txt
