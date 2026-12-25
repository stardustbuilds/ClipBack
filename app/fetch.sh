#!/bin/bash
# Downloads the speech models and engine from their publishers and checks them. About 170 MB.
set -euo pipefail; cd "$(dirname "$0")/src/main"
HF=https://huggingface.co; M=assets/model; L=jniLibs/arm64-v8a; mkdir -p $M $L
get(){ # sha256 file url
  [ -f "$2" ] && echo "$1  $2" | sha256sum -c --status && return
  curl -fL --retry 3 -o "$2" "$3"; echo "$1  $2" | sha256sum -c
}
K=$HF/csukuangfj/sherpa-onnx-streaming-zipformer-en-kroko-2025-08-06/resolve/main
get d4881c57449d581e0770fd53fa66c2fdc6cd167d92ece7c715e603defc96d9d4 $M/encoder.onnx $K/encoder.onnx
get 455ba38466fce8d5a57e7db68a323b684079ca4d9e1dd93a740d9b2429aae3b1 $M/decoder.onnx $K/decoder.onnx
get d406f616736350e2a7df3e39398b78eb2fc1a2ca6973a19d3853fa3227e25b52 $M/joiner.onnx $K/joiner.onnx
get 396dbeb5f4858875690716084f54e90d339679d0ba3e6b5b584f3d7589254d2d $M/tokens.txt $K/tokens.txt
get ad4a1802485d8b34c722d2a9d04249662f2ece5d28a7a039063ca22f515a789e $M/voice.onnx $HF/csukuangfj/speaker-embedding-models/resolve/main/nemo_en_titanet_small.onnx
# The engine's Android libraries, taken from its official sherpa-onnx 2.0.4 demo app.
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
get 368e17ce00a8e5b09d5119f1003031d95393cc339291e892ca3550e3abed2361 "$T/demo.apk" $HF/csukuangfj2/sherpa-onnx-apk/resolve/main/kws/2.0.4/sherpa-onnx-2.0.4-arm64-v8a-kws-en-gigaspeech-zipformer.apk
unzip -qoj "$T/demo.apk" lib/arm64-v8a/libonnxruntime.so lib/arm64-v8a/libsherpa-onnx-jni.so -d $L
echo "All set."
