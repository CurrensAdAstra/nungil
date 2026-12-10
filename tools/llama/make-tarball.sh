#!/usr/bin/env bash
# llama.cpp 소스에서 눈길이 쓰는 부분(CPU 백엔드만)을 골라 한 파일로 묶는다.
#   사용: make-tarball.sh <llama.cpp 저장소 폴더> <태그> <내보낼 폴더>
# 같은 소스면 언제 만들어도 같은 바이트가 나오게(파일 순서·시각·소유자 고정) 묶는다.
set -euo pipefail
SRC=$(cd "$1" && pwd); TAG=$2; OUT=$(mkdir -p "$3" && cd "$3" && pwd)
WORK=$(mktemp -d); trap 'rm -rf "$WORK"' EXIT
D="$WORK/llama.cpp"
mkdir -p "$D"
cp "$SRC/LICENSE" "$SRC/CMakeLists.txt" "$D/"
cp -r "$SRC/cmake" "$SRC/include" "$SRC/src" "$D/"
# ggml: 공통 부분 + CPU 백엔드만(다른 백엔드는 꺼져 있어 CMake가 들여다보지 않는다)
mkdir -p "$D/ggml/src"
cp "$SRC/ggml/CMakeLists.txt" "$D/ggml/"
cp -r "$SRC/ggml/cmake" "$SRC/ggml/include" "$D/ggml/"
find "$SRC/ggml/src" -maxdepth 1 -type f -exec cp {} "$D/ggml/src/" \;
cp -r "$SRC/ggml/src/ggml-cpu" "$D/ggml/src/"
# vendor: CMake가 늘 add_subdirectory 하지만 llama·ggml은 쓰지 않는다.
# hash는 소스째, 나머지(헤더만 있는 라이브러리)는 CMakeLists.txt만 둔다
mkdir -p "$D/vendor"
cp "$SRC/vendor/CMakeLists.txt" "$D/vendor/"
cp -r "$SRC/vendor/hash" "$D/vendor/"
for v in miniaudio nlohmann sheredom stb; do mkdir -p "$D/vendor/$v"; cp "$SRC/vendor/$v/CMakeLists.txt" "$D/vendor/$v/"; done
echo "$TAG" > "$D/NUNGIL_TAG"
NAME="llama.cpp-$TAG.tar.xz"
( cd "$WORK" && find llama.cpp -type f -print0 | LC_ALL=C sort -z | \
  tar --null -T - --mtime='2026-01-01 00:00:00 UTC' --owner=0 --group=0 --numeric-owner --mode='u=rwX,go=rX' -cf - | xz -9e -T1 > "$OUT/$NAME" )
echo "$OUT/$NAME"
ls -l "$OUT/$NAME" | awk '{print $5}'
sha256sum "$OUT/$NAME" | cut -d' ' -f1
( cd "$WORK" && find llama.cpp -type f | wc -l )
