#!/usr/bin/env bash
# Builds tinyMediaManager with everything it needs inside this folder.
#
#   ./build.sh                build         -> dist/tinyMediaManager/
#   ./build.sh run            build if there is none yet, then start it
#   ./build.sh zip            build, then   -> dist/tinyMediaManager-<version>-linux.zip
#   ./build.sh test [names]   run the unit tests; e.g. ./build.sh test TvShowTest
#   ./build.sh clean          remove the build, but keep your data and the toolchain
#   ./build.sh clean --all    the same, and remove the toolchain
#
# toolchain/  the JDK, Maven and all libraries; downloaded on the first run
# target/     Maven's intermediate files
# dist/       the finished program, with its own Java
#
# All three are ignored by git. Nothing is read from or written to any other
# folder. The program keeps its settings and database next to itself (data/,
# cache/, backup/, logs/, addons/); building again leaves these alone.
# Never run "mvn clean" by hand: tinyMediaManager's pom.xml empties dist/ then.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"
ROOT="$PWD"

JDK_VERSION="21.0.11+10"
JDK_URL="https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.11%2B10/OpenJDK21U-jdk_x64_linux_hotspot_21.0.11_10.tar.gz"
JDK_SHA256="4b2220e232a97997b436ca6ab15cbf70171ecff52958a46159dfa5a8c44ca4de"

MVN_VERSION="3.9.9"
MVN_URL="https://archive.apache.org/dist/maven/maven-3/${MVN_VERSION}/binaries/apache-maven-${MVN_VERSION}-bin.tar.gz"
MVN_SHA512="a555254d6b53d267965a3404ecb14e53c3827c09c3b94b5678835887ab404556bfaf78dcfe03ba76fa2508649dca8531c74bca4d5846513522404d48e8c4ac8b"

TOOLCHAIN="$ROOT/toolchain"
export JAVA_HOME="$TOOLCHAIN/jdk-$JDK_VERSION"
export MAVEN_OPTS="-Xmx3g"
MVN_HOME="$TOOLCHAIN/apache-maven-$MVN_VERSION"
APP="$ROOT/dist/tinyMediaManager"
# what a build puts into $APP - everything else in there belongs to the user
PROGRAM=(tinyMediaManager.jar tinyMediaManager.sh external-tools.json dbmigrator.jar lib runtime native templates)

log() { printf '==> %s\n' "$*"; }
die() { printf 'build.sh: %s\n' "$*" >&2; exit 1; }

# get <url> <sha256|sha512> <checksum>: download, verify and unpack into toolchain/
get() {
  local file="$TOOLCHAIN/downloads/${1##*/}"
  mkdir -p "$TOOLCHAIN/downloads"
  if [ ! -f "$file" ]; then
    log "Downloading ${1##*/}"
    curl -fL --retry 3 --connect-timeout 30 -o "$file.part" "$1"
    mv "$file.part" "$file"
  fi
  echo "$3  $file" | "${2}sum" --check --quiet || die "wrong checksum: $file (delete it and try again)"
  tar -xzf "$file" -C "$TOOLCHAIN"
}

toolchain() {
  [ "$(uname -sm)" = "Linux x86_64" ] || die "only set up for Linux x86_64"
  [ -x "$JAVA_HOME/bin/javac" ] || get "$JDK_URL" sha256 "$JDK_SHA256"
  [ -x "$MVN_HOME/bin/mvn" ] || get "$MVN_URL" sha512 "$MVN_SHA512"
}

mvn() {
  "$MVN_HOME/bin/mvn" -B -ntp -Dmaven.repo.local="$TOOLCHAIN/m2" "$@"
}

not_running() {
  if pgrep -f "^$APP/runtime/bin/java" >/dev/null; then
    die "tinyMediaManager is running from dist/ - close it first"
  fi
}

build() {
  not_running
  toolchain
  log "Building"
  rm -rf target # not "mvn clean": that also empties dist/, with the user's data in it
  mvn -q -Dmaven.test.skip=true package \
    dependency:copy-dependencies -DincludeScope=runtime -DoutputDirectory="$ROOT/target/lib"
  local jar
  jar="$(find target -maxdepth 1 -name 'tinyMediaManager-*.jar' ! -name '*-sources.jar' ! -name '*-tests.jar')"
  [ -f "$jar" ] || die "expected one program jar in target/, found: ${jar:-none}"

  not_running
  mkdir -p "$APP"
  # replaced as a whole, old versions of the libraries must not stay behind
  rm -rf "$APP/lib" "$APP/runtime"
  cp "$jar" "$APP/tinyMediaManager.jar"
  cp -r target/lib "$APP/lib"
  cp -r "$JAVA_HOME" "$APP/runtime"
  rm -rf "$APP"/runtime/{jmods,man,demo,include,lib/src.zip}
  # may hold files added by the user
  cp -r native templates "$APP/"
  cp external-tools.json dbmigrator.jar "$APP/"
  cat > "$APP/tinyMediaManager.sh" <<'LAUNCHER'
#!/usr/bin/env bash
# Starts tinyMediaManager. Settings and database are kept in this folder.
set -euo pipefail
APPDIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$APPDIR"
exec "$APPDIR/runtime/bin/java" \
  -Djava.library.path="$APPDIR/native/linux" \
  -cp "$APPDIR/tinyMediaManager.jar:$APPDIR/lib/*" \
  org.tinymediamanager.TinyMediaManager "$@"
LAUNCHER
  chmod +x "$APP/tinyMediaManager.sh"
  log "Done: dist/tinyMediaManager/tinyMediaManager.sh"
}

case "${1:-build}" in
  build)
    build
    ;;
  run)
    shift
    [ -x "$APP/tinyMediaManager.sh" ] || build
    exec "$APP/tinyMediaManager.sh" "$@"
    ;;
  zip)
    build
    version="$(sed -n 's|^    <version>\(.*\)-SNAPSHOT</version>.*|\1|p' pom.xml | head -1)"
    zip="$ROOT/dist/tinyMediaManager-$version-linux.zip"
    rm -f "$zip"
    (cd dist && zip -qry "$zip" "${PROGRAM[@]/#/tinyMediaManager/}")
    log "Done: ${zip#"$ROOT"/}"
    ;;
  test)
    shift
    toolchain
    names="$*"
    mvn -DskipTests=false ${names:+"-Dtest=${names// /,}"} test
    ;;
  clean)
    not_running
    rm -rf target
    for name in "${PROGRAM[@]}"; do rm -rf "${APP:?}/$name"; done
    rmdir "$APP" dist 2>/dev/null || true
    [ "${2:-}" != "--all" ] || rm -rf "$TOOLCHAIN"
    ;;
  *)
    sed -n '2,/^set /{/^set /d;s/^# \{0,1\}//;p}' "${BASH_SOURCE[0]}" >&2
    exit 2
    ;;
esac
