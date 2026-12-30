#!/usr/bin/env bash
# Builds build/app.apk with plain SDK tools (no Gradle).
#   ./build.sh           build
#   ./build.sh test      run every test/**/*Test.java (plain Java, main() with exit code)
#   ./build.sh screen [PlaceTest ...]   run the tests of the screen, test-screen/**/*Test.java (JUnit and Robolectric; Java 21 or newer).
#                        The first time it downloads their libraries, 400 MB, to deps/screen; nothing of them gets into an APK
#   ./build.sh update-api   write the public API of the modules anew, <module>/signatures.txt; test stops if it is another one
#   ./build.sh api29     build and check the dex against the Android 10 APIs (minSdk); needs platforms;android-29
#   ./build.sh install   build + adb install -r
#   ./build.sh release   build a zipaligned release APK; signed if RELEASE_KEYSTORE and RELEASE_KEYSTORE_PASS_FILE are set
#                        (needs a clean tree and tagged versions of the kit and of the speech library)
#   ./build.sh bundle    build the app bundle (AAB) for Google Play; signed with the same variables under the same conditions
#   ./build.sh sources   pack the committed sources together with the kit and the speech library
# SPEECH_DIR=none leaves reading aloud out of any of them; SPEECH_DIR=<folder> takes another copy of listen-read-speech.
set -euo pipefail
if [[ -n "${APP_EXTENSION:-}" && "$APP_EXTENSION" != /* ]]; then
    APP_EXTENSION="$PWD/$APP_EXTENSION"
fi
SPEECH_DIR="${SPEECH_DIR:-$(dirname "$0")/../speech}"
if [ "$SPEECH_DIR" = none ]; then
    SPEECH_DIR=
else
    [ -d "$SPEECH_DIR/service/src" ] || { echo "No speech library in $SPEECH_DIR. Run: git submodule update --init" >&2; exit 1; }
    SPEECH_DIR="$(realpath "$SPEECH_DIR")"
    [ -z "${SPEECH_LIBS:-}" ] || SPEECH_LIBS="$(realpath "$SPEECH_LIBS")"
fi
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
BT="$SDK/build-tools/${BUILD_TOOLS_VERSION:-35.0.0}"
PLATFORM="$SDK/platforms/android-36/android.jar"
# The version code follows from the version, so a newer version always installs over an older one.
VERSION=0.15.0
[[ "$VERSION" =~ ^(0|[1-9][0-9]?)\.(0|[1-9][0-9]?)\.(0|[1-9][0-9]?)$ ]] || { echo "Wrong version: $VERSION" >&2; exit 1; }
VERSION_CODE=$((BASH_REMATCH[1] * 10000 + BASH_REMATCH[2] * 100 + BASH_REMATCH[3]))
[ -f ../kit/test.sh ] || { echo "The kit is missing. Run: git submodule update --init" >&2; exit 1; }
if [ "${1:-}" = "sources" ]; then
    # The archive GitHub makes for a release leaves submodules out.
    name="audiobook-companion-$VERSION"
    rm -rf build/sources && mkdir -p "build/sources/$name/kit"
    git -C .. archive HEAD | tar -x -C "build/sources/$name"
    git -C ../kit archive "$(git rev-parse HEAD:kit)" | tar -x -C "build/sources/$name/kit"
    if [ -n "$SPEECH_DIR" ]; then
        mkdir -p "build/sources/$name/speech"
        git -C ../speech archive "$(git rev-parse HEAD:speech)" | tar -x -C "build/sources/$name/speech"
    fi
    tar -C build/sources --owner=0 --group=0 --sort=name -czf "build/$name-sources.tar.gz" "$name"
    rm -rf build/sources
    echo "Sources: $(pwd)/build/$name-sources.tar.gz"
    exit 0
fi
RELEASE=
[[ "${1:-}" != release && "${1:-}" != bundle ]] || RELEASE=1
if [ -n "$RELEASE" ] && [ -n "${RELEASE_KEYSTORE:-}" ]; then
    [ -f "$RELEASE_KEYSTORE" ] && [ -f "${RELEASE_KEYSTORE_PASS_FILE:-}" ] || {
        echo "RELEASE_KEYSTORE and RELEASE_KEYSTORE_PASS_FILE must name existing files" >&2; exit 1; }
    RELEASE_KEYSTORE="$(realpath "$RELEASE_KEYSTORE")"
    RELEASE_KEYSTORE_PASS_FILE="$(realpath "$RELEASE_KEYSTORE_PASS_FILE")"
    # The published sources are those of the commit, with the kit and the speech library it names.
    [ -z "$(git -C .. status --porcelain)" ] || {
        echo "A signed release needs a clean tree with the submodules of the commit (git submodule update)" >&2; exit 1; }
    # Without its own .git a submodule would answer with the tags of the app.
    for part in ../kit ${SPEECH_DIR:+"$SPEECH_DIR"}; do
        [ -e "$part/.git" ] && [ -n "$(git -C "$part" tag --points-at HEAD "v[0-9]*")" ] || {
            echo "A signed release needs a version of $part: a commit with a v* tag (git fetch --tags there)" >&2; exit 1; }
    done
fi
# Google Translate as a choice for the words the dictionary lacks. Its address is unofficial, which Google Play does not allow:
# the bundle has MyMemory only.
SEAM_SRC=src-google
[ "${1:-}" != "bundle" ] || SEAM_SRC=src-public
EXTENSION_SOURCES=()
EXTENSION_RES=()
TESTS=(test ../sound/test ../heard/test ../folder/test ../ahead/test ../ai/test)
# What the tests leave behind goes with the build and does not fill /tmp; test and screen may run at the same time
test_tmp() {
    rm -rf "build/tmp/$1" && mkdir -p "build/tmp/$1"
    TEST_TMP="-Djava.io.tmpdir=$PWD/build/tmp/$1"
}
EXTENSION_MANIFEST=
# An extension with a translation source of your own.
if [ -n "${APP_EXTENSION:-}" ]; then
    source "$APP_EXTENSION/extension.sh"
fi
if [ "$SEAM_SRC" = src-google ]; then
    EXTENSION_RES+=(res-google)
    TESTS+=(test-google)
fi
# Reading aloud: the library knows nothing of the app, and the app knows only the class Aloud.
ALOUD_SRC=src-silent
VARIANT=-silent
SPEECH_SOURCES=()
if [ -n "$SPEECH_DIR" ]; then
    ALOUD_SRC=src-aloud
    VARIANT=
    SPEECH_SOURCES=("$SPEECH_DIR"/{core,android,english,service}/src)
    EXTENSION_RES+=("$SPEECH_DIR/service/res")
    [ ! -d test-aloud ] || TESTS+=(test-aloud)
fi
SOURCES=(src ../sound/src ../heard/src ../folder/src ../ahead/src ../ai/src "$SEAM_SRC" "$ALOUD_SRC" "${SPEECH_SOURCES[@]}"
    ../kit/core/src ../kit/text/src ../kit/anki/src ../kit/ui/src "${EXTENSION_SOURCES[@]}")
LINK_MODE=(--debug-mode)
DEX_MODE=--debug
if [ -n "$RELEASE" ]; then
    LINK_MODE=()
    DEX_MODE=--release
fi

# sherpa-onnx: pinned release, checked on every build.
SHERPA=2.0.4
SHERPA_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/v$SHERPA"
SHERPA_JAR="deps/sherpa-onnx-jvm-$SHERPA.jar"
SHERPA_AAR="deps/sherpa-onnx-static-link-onnxruntime-$SHERPA.aar"
fetch() { # file, SHA-256, address of its folder
    local new="$1"
    if [ ! -f "$1" ]; then
        echo "Downloading $(basename "$1")"
        mkdir -p "$(dirname "$1")"
        new="$1.part"
        curl -fsSL --retry 3 --retry-max-time 300 -o "$new" "$3/$(basename "$1")"
    fi
    echo "$2  $new" | sha256sum -c --quiet - || { echo "Wrong SHA-256: $new. Delete the file and build again." >&2; exit 1; }
    [ "$new" = "$1" ] || mv "$new" "$1"
}
fetch "$SHERPA_JAR" fcafcfc2f038d3b6837f6169fb1a1ff58fa67d75dc1461b0045a9f40669df899 "$SHERPA_URL"
fetch "$SHERPA_AAR" 0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087 "$SHERPA_URL"

link_resources() {
    local dir="$1" apk="$2"
    shift 2
    local manifest=AndroidManifest.xml
    local packages=(--extra-packages io.github.bsamsonov.listenreadkit.ui --extra-packages io.github.bsamsonov.listenreadai)
    [ -z "$SPEECH_DIR" ] || packages+=(--extra-packages io.github.bsamsonov.listenreadspeech.service)
    if [ -n "$EXTENSION_MANIFEST$SPEECH_DIR" ]; then
        manifest="$dir/AndroidManifest.xml"
        local line
        while IFS= read -r line; do
            if [ -n "$EXTENSION_MANIFEST" ] && [[ "$line" =~ ^[[:space:]]*\<application([[:space:]]|\>|$) ]]; then
                cat "$EXTENSION_MANIFEST"
                printf '\n'
            fi
            [[ -z "$SPEECH_DIR" || ! "$line" =~ ^[[:space:]]*\</application\> ]] || cat src-aloud/service.xml
            printf '%s\n' "$line"
        done < AndroidManifest.xml > "$manifest"
    fi
    "$BT/aapt2" compile --dir res -o "$dir/app-res.zip"
    "$BT/aapt2" compile --dir ../kit/ui/res -o "$dir/kit-res.zip"
    "$BT/aapt2" compile --dir ../ai/res -o "$dir/ai-res.zip"
    local resources=("$dir/app-res.zip" "$dir/kit-res.zip" "$dir/ai-res.zip")
    local resource
    for resource in "${EXTENSION_RES[@]}"; do
        local archive="$dir/extension-res-${#resources[@]}.zip"
        "$BT/aapt2" compile --dir "$resource" -o "$archive"
        resources+=("$archive")
    done
    "$BT/aapt2" link -o "$apk" -I "$PLATFORM" --manifest "$manifest" --java "$dir/gen" \
        "${packages[@]}" --min-sdk-version 29 --target-sdk-version 36 \
        --version-code "$VERSION_CODE" --version-name "$VERSION" "${LINK_MODE[@]}" "$@" "${resources[@]}"
}

# What the modules show to the app is written down in <module>/signatures.txt: a new "public" is seen in the diff and is not made by chance.
module_api() { # "update" writes the lists anew
    local module path
    rm -rf build/api && mkdir -p build/api/tools
    javac --release 17 -d build/api/tools ../kit/tools/ApiSnapshot.java
    link_resources build/api build/api/r.apk
    for module in sound heard folder ahead ai; do
        path=../kit/core/src:../kit/text/src
        [ $module != folder ] || path+=:../heard/src
        [ $module != ahead ] || path+=:../heard/src:../sound/src
        [ $module != sound ] || path=../sound/src
        [ $module != ai ] || path+=:../kit/anki/src:../kit/ui/src:build/api/gen
        javac --release 17 -Xlint:-options -encoding UTF-8 -proc:only -implicit:none -processorpath build/api/tools -processor ApiSnapshot \
            -Aout="build/api/$module.kit" -classpath "$PLATFORM" -sourcepath "$path" $(find "../$module/src" -name '*.java')
        { echo "# What the module shows to the app, written by \"app/build.sh update-api\". Do not edit."; tail -n +2 "build/api/$module.kit"; } > "build/api/$module.txt"
        if [ "${1:-}" = update ]; then
            cp "build/api/$module.txt" "../$module/signatures.txt"
        elif ! diff -u "../$module/signatures.txt" "build/api/$module.txt"; then
            echo "Error: the public API of the module $module has changed. If the app needs that, run \"app/build.sh update-api\"." >&2
            exit 1
        fi
    done
    echo "Public API of the modules: OK"
}
if [ "${1:-}" = "update-api" ]; then
    module_api update
    exit 0
fi

if [ "${1:-}" = "test" ]; then
    # A class put into a package of the kit sees what is not its public API.
    if grep -rnE --include='*.java' '^[[:space:]]*package[[:space:]]+io\.github\.bsamsonov\.listenreadkit' \
        src ../sound/src ../heard/src ../folder/src ../ahead/src ../ai/src "$SEAM_SRC" src-aloud src-silent "${EXTENSION_SOURCES[@]}" "${TESTS[@]}"; then
        echo "Error: the package of the kit is only for the kit." >&2
        exit 1
    fi
    # The same with the packages of our modules; only their tests may be in them.
    for module in sound heard folder ahead ai; do
        others=()
        for m in sound heard folder ahead ai; do [ $m = $module ] || others+=("../$m/src"); done
        if grep -rnE --include='*.java' "^[[:space:]]*package[[:space:]]+io\.github\.bsamsonov\.listenread$module\b" src src-google src-public src-aloud src-silent "${others[@]}" "${EXTENSION_SOURCES[@]}"; then
            echo "Error: the package of a module is only for the module." >&2
            exit 1
        fi
    done
    module_api
    if grep -rnE --include='*.java' 'Log\.[a-z]+\(.*, *(e|ex|error|failure|cause)\)' \
        src ../sound/src ../heard/src ../folder/src ../ahead/src ../ai/src "$SEAM_SRC" src-aloud src-silent "${EXTENSION_SOURCES[@]}"; then
        echo "Error: the message of an exception may name the books of the reader: log Trace.of(e)." >&2
        exit 1
    fi
    # Both variants, whichever is built: the compiler lets an app use the internal classes of the kit.
    python3 -B ../kit/tools/check_app.py src ../heard/src ../folder/src ../ahead/src ../ai/src src-google src-public src-aloud src-silent \
        "${EXTENSION_SOURCES[@]}" "${TESTS[@]}"
    ../kit/test.sh
    [ -z "$SPEECH_DIR" ] || "$SPEECH_DIR/test.sh"
    # The Android code compiles against android.jar, the tests run without it.
    rm -rf build/test build/test-sound build/test-heard build/test-folder build/test-ahead build/test-ai && mkdir -p build/test/gen
    test_tmp test
    link_resources build/test build/test/r.apk
    find "${SOURCES[@]}" "${TESTS[@]}" build/test/gen -name '*.java' -print0 > build/test/sources.list
    mapfile -d '' java_sources < build/test/sources.list
    # The sound module knows nothing of the app and of the kit: it compiles without them.
    mkdir -p build/test-sound
    javac --release 17 -Xlint:-options -encoding UTF-8 -classpath "$PLATFORM" -d build/test-sound $(find ../sound/src -name '*.java')
    # Nor does the module of the text and its times know the app, and it knows no Android: only the words and the books of the kit.
    mkdir -p build/test-heard
    javac --release 17 -Xlint:-options -encoding UTF-8 -classpath build/test-heard -sourcepath ../kit/core/src:../kit/text/src -d build/test-heard \
        $(find ../heard/src -name '*.java')
    # The module of the folder and the places: no Android and no app either, only the text above and the kit.
    mkdir -p build/test-folder
    javac --release 17 -Xlint:-options -encoding UTF-8 -classpath build/test-heard -sourcepath ../kit/core/src:../kit/text/src -d build/test-folder \
        $(find ../folder/src -name '*.java')
    # The module that listens ahead of the voice: only the two above, no Android and no app.
    mkdir -p build/test-ahead
    javac --release 17 -Xlint:-options -encoding UTF-8 -classpath build/test-heard:build/test-sound -d build/test-ahead \
        $(find ../ahead/src -name '*.java')
    # The clipboard module sees Android, the compiled kit and its own resources, not those of the app.
    mkdir -p build/test-ai/gen
    echo '<manifest package="io.github.bsamsonov.listenreadai"/>' > build/test-ai/AndroidManifest.xml
    "$BT/aapt2" link -o build/test-ai/r.apk -I "$PLATFORM" --manifest build/test-ai/AndroidManifest.xml --java build/test-ai/gen build/test/ai-res.zip
    javac --release 17 -Xlint:-options -encoding UTF-8 -classpath "$PLATFORM:../kit/build/android/classes" -d build/test-ai \
        $(find build/test-ai/gen ../ai/src -name '*.java')
    javac --release 17 -Xlint:-options -encoding UTF-8 -classpath "$PLATFORM:../kit/build/test:$SHERPA_JAR" -d build/test \
        "${java_sources[@]}"
    for t in $(for d in "${TESTS[@]}"; do (cd "$d" && find . -name '*Test.java'); done | sort); do
        t="${t#./}"; t="${t%.java}"
        if [[ "$t" != *AndroidTest ]]; then
            java "$TEST_TMP" -cp build/test:../kit/build/test "${t//\//.}"
        else
            # These need the interfaces of Android; its classes are stubs, so it goes last.
            java "$TEST_TMP" -cp "build/test:../kit/build/test:$PLATFORM" "${t//\//.}"
        fi
    done
    exit 0
fi

if [ "${1:-}" = "screen" ]; then
    shift
    major="$(java -XshowSettings:properties -version 2>&1 | sed -n 's/^ *java.specification.version = //p')"
    [ "$major" -ge 21 ] 2>/dev/null || { echo "The Android 16 of the tests needs Java 21 or newer, this one is $major" >&2; exit 1; }
    while read -r sum url; do
        fetch "deps/screen/$(basename "$url")" "$sum" "$(dirname "$url")"
    done < test-screen/libs.txt
    rm -rf build/screen && mkdir -p build/screen/{gen,classes,tests/com/android/tools,libs}
    test_tmp screen
    for lib in deps/screen/*; do
        case "$lib" in
            *.aar) unzip -q -p "$lib" classes.jar > "build/screen/libs/$(basename "$lib" .aar).jar" ;;
            */android-all-*) ;;
            *.jar) ln -s "$(realpath "$lib")" build/screen/libs/ ;;
        esac
    done
    link_resources build/screen build/screen/app.apk -A test-screen/assets
    # The voice of the tests stands in the place of the class Aloud of the app, with the speech library and without it
    find "${SOURCES[@]}" build/screen/gen test-screen/voice -name '*.java' ! -path "$ALOUD_SRC/*/Aloud.java" > build/screen/sources.list
    javac --release 17 -Xlint:-options -encoding UTF-8 -classpath "$PLATFORM:$SHERPA_JAR" -d build/screen/classes @build/screen/sources.list
    javac --release 17 -Xlint:-options -encoding UTF-8 -classpath "build/screen/classes:build/screen/libs/*:$PLATFORM" -d build/screen/tests \
        $(find test-screen -name '*.java' ! -path 'test-screen/voice/*') $(find ../heard/test ../folder/test -name '*Insides.java')
    printf 'android_resource_apk=%s\nandroid_merged_manifest=%s\nandroid_custom_package=io.github.bsamsonov.audiobookcompanion\n' \
        "$PWD/build/screen/app.apk" "$PWD/$([ -f build/screen/AndroidManifest.xml ] && echo build/screen/)AndroidManifest.xml" \
        > build/screen/tests/com/android/tools/test_config.properties
    printf 'sdk=36\n' > build/screen/tests/robolectric.properties
    # By the names given, or all of them; each with its package
    mapfile -t tests < <(find test-screen -name '*Test.java' -printf '%P\n' | sed 's/\.java$//; s|/|.|g' | sort)
    if [ $# -gt 0 ]; then
        all=("${tests[@]}") tests=()
        for name in "$@"; do
            for test in "${all[@]}"; do [[ "$test" != *."$name" ]] || tests+=("$test"); done
        done
        [ "${#tests[@]}" = $# ] || { echo "No such test of the screen among: $*" >&2; exit 1; }
    fi
    opens=()
    for package in lang lang.reflect util util.concurrent io net; do opens+=("--add-opens=java.base/java.$package=ALL-UNNAMED"); done
    # The tests never go to the network: a request fails at once at a proxy that is not there
    offline=(-Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=9 -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=9)
    java "$TEST_TMP" "${opens[@]}" "${offline[@]}" --enable-native-access=ALL-UNNAMED -Djava.awt.headless=true -Dapp.classes="$PWD/build/screen/classes" \
        -Drobolectric.offline=true -Drobolectric.dependency.dir="$PWD/deps/screen" ${SCREEN_LOG:+-Drobolectric.logging=stderr} \
        -cp "build/screen/tests:build/screen/classes:build/screen/libs/*:$SHERPA_JAR:$PLATFORM" \
        org.junit.runner.JUnitCore "${tests[@]}"
    exit 0
fi

api29() {
    # Android 10 (minSdk): only Compat may use what came later.
    local jar="$SDK/platforms/android-29/android.jar"
    [ -f "$jar" ] || { echo "Android SDK Platform 29 is required (sdkmanager \"platforms;android-29\")" >&2; exit 1; }
    # javac also sees what the dex does not: constants of newer versions are copied into the code.
    rm -rf build/api29 && mkdir -p build/api29/compat/io/github/bsamsonov/audiobookcompanion \
        build/api29/compat/io/github/bsamsonov/listenreadkit/ui build/api29/classes
    cp build/classes/io/github/bsamsonov/audiobookcompanion/Compat*.class build/api29/compat/io/github/bsamsonov/audiobookcompanion/
    cp build/classes/io/github/bsamsonov/listenreadkit/ui/Compat*.class build/api29/compat/io/github/bsamsonov/listenreadkit/ui/
    local java_sources
    find "${SOURCES[@]}" build/gen -name '*.java' \
        ! -path src/io/github/bsamsonov/audiobookcompanion/Compat.java ! -path ../kit/ui/src/io/github/bsamsonov/listenreadkit/ui/Compat.java -print0 > build/api29/sources.list
    mapfile -d '' java_sources < build/api29/sources.list
    javac --release 17 -Xlint:-options -encoding UTF-8 -classpath "$jar:build/api29/compat:$SHERPA_JAR" -d build/api29/classes \
        "${java_sources[@]}"
    "$BT/dexdump" -d build/dex/classes.dex | python3 ../kit/tools/check_api.py "$jar" \
        --allow 'Lio/github/bsamsonov/audiobookcompanion/Compat;' --allow 'Lio/github/bsamsonov/audiobookcompanion/Compat$' \
        --allow 'Lio/github/bsamsonov/listenreadkit/ui/Compat;'
    echo "API 29: OK"
}

rm -rf build && mkdir -p build/gen build/classes build/dex
# WikDict en-ru, not in git
DICT=../kit/dict/en-ru.sqlite3
ASSET=../kit/assets/dict.tsv
if [ ! -f "$ASSET" ] || [ "$DICT" -nt "$ASSET" ] || [ ../kit/tools/build_dict.py -nt "$ASSET" ]; then
    [ -f "$DICT" ] || ../kit/tools/get_dict.sh
    mkdir -p ../kit/assets && python3 ../kit/tools/build_dict.py "$DICT" "$ASSET"
fi
rm -rf build/sample && mkdir -p build/sample && cp -r demo build/sample/
ALOUD_ASSETS=()
if [ -n "$SPEECH_DIR" ]; then
    mkdir -p build/speech-notices && cp "$SPEECH_DIR/notices/english.txt" build/speech-notices/speech-english.txt
    cp "$SPEECH_DIR/LICENSE" build/speech-notices/speech-license.txt
    ALOUD_ASSETS=(-A build/speech-notices)
    if [ -z "${SPEECH_LIBS:-}" ]; then
        "$SPEECH_DIR/tools/get_libs.sh" english
        SPEECH_LIBS="$SPEECH_DIR/bin/english-arm64"
    fi
fi
link_resources build build/base.apk -A ../kit/assets -A ../kit/dicts -A ../kit/notices -A notices -A build/sample "${ALOUD_ASSETS[@]}"
# Android's java.nio methods can have different return types from the host JDK (e.g. ByteBuffer.position).
unzip -q "$PLATFORM" 'java/nio/*.class' -d build/android-java
find "${SOURCES[@]}" build/gen -name '*.java' -print0 > build/sources.list
mapfile -d '' java_sources < build/sources.list
javac --release 17 --patch-module java.base=build/android-java -Xlint:-options -encoding UTF-8 -classpath "$PLATFORM:$SHERPA_JAR" -d build/classes \
    "${java_sources[@]}"
"$BT/d8" "$DEX_MODE" --min-api 29 --lib "$PLATFORM" --output build/dex "$SHERPA_JAR" $(find build/classes -name '*.class')
if [ -z "$SPEECH_DIR" ] && grep -q 'listenreadspeech' build/dex/classes.dex; then
    echo "Error: a build without reading aloud must have nothing of its library." >&2
    exit 1
fi
if [ "${1:-}" = "bundle" ]; then
    if grep -q 'translate\.googleapis' build/dex/classes.dex; then
        echo "Error: the unofficial address of Google Translate must not be in the bundle for Google Play." >&2
        exit 1
    fi
    # Google Play makes the APKs from the bundle, one for each CPU: every phone gets only its own library.
    SPEECH_ABIS="${SPEECH_ABIS:-arm64-v8a x86_64}"
fi
cp build/base.apk build/unsigned.apk
(cd build/dex && zip -q ../unsigned.apk classes.dex)
# Other CPUs need a stub for the APK to install. SPEECH_ABIS="arm64-v8a x86_64" adds the emulator.
for abi in arm64-v8a armeabi-v7a x86 x86_64; do
    mkdir -p "build/apk/lib/$abi"
    if [[ " ${SPEECH_ABIS:-arm64-v8a} " = *" $abi "* ]]; then
        unzip -p "$SHERPA_AAR" "jni/$abi/libsherpa-onnx-jni.so" > "build/apk/lib/$abi/libsherpa-onnx-jni.so"
    else
        : > "build/apk/lib/$abi/libempty.so"
    fi
    # The voice needs the instructions of newer arm64 processors, so other CPUs go without it.
    if [ -n "$SPEECH_DIR" ] && [ "$abi" = arm64-v8a ]; then
        cp "$SPEECH_LIBS/libptts_ffi.so" "$SPEECH_LIBS/libphononspeech.so" "build/apk/lib/$abi/"
        # Rust writes the folders of the one who built it into the library.
        if grep -aqE '/(home|Users)/' "build/apk/lib/$abi/libptts_ffi.so" "build/apk/lib/$abi/libphononspeech.so"; then
            echo "Error: the speech libraries carry the paths of a home folder; build them again without." >&2
            exit 1
        fi
    fi
done
if [ "${1:-}" = "bundle" ]; then
    BUNDLETOOL=1.18.3
    fetch "deps/bundletool-all-$BUNDLETOOL.jar" a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29 \
        "https://github.com/google/bundletool/releases/download/$BUNDLETOOL"
    "$BT/aapt2" convert --output-format proto -o build/proto.apk build/base.apk
    rm -rf build/bundle && mkdir -p build/bundle/manifest build/bundle/dex
    unzip -q build/proto.apk -d build/bundle
    mv build/bundle/AndroidManifest.xml build/bundle/manifest/
    cp build/dex/classes.dex build/bundle/dex/
    cp -r build/apk/lib build/bundle/
    (cd build/bundle && zip -q -r ../base.zip .)
    cat > build/bundle.json <<'EOF'
{
  "optimizations": {
    "splitsConfig": {"splitDimension": [{"value": "LANGUAGE", "negate": true}]},
    "uncompressNativeLibraries": {"enabled": true, "alignment": "PAGE_ALIGNMENT_16K"}
  },
  "compression": {"uncompressedGlob": ["assets/**.mp3"]}
}
EOF
    bundle="build/audiobook-companion-$VERSION$VARIANT.aab"
    java -jar "deps/bundletool-all-$BUNDLETOOL.jar" build-bundle --modules=build/base.zip --config=build/bundle.json --output="$bundle"
    if [ -n "${RELEASE_KEYSTORE:-}" ]; then
        alias="$(keytool -list -keystore "$RELEASE_KEYSTORE" -storepass:file "$RELEASE_KEYSTORE_PASS_FILE" | sed -n 's/^\([^,]*\),.*PrivateKeyEntry.*/\1/p' | head -1)"
        jarsigner -keystore "$RELEASE_KEYSTORE" -storepass:file "$RELEASE_KEYSTORE_PASS_FILE" "$bundle" "$alias" > /dev/null
        jarsigner -verify "$bundle" > /dev/null
    fi
    echo "AAB: $(pwd)/$bundle"
    exit 0
fi
(cd build/apk && zip -q -0 -r ../unsigned.apk lib)
if [ "${1:-}" = "release" ]; then
    "$BT/zipalign" -f -P 16 4 build/unsigned.apk build/app-release-unsigned.apk
    if [ -z "${RELEASE_KEYSTORE:-}" ]; then
        echo "APK: $(pwd)/build/app-release-unsigned.apk"
        exit 0
    fi
    apk="build/audiobook-companion-$VERSION$VARIANT.apk"
    "$BT/apksigner" sign --ks "$RELEASE_KEYSTORE" --ks-pass "file:$RELEASE_KEYSTORE_PASS_FILE" --out "$apk" build/app-release-unsigned.apk
    "$BT/apksigner" verify --print-certs "$apk"
    echo "APK: $(pwd)/$apk"
    exit 0
fi
"$BT/zipalign" -f -P 16 4 build/unsigned.apk build/aligned.apk
[ -f debug.keystore ] || keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
    -alias debug -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Audiobook Companion Debug" >/dev/null 2>&1
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android --ks-key-alias debug --out build/app.apk build/aligned.apk
echo "APK: $(pwd)/build/app.apk"
[ "${1:-}" != "api29" ] || api29
[ "${1:-}" != "install" ] || "$SDK/platform-tools/adb" install -r build/app.apk
