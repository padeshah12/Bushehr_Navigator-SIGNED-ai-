#!/usr/bin/env bash
# R1a evidence part 2: public API (sources), embedded Valhalla version, locales (Persian?) and graph tooling.
set -uo pipefail
M=https://repo1.maven.org/maven2
mkdir -p src && cd src
dl() { curl -fsS -m 300 -o "$2" "$M/$1" || echo "FAILED $1"; }
dl ai/mapmap/valhalla-engine/3.9.1-1/valhalla-engine-3.9.1-1-sources.jar mm-src.jar
dl io/github/rallista/valhalla-mobile/0.6.6/valhalla-mobile-0.6.6-sources.jar ra-src.jar
dl ai/mapmap/valhalla-engine/3.9.1-1/valhalla-engine-3.9.1-1.aar mm.aar
dl io/github/rallista/valhalla-mobile/0.6.6/valhalla-mobile-0.6.6.aar ra.aar
dl io/github/rallista/valhalla-mobile/0.6.6/valhalla-mobile-0.6.6.module ra.module
dl ai/mapmap/valhalla-engine/3.9.1-1/valhalla-engine-3.9.1-1.module mm.module
mkdir mm ra; unzip -q mm-src.jar -d mm; unzip -q ra-src.jar -d ra
echo "## sources identical?"; diff -r mm ra && echo "IDENTICAL source trees" || echo "DIFFERENT (diff above)"
echo "## sources (MapMap tree)"; for f in $(find mm -type f | sort); do echo "=== $f"; cat "$f"; done
echo "## .module (Rallista)"; cat ra.module | head -80
unzip -q -o mm.aar 'jni/*' -d mmaar; unzip -q -o ra.aar 'jni/arm64-v8a/*' -d raaar
for p in mmaar/jni/arm64-v8a/libvalhalla-wrapper.so raaar/jni/arm64-v8a/libvalhalla-wrapper.so; do
  echo "## $p $(stat -c %s $p) bytes"; file $p | cut -c1-200
  echo "version-looking strings:"; strings -n 5 $p | grep -E '^3\.[0-9]+\.[0-9]+(-|$)|valhalla.*3\.[0-9]+\.[0-9]+' | sort -u | head -8
  echo "locale strings:"; strings -n 4 $p | grep -E '^(fa|en)-[A-Z]{2}$' | sort -u | head -20
  echo "has .debug sections? $(readelf -S $p 2>/dev/null | grep -c '\.debug_')"
  echo "needed libs:"; readelf -d $p 2>/dev/null | grep NEEDED
done
echo "## pyvalhalla 3.9.1 tooling and locales"
python3 -m venv ../pv && ../pv/bin/pip -q install pyvalhalla==3.9.1 2>&1 | tail -2
../pv/bin/python - <<'PY'
import valhalla, os, glob
print("module file:", valhalla.__file__)
d = os.path.dirname(valhalla.__file__)
for root, dirs, files in os.walk(d):
    for f in files:
        if f.startswith("valhalla_") and "." not in f: print("bin:", os.path.join(root, f).replace(d, ""))
        if "locale" in root and f.endswith(".json"): print("locale:", f)
PY
../pv/bin/python -m valhalla --help 2>&1 | head -20
