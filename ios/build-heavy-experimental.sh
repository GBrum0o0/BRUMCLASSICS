#!/usr/bin/env bash
set -euo pipefail

# Build pinned heavy cores in the same job as the IPA (all compiled without JIT
# for standard sideloaded iOS). Package inclusion is not gameplay/device
# acceptance. Never reuse an expiring CI artifact.
if [ "$#" -ne 2 ]; then
  echo "usage: $0 <ppsspp|flycast|dolphin|azahar> <app-directory>" >&2
  exit 2
fi

CORE="$1"
APP="$2"
SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
SOURCE="$SCRIPT_DIR/build/${CORE}-core"
BUILD="$SCRIPT_DIR/build/${CORE}-ios"
case "$CORE" in
  ppsspp)
    REPOSITORY=https://github.com/libretro/ppsspp.git
    COMMIT=7b4ddb426bbe9e287bb7f19b0cfaebb4ea0d41d8
    TARGET=ppsspp_libretro
    LIBRARY=ppsspp_libretro_ios.dylib
    LICENSE=LICENSE.TXT
    LICENSE_OUT=PPSSPP-LICENSE.txt
    ;;
  flycast)
    REPOSITORY=https://github.com/flyinghead/flycast.git
    COMMIT=59ed35a7ea7c1940d4c8ac221a662d0e6d6dc9ea
    TARGET=flycast_libretro
    LIBRARY=flycast_libretro_ios.dylib
    LICENSE=LICENSE
    LICENSE_OUT=Flycast-LICENSE.txt
    ;;
  dolphin)
    REPOSITORY=https://github.com/libretro/dolphin.git
    COMMIT=4d23cf151640eb810cb1b8e9d9fc922cf59c0b87
    TARGET=dolphin_libretro
    LIBRARY=dolphin_libretro_ios.dylib
    LICENSE=LICENSES/GPL-2.0-or-later.txt
    LICENSE_OUT=Dolphin-LICENSE.txt
    ;;
  azahar)
    REPOSITORY=https://github.com/azahar-emu/azahar.git
    COMMIT=9e6f523a57fac9564ac0bf8286db3c3702d301ec
    TARGET=citra_libretro
    OUTPUT_STEM=azahar_libretro
    LIBRARY=azahar_libretro_ios.dylib
    LICENSE=license.txt
    LICENSE_OUT=Azahar-LICENSE.txt
    ;;
  *) echo "unknown core: $CORE" >&2; exit 2 ;;
esac

test -d "$APP/Frameworks"
git clone --filter=blob:none "$REPOSITORY" "$SOURCE"
git -C "$SOURCE" checkout --detach "$COMMIT"
test "$(git -C "$SOURCE" rev-parse HEAD)" = "$COMMIT"
git -C "$SOURCE" submodule update --init --recursive --depth 1

COMMON_FLAGS=(
  -G Xcode
  -DCMAKE_SYSTEM_NAME=iOS
  -DCMAKE_SYSTEM_PROCESSOR=arm64
  -DCMAKE_POLICY_VERSION_MINIMUM=3.5
  -DCMAKE_OSX_SYSROOT=iphoneos
  -DCMAKE_OSX_ARCHITECTURES=arm64
  -DCMAKE_OSX_DEPLOYMENT_TARGET=16.0
  -DCMAKE_XCODE_ATTRIBUTE_CODE_SIGNING_ALLOWED=NO
  -DCMAKE_XCODE_ATTRIBUTE_CODE_SIGNING_REQUIRED=NO
)

case "$CORE" in
  ppsspp)
    git -C "$SOURCE" apply --unidiff-zero "$SCRIPT_DIR/patches/ppsspp-ios-libretro.patch"
    cmake -DSOURCE_DIR="$SOURCE" -P "$SOURCE/git-version.cmake"
    test -f "$SOURCE/git-version.cpp"
    cmake -S "$SOURCE" -B "$BUILD" "${COMMON_FLAGS[@]}" \
      -DIOS=ON -DLIBRETRO=ON -DUSING_GLES2=ON -DMOBILE_DEVICE=ON \
      '-DOPENGL_LIBRARIES=-framework OpenGLES'
    ;;
  flycast)
    git -C "$SOURCE" apply --unidiff-zero "$SCRIPT_DIR/patches/flycast-ios-no-rec.patch"
    cmake -S "$SOURCE" -B "$BUILD" "${COMMON_FLAGS[@]}" \
      -DIOS=ON -DLIBRETRO=ON -DUSE_VULKAN=OFF \
      '-DCMAKE_C_FLAGS=-DIOS=1 -DTARGET_NO_REC=1' \
      '-DCMAKE_CXX_FLAGS=-DIOS=1 -DTARGET_NO_REC=1' \
      -DUSE_HOST_LIBZIP=OFF -DUSE_HOST_GLSLANG=OFF -DENABLE_CTEST=OFF
    ;;
  dolphin)
    git -C "$SOURCE" apply --unidiff-zero "$SCRIPT_DIR/patches/dolphin-generic-memtools.patch"
    cmake -S "$SOURCE" -B "$BUILD" "${COMMON_FLAGS[@]}" \
      -DIOS=ON -DLIBRETRO=ON -DENABLE_LTO=OFF \
      -DENABLE_VULKAN=OFF -DENABLE_GENERIC=ON
    ;;
  azahar)
    cmake -S "$SOURCE" -B "$BUILD" "${COMMON_FLAGS[@]}" \
      -DCMAKE_POSITION_INDEPENDENT_CODE=ON \
      -DCMAKE_C_FLAGS=-DIOS -DCMAKE_CXX_FLAGS=-DIOS \
      -DIOS=ON -DENABLE_LIBRETRO=ON \
      -DENABLE_OPENGL=OFF -DENABLE_VULKAN=OFF \
      -DENABLE_SOFTWARE_RENDERER=ON -DENABLE_BUILTIN_KEYBLOB=OFF \
      -DENABLE_OPT=OFF -DENABLE_LTO=OFF \
      -DENABLE_WEB_SERVICE=OFF -DENABLE_SCRIPTING=OFF \
      -DCITRA_USE_PRECOMPILED_HEADERS=OFF -DCITRA_WARNINGS_AS_ERRORS=OFF
    ;;
esac

cmake --build "$BUILD" --config Release --target "$TARGET" --parallel "$(sysctl -n hw.ncpu)"
CORE_PATH=$(find "$BUILD" -type f -name "${OUTPUT_STEM:-$TARGET}*.dylib" -print -quit)
test -n "$CORE_PATH"
cp "$CORE_PATH" "$APP/Frameworks/$LIBRARY"
cp "$SOURCE/$LICENSE" "$APP/Frameworks/$LICENSE_OUT"
chmod 755 "$APP/Frameworks/$LIBRARY"
file "$APP/Frameworks/$LIBRARY" | grep -q arm64

if [ "$CORE" = ppsspp ]; then
  # The host may move EAGL only after the pinned core confirms quiescence.
  # Consume nm output fully (grep -q can SIGPIPE nm under pipefail).
  xcrun nm -gU "$APP/Frameworks/$LIBRARY" | grep ' _brum_retro_stop_step$' > /dev/null
  python3 "$SCRIPT_DIR/prepare_ppsspp_assets.py" "$SOURCE" "$APP/Frameworks"
  for asset in flash0/font/ltn0.pgf flash0/font/jpn0.pgf ppge_atlas.zim lang/en_US.ini; do
    test -s "$APP/Frameworks/CoreAssets/PPSSPP/$asset"
  done
  test -s "$APP/Frameworks/PPSSPP-THIRD-PARTY.txt"
elif [ "$CORE" = dolphin ]; then
  mkdir -p "$APP/Frameworks/CoreAssets/dolphin-emu/Sys"
  ditto "$SOURCE/Data/Sys" "$APP/Frameworks/CoreAssets/dolphin-emu/Sys"
  test -n "$(find "$APP/Frameworks/CoreAssets/dolphin-emu/Sys" -type f -print -quit)"
  cp "$SOURCE/COPYING" "$APP/Frameworks/Dolphin-COPYING.txt"
  cp "$SOURCE/LICENSES/BSD-3-Clause.txt" "$APP/Frameworks/Dolphin-BSD-3-Clause.txt"
  cp "$SOURCE/LICENSES/CC0-1.0.txt" "$APP/Frameworks/Dolphin-CC0-1.0.txt"
  cp "$SOURCE/LICENSES/MIT.txt" "$APP/Frameworks/Dolphin-MIT.txt"
fi
