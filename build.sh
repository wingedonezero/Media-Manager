#!/usr/bin/env bash
#
# build.sh — self-contained build & packaging for the Media-Manager (TMM fork).
#
# Downloads its own pinned JDK + Maven into ./.toolchain/ (gitignored), builds
# with a project-local Maven repository, and emits a runnable app under ./build/.
# Nothing is ever written outside this repository.
#
# Usage:
#   ./build.sh [build]      Build the runnable app  -> build/app/  (+ run.sh launcher)
#   ./build.sh run          Build if needed, then launch the GUI
#   ./build.sh dist         Build + package a standalone zip -> build/*-linux.zip
#   ./build.sh clean        Remove build/ and target/
#   ./build.sh clean --all  Also remove the downloaded toolchain (./.toolchain/)
#   ./build.sh help         Show this help
#
set -euo pipefail

# --- resolve repo root (this script lives at the repo root) ------------------
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT"

# --- pinned toolchain (checksums fetched from the official sources) ----------
JDK_VERSION="21.0.11+10"
JDK_TAG="jdk-21.0.11%2B10"   # '+' url-encoded for the GitHub release tag
JDK_ARCHIVE="OpenJDK21U-jdk_x64_linux_hotspot_21.0.11_10.tar.gz"
JDK_URL="https://github.com/adoptium/temurin21-binaries/releases/download/${JDK_TAG}/${JDK_ARCHIVE}"
JDK_SHA256="4b2220e232a97997b436ca6ab15cbf70171ecff52958a46159dfa5a8c44ca4de"

MVN_VERSION="3.9.9"
MVN_ARCHIVE="apache-maven-${MVN_VERSION}-bin.tar.gz"
MVN_URL="https://archive.apache.org/dist/maven/maven-3/${MVN_VERSION}/binaries/${MVN_ARCHIVE}"
MVN_SHA512="a555254d6b53d267965a3404ecb14e53c3827c09c3b94b5678835887ab404556bfaf78dcfe03ba76fa2508649dca8531c74bca4d5846513522404d48e8c4ac8b"

# --- layout (everything under the repo; all of it is gitignored) -------------
TOOLCHAIN="$ROOT/.toolchain"
JAVA_HOME="$TOOLCHAIN/jdk-${JDK_VERSION}"
MVN_HOME="$TOOLCHAIN/apache-maven-${MVN_VERSION}"
M2_REPO="$TOOLCHAIN/m2"
DL_CACHE="$TOOLCHAIN/downloads"
MVN="$MVN_HOME/bin/mvn"

BUILD="$ROOT/build"
APP="$BUILD/app"
DATA="$ROOT/.localdata"      # dev data/config/cache/logs — gitignored, persists rebuilds

export JAVA_HOME
export MAVEN_OPTS="${MAVEN_OPTS:-} -Xmx3g"

# --- tiny logging helpers ----------------------------------------------------
log()  { printf '\033[1;34m==>\033[0m %s\n' "$*"; }
warn() { printf '\033[1;33m[warn]\033[0m %s\n' "$*" >&2; }
die()  { printf '\033[1;31m[error]\033[0m %s\n' "$*" >&2; exit 1; }

usage() {
  cat <<EOF
build.sh — self-contained build & packaging for the Media-Manager (TMM fork)

Usage:
  ./build.sh [build]      Build the runnable app  -> build/app/  (+ run.sh launcher)
  ./build.sh run          Build if needed, then launch the GUI
  ./build.sh dist         Build + package a standalone zip -> build/*-linux.zip
  ./build.sh clean        Remove build/ and target/
  ./build.sh clean --all  Also remove the downloaded toolchain (./.toolchain/)
  ./build.sh help         Show this help

First build downloads Temurin JDK ${JDK_VERSION} + Maven ${MVN_VERSION} and the
Maven dependency cache into ./.toolchain/ (gitignored); later builds reuse them.
Dev data/config lives in ./.localdata/ (gitignored) and survives rebuilds.
Nothing is written outside this repository.
EOF
}

# --- platform guard ----------------------------------------------------------
require_linux_x64() {
  local os arch
  os="$(uname -s)"; arch="$(uname -m)"
  [ "$os" = "Linux" ]    || die "this script targets Linux (found: $os). Edit the pinned URLs/checksums for your platform."
  [ "$arch" = "x86_64" ] || die "this script targets x86_64 (found: $arch). Edit the pinned URLs/checksums for $arch."
}

# --- download + verify -------------------------------------------------------
fetch() {  # fetch <url> <dest>
  local url="$1" dest="$2"
  if command -v curl >/dev/null 2>&1; then
    curl -fL --retry 3 --connect-timeout 30 -o "$dest" "$url"
  elif command -v wget >/dev/null 2>&1; then
    wget -O "$dest" "$url"
  else
    die "need 'curl' or 'wget' to download the toolchain"
  fi
}

verify_sha() {  # verify_sha <file> <256|512> <expected-hex>
  local file="$1" algo="$2" expected="$3" actual
  case "$algo" in
    256) actual="$(sha256sum "$file" | awk '{print $1}')" ;;
    512) actual="$(sha512sum "$file" | awk '{print $1}')" ;;
    *)   die "verify_sha: unknown algo $algo" ;;
  esac
  [ "$actual" = "$expected" ] || die "checksum mismatch for $(basename "$file")
    expected: $expected
    actual:   $actual"
}

ensure_jdk() {
  [ -x "$JAVA_HOME/bin/javac" ] && return 0
  require_linux_x64
  mkdir -p "$DL_CACHE"
  local tgz="$DL_CACHE/$JDK_ARCHIVE"
  if [ ! -f "$tgz" ]; then
    log "Downloading Temurin JDK ${JDK_VERSION} (~190 MB, one time)"
    fetch "$JDK_URL" "$tgz.part" && mv "$tgz.part" "$tgz"
  fi
  log "Verifying JDK checksum"
  verify_sha "$tgz" 256 "$JDK_SHA256"
  log "Extracting JDK -> .toolchain/$(basename "$JAVA_HOME")"
  rm -rf "$JAVA_HOME"
  tar -xzf "$tgz" -C "$TOOLCHAIN"
  [ -x "$JAVA_HOME/bin/javac" ] || die "JDK extraction did not yield $JAVA_HOME"
}

ensure_maven() {
  [ -x "$MVN" ] && return 0
  mkdir -p "$DL_CACHE"
  local tgz="$DL_CACHE/$MVN_ARCHIVE"
  if [ ! -f "$tgz" ]; then
    log "Downloading Apache Maven ${MVN_VERSION} (one time)"
    fetch "$MVN_URL" "$tgz.part" && mv "$tgz.part" "$tgz"
  fi
  log "Verifying Maven checksum"
  verify_sha "$tgz" 512 "$MVN_SHA512"
  log "Extracting Maven -> .toolchain/$(basename "$MVN_HOME")"
  rm -rf "$MVN_HOME"
  tar -xzf "$tgz" -C "$TOOLCHAIN"
  [ -x "$MVN" ] || die "Maven extraction did not yield $MVN"
}

# --- build -------------------------------------------------------------------
mvn_build() {
  ensure_jdk
  ensure_maven
  mkdir -p "$M2_REPO"
  log "Building shaded jar (first run resolves deps; a couple of minutes)"
  "$MVN" -B -ntp -Dmaven.repo.local="$M2_REPO" -Dmaven.test.skip=true \
    -f "$ROOT/pom.xml" clean package
  log "Collecting runtime dependencies into target/lib"
  "$MVN" -B -ntp -Dmaven.repo.local="$M2_REPO" -Dmaven.test.skip=true \
    -f "$ROOT/pom.xml" dependency:copy-dependencies \
    -DoutputDirectory="$ROOT/target/lib" -DincludeScope=test
}

find_jar() {
  local jar
  jar="$(ls "$ROOT"/target/tinyMediaManager-*.jar 2>/dev/null \
         | grep -vE 'original-|-sources|-javadoc|-tests' | head -1 || true)"
  [ -n "$jar" ] || die "could not find the built shaded jar under target/ — did the build fail?"
  printf '%s' "$jar"
}

# Generates build/app/run.sh — runs the dev build with the bundled JDK and an
# isolated, persistent data dir. Relocatable: paths resolve from its own location.
write_dev_launcher() {
  local out="$1" jdk_dirname
  jdk_dirname="$(basename "$JAVA_HOME")"
  cat > "$out" <<EOF
#!/usr/bin/env bash
# Generated by build.sh — runs the dev build with the project's bundled JDK.
# Data/config/cache/logs are isolated to <repo>/.localdata (gitignored; persists).
set -euo pipefail
APPDIR="\$(cd "\$(dirname "\${BASH_SOURCE[0]}")" && pwd)"
REPO="\$(cd "\$APPDIR/../.." && pwd)"
JAVA="\$REPO/.toolchain/${jdk_dirname}/bin/java"
DATA="\$REPO/.localdata"
[ -x "\$JAVA" ] || { echo "bundled JDK missing — run ./build.sh first" >&2; exit 1; }
mkdir -p "\$DATA"
exec "\$JAVA" \\
  -Djava.library.path="\$APPDIR/native/linux" \\
  -Dtmm.contentfolder="\$DATA" \\
  -cp "\$APPDIR/tinyMediaManager.jar:\$APPDIR/lib/*" \\
  org.tinymediamanager.TinyMediaManager "\$@"
EOF
}

# Generates the standalone-bundle launcher (portable: data lives inside the folder).
write_dist_launcher() {
  cat > "$1" <<'EOF'
#!/usr/bin/env bash
# tinyMediaManager (fork) — standalone launcher. Portable: data/cache/logs live
# inside this folder. For a per-user data dir instead, create an empty file named
# ".userdir" next to this script.
set -euo pipefail
APPDIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$APPDIR"
exec "$APPDIR/runtime/bin/java" \
  -Djava.library.path="$APPDIR/native/linux" \
  -cp "$APPDIR/tinyMediaManager.jar:$APPDIR/lib/*" \
  org.tinymediamanager.TinyMediaManager "$@"
EOF
}

assemble_app() {
  local jar version
  jar="$(find_jar)"
  version="$(basename "$jar" .jar)"; version="${version#tinyMediaManager-}"
  log "Assembling runnable app -> build/app"
  rm -rf "$APP"; mkdir -p "$APP"
  cp "$jar"                      "$APP/tinyMediaManager.jar"
  cp -r "$ROOT/target/lib"       "$APP/lib"
  cp -r "$ROOT/native"           "$APP/native"
  cp -r "$ROOT/templates"        "$APP/templates"
  cp "$ROOT/external-tools.json" "$APP/"   # required at CWD for git builds (addon downloads)
  cp "$ROOT/dbmigrator.jar"      "$APP/"
  write_dev_launcher "$APP/run.sh"; chmod +x "$APP/run.sh"
  printf '%s\n' "$version" > "$BUILD/.version"
  log "Built tinyMediaManager ${version}"
  log "Launch it:  ./build.sh run    (or run build/app/run.sh on your desktop)"
}

build_dist() {
  mvn_build
  assemble_app
  local version stage zipname
  version="$(cat "$BUILD/.version")"
  stage="$BUILD/stage/tinyMediaManager"
  log "Staging standalone bundle"
  rm -rf "$BUILD/stage"; mkdir -p "$stage"
  cp -r "$APP/." "$stage/"
  rm -f "$stage/run.sh"                       # dev launcher is not for the portable bundle
  log "Adding a slimmed JDK runtime"
  cp -r "$JAVA_HOME" "$stage/runtime"
  rm -rf "$stage/runtime/jmods" "$stage/runtime/man" "$stage/runtime/demo" \
         "$stage/runtime/include" "$stage/runtime/lib/src.zip"
  write_dist_launcher "$stage/tinyMediaManager.sh"; chmod +x "$stage/tinyMediaManager.sh"
  zipname="tinyMediaManager-fork-${version}-linux.zip"
  log "Zipping -> build/${zipname}"
  rm -f "$BUILD/$zipname"
  ( cd "$BUILD/stage" && zip -rqy "$BUILD/$zipname" tinyMediaManager )
  rm -rf "$BUILD/stage"
  log "Standalone bundle ready: build/${zipname}"
}

cmd_run() {
  if [ ! -x "$APP/run.sh" ]; then
    mvn_build
    assemble_app
  fi
  exec "$APP/run.sh" "$@"
}

cmd_clean() {
  log "Removing build/ and target/"
  rm -rf "$BUILD" "$ROOT/target"
  if [ "${1:-}" = "--all" ]; then
    log "Removing toolchain (./.toolchain/)"
    rm -rf "$TOOLCHAIN"
  fi
  log "Clean. (./.localdata is left untouched — it holds your test config/keys.)"
}

# --- dispatch ----------------------------------------------------------------
cmd="${1:-build}"
case "$cmd" in
  build)         mvn_build; assemble_app ;;
  dist)          build_dist ;;
  run)           shift || true; cmd_run "$@" ;;
  clean)         shift || true; cmd_clean "${1:-}" ;;
  help|-h|--help) usage ;;
  *)             die "unknown command: $cmd  (try: ./build.sh help)" ;;
esac
