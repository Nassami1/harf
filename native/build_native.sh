#!/bin/sh
# Build libharf.so (arm64-v8a). Needs: rust target aarch64-linux-android, Android NDK r27, clang+lld.
set -e
NDK=${NDK:-/workspace/work/sdk/android-ndk-r27c/toolchains/llvm/prebuilt/linux-x86_64}
TINYASR=${TINYASR:-../../tinyasr}
(cd $TINYASR && cargo build --release --features c-api --target aarch64-linux-android)
RT=$NDK/lib/clang/18/lib/linux
clang --target=aarch64-linux-android26 --sysroot=$NDK/sysroot -fuse-ld=lld -O2 -fPIC -shared -o libharf.so harf_jni.c \
  $TINYASR/target/aarch64-linux-android/release/libtinyasr.a $RT/aarch64/libunwind.a -L$RT/aarch64 \
  -Wl,--gc-sections -Wl,-z,max-page-size=16384 -llog -lm -ldl -nostdlib++ -rtlib=compiler-rt -resource-dir=$NDK/lib/clang/18 -Wl,--exclude-libs,ALL
llvm-strip-19 libharf.so 2>/dev/null || strip libharf.so
cp libharf.so ../app/src/main/jniLibs/arm64-v8a/
