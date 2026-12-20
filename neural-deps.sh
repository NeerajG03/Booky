#!/bin/bash
set -eu
fetch_booky_dependency() {
  if ! test -f "$1"; then
    curl -fSL --retry 2 "$3" -o "$1.tmp"
    mv "$1.tmp" "$1"
  fi
  echo "$2  $1" | shasum -a 256 -c -
}
repo=https://github.com/k2-fsa/sherpa-onnx/releases/download
fetch_booky_dependency build/prev.aar 67aa920e08c6fb6d784009ae8c58f8a151c59041bdf77fd90bbbe56eb9522975 "$repo/v1.12.23/sherpa-onnx-1.12.23.aar"

# Offline timing for imported English audiobooks.
asr=sherpa-onnx-zipformer-small-en-2023-06-26
mkdir -p build/alignment
fetch_booky_dependency build/alignment/model.tar.bz2 c8bff1091c26c49731cddbcd60ef18061142ea11523df1b73bf1b14451b9c15e "$repo/asr-models/$asr.tar.bz2"
if ! test -f build/bundle/assets/align/encoder.onnx; then
  tar xjf build/alignment/model.tar.bz2 -C build/alignment
  mkdir -p build/bundle/assets/align
  for role in decoder joiner encoder; do
    cp "build/alignment/$asr/$role-epoch-99-avg-1.int8.onnx" "build/bundle/assets/align/$role.onnx"
  done
  cp "build/alignment/$asr/tokens.txt" "build/alignment/$asr/README.md" build/bundle/assets/align/
fi
