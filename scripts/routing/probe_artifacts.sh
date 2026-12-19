#!/usr/bin/env bash
# R1a evidence: what Rallista and MapMap actually publish on Maven Central.
# Prints facts only; nothing is chosen here. Run on GitHub Actions (the sandbox cannot reach Maven Central).
set -uo pipefail
OUT=${1:-routing-probe}; mkdir -p "$OUT"; cd "$OUT"
M=https://repo1.maven.org/maven2
list() { curl -fsS -m 60 "$M/$1/" | grep -oE 'href="[^"]+"' | sed 's/href="//;s/"$//' | grep -v '^\.\./' ; }
echo "## directory listings"
for g in io/github/rallista ai/mapmap; do echo "### $g"; list "$g" || echo "(not listable)"; done
for a in io/github/rallista/valhalla-mobile io/github/rallista/valhalla-models io/github/rallista/valhalla-models-config ai/mapmap/valhalla-engine; do
  echo "### $a metadata"; curl -fsS -m 60 "$M/$a/maven-metadata.xml" | tr -d '\n' | sed 's/></>\n</g' | grep -E 'latest|release|<version>|lastUpdated' ; echo
done
fetch_latest() {  # $1 path
  local a=$1 v; v=$(curl -fsS -m 60 "$M/$a/maven-metadata.xml" | grep -oE '<release>[^<]+' | sed 's/<release>//')
  [ -z "$v" ] && v=$(curl -fsS -m 60 "$M/$a/maven-metadata.xml" | grep -oE '<version>[^<]+' | tail -1 | sed 's/<version>//')
  echo "### $a latest=$v"; list "$a/$v"
  n=$(basename "$a"); mkdir -p "$n-$v"; cd "$n-$v"
  for f in $(list "$a/$v" | grep -E '\.(aar|jar|pom|module)$'); do curl -fsS -m 300 -O "$M/$a/$v/$f" || echo "FAILED $f"; done
  ls -l; cd ..
}
for a in io/github/rallista/valhalla-mobile io/github/rallista/valhalla-models io/github/rallista/valhalla-models-config ai/mapmap/valhalla-engine; do fetch_latest "$a"; done
echo "## pom dependencies"
for p in */*.pom; do echo "### $p"; grep -E '<(groupId|artifactId|version|scope|name|url)>|<license|<name>' "$p" | tr -s ' ' | head -60; done
echo "## aar contents"
for aar in */*.aar; do echo "### $aar ($(stat -c %s "$aar") bytes)"; unzip -l "$aar" | awk '{print $1, $4}' | grep -E 'jni/|\.so|classes\.jar|AndroidManifest|proguard' ; done
echo "## class listing"
for aar in */*.aar; do d=$(mktemp -d); unzip -q -o "$aar" classes.jar -d "$d" 2>/dev/null && { echo "### $aar"; unzip -l "$d/classes.jar" | awk '{print $4}' | grep '\.class$' | grep -v '\$' | head -80; }; done
echo "## pyvalhalla versions"; pip index versions pyvalhalla 2>&1 | head -5
echo "## docker ghcr valhalla tags"; (docker manifest inspect ghcr.io/valhalla/valhalla-scripted:latest >/dev/null 2>&1 && echo "valhalla-scripted:latest exists") || echo "no latest scripted image reachable"
