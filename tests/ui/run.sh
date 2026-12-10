#!/usr/bin/env bash
# Optional Android View tests and rendered screenshots. No device is contacted.
set -euo pipefail
project_root="$(cd "$(dirname "$0")/../.." && pwd)"
ui_work="${ACTIONCAM_UI_WORK:-$project_root/build/ui-tests}"
mkdir -p "$ui_work"
ui_work="$(cd "$ui_work" && pwd)"
sdk_root="${ANDROID_SDK_ROOT:-$project_root/tools/sdk}"
android_jar="${ANDROID_JAR:-$(find "$sdk_root" -name android.jar -print -quit)}"
test -f "$android_jar" && test -f "$project_root/tools/libvlc/classes.jar" || {
  echo "Prepare the SDK and LibVLC runtime as documented in README.md, then run ./build.sh first."
  exit 1
}
test -d "$project_root/build/generated" || { echo "Run ./build.sh once to generate the runtime resource classes."; exit 1; }
python3 - "$ui_work" <<'PYBOOT'
from pathlib import Path
import hashlib,sys,tarfile,urllib.request
work=Path(sys.argv[1])
version='3.9.9'
if not (work/f'apache-maven-{version}/bin/mvn').exists():
    url=f'https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/{version}/apache-maven-{version}-bin.tar.gz'
    data=urllib.request.urlopen(url,timeout=60).read()
    expected=urllib.request.urlopen(url+'.sha512',timeout=30).read().decode().split()[0]
    if hashlib.sha512(data).hexdigest()!=expected: raise SystemExit('Maven archive checksum mismatch')
    archive=work/'maven.tar.gz'
    archive.write_bytes(data)
    with tarfile.open(archive) as tf: tf.extractall(work,filter='data')
PYBOOT
"$ui_work/apache-maven-3.9.9/bin/mvn" -B -q -f "$project_root/tests/ui/pom.xml" \
  "-Dmaven.repo.local=$ui_work/m2" org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies \
  "-DoutputDirectory=$ui_work/deps"
cd "$ui_work"
mkdir -p classes extracted screenshots
python3 - <<'PYAAR'
from pathlib import Path
from zipfile import ZipFile
for p in Path('deps').glob('*.aar'):
    with ZipFile(p) as z: Path('extracted',p.stem+'.jar').write_bytes(z.read('classes.jar'))
PYAAR
cp_path="$android_jar:$project_root/tools/libvlc/classes.jar"
for f in deps/*.jar extracted/*.jar "$project_root"/tools/libvlc/deps/*.jar; do cp_path="$cp_path:$f"; done
mapfile -t sources < <(rg --files "$project_root/src/core" "$project_root/src/android" "$project_root/build/generated" "$project_root/tests/ui/src" -g '*.java' -g '!Cli.java')
javac --release 8 -cp "$cp_path" -d classes "${sources[@]}"
java --enable-native-access=ALL-UNNAMED -Djava.awt.headless=true \
  -Drobolectric.dependency.repo.url=https://repo.maven.apache.org/maven2 "-Dmaven.repo.local=$ui_work/m2" \
  -cp "classes:$cp_path" org.junit.runner.JUnitCore cz.actioncam.CaptureUiTest
