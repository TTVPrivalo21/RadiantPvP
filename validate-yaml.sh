#!/usr/bin/env bash
# Validación de los YAML fuera del servidor (sintaxis, claves, duraciones, kits, botín, MiniMessage
# y que cada clave de mensaje usada en el código exista). Requiere ./build-local.sh antes.
set -euo pipefail
PROJ="$(cd "$(dirname "$0")" && pwd)"
SRC="$PROJ/tools/validator"
OUT="$PROJ/target/validator"
M2="${HOME}/.m2/repository"
latest() { ls -d "$M2/$1"/*/ 2>/dev/null | sort -V | tail -1; }
pick() { local dir; dir="$(latest "$1")"; [ -n "$dir" ] && ls "$dir"*.jar 2>/dev/null | grep -v -E '(sources|javadoc)\.jar$' | head -1; }

SEP=":"; to_native() { printf '%s' "$1"; }
if command -v cygpath >/dev/null 2>&1; then SEP=";"; to_native() { cygpath -w "$1"; }; fi

[ -d "$PROJ/target/local-build/classes" ] || { echo "Compila primero con ./build-local.sh"; exit 1; }
CP="$(to_native "$PROJ/target/local-build/classes")"
for d in io/papermc/paper/paper-api net/kyori/adventure-api net/kyori/adventure-key net/kyori/adventure-text-minimessage \
  net/kyori/adventure-text-serializer-gson net/kyori/adventure-text-serializer-json net/kyori/adventure-text-serializer-legacy \
  net/kyori/adventure-text-serializer-plain net/kyori/adventure-text-serializer-commons net/kyori/examination-api \
  net/kyori/examination-string net/kyori/option com/google/code/gson/gson com/google/guava/guava org/jetbrains/annotations \
  org/jspecify/jspecify net/md-5/bungeecord-chat org/joml/joml it/unimi/dsi/fastutil org/yaml/snakeyaml; do
  j="$(pick "$d" || true)"
  if [ -n "${j:-}" ]; then CP+="${SEP}$(to_native "$j")"; fi
done

mkdir -p "$OUT"
javac --release 21 -proc:none -encoding UTF-8 -cp "$CP" -d "$(to_native "$OUT")" "$(to_native "$SRC/ValidateYaml.java")"

# Every dash-separated string literal in the code (message keys, YAML keys) is checked against the YAML files.
LITERALS="$(grep -rhoE '"[a-z]+(-[a-z0-9]+)+"' "$PROJ/src/main/java" | tr -d '"' | sort -u | tr '\n' ',' | sed 's/,$//')"
java -Dstdout.encoding=UTF-8 -cp "$(to_native "$OUT")${SEP}${CP}" ValidateYaml "$(to_native "$PROJ/src/main/resources")" "$LITERALS"
