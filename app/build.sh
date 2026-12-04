#!/bin/bash
# Compile l'appli « Citadelle » sans Gradle : aapt2 + javac + d8 + apksigner.
#
#   ./build.sh            -> build/citadelle.apk
#   ./build.sh install    -> compile puis installe sur la box (ANDROID_SERIAL obligatoire)
#
# Variables utiles (toutes facultatives sauf ANDROID_SERIAL pour « install ») :
#   ANDROID_HOME   dossier du SDK Android (par défaut : celui de Homebrew)
#   JAVA_HOME      un JDK 17
#   KEYSTORE       fichier de clé de signature (par défaut : ./signature.keystore, créé au premier passage)
#   KEYSTORE_PASS  mot de passe de cette clé (sinon il est demandé au clavier)
#   ANDROID_SERIAL adresse de la box, par exemple 192.168.1.42:5555
set -euo pipefail
cd "$(dirname "$0")"

export JAVA_HOME=${JAVA_HOME:-/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home}
export PATH="$JAVA_HOME/bin:$PATH"
SDK=${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}
BT=${BUILD_TOOLS:-$SDK/build-tools/34.0.0}
JAR=${ANDROID_JAR:-$SDK/platforms/android-34/android.jar}
KEYSTORE=${KEYSTORE:-signature.keystore}
OUT=build
for f in "$BT/aapt2" "$BT/d8" "$BT/apksigner" "$JAR"; do
  [ -e "$f" ] || { echo "Introuvable : $f — installez le SDK Android (voir le README) ou réglez ANDROID_HOME."; exit 1; }
done
rm -rf "$OUT" && mkdir -p "$OUT/res" "$OUT/classes" "$OUT/dex"

# Mot de passe de la clé : jamais écrit dans ce fichier.
if [ -z "${KEYSTORE_PASS:-}" ]; then
  read -r -s -p "Mot de passe de la clé de signature (6 caractères minimum) : " KEYSTORE_PASS; echo
fi
export KEYSTORE_PASS

# Clé de signature : gardez-la précieusement, elle permet de mettre l'appli à jour
# sans perdre les favoris. Elle ne doit jamais aller sur GitHub (.gitignore s'en charge).
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -keystore "$KEYSTORE" -alias citadelle \
    -storepass:env KEYSTORE_PASS -keypass:env KEYSTORE_PASS -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Citadelle, O=Famille, C=FR" >/dev/null 2>&1
  echo "Nouvelle clé de signature créée : $KEYSTORE"
fi

"$BT/aapt2" compile --dir res -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$JAR" --manifest AndroidManifest.xml -0 mp4 -A assets "$OUT/res.zip" --auto-add-overlay
javac --release 11 -encoding UTF-8 -classpath "$JAR" -d "$OUT/classes" $(find src -name '*.java') 2>&1 | grep -v "warning: \[options\]" || true
"$BT/d8" --release --min-api 29 --lib "$JAR" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q -j ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass env:KEYSTORE_PASS --key-pass env:KEYSTORE_PASS \
  --out "$OUT/citadelle.apk" "$OUT/aligned.apk"
ls -la "$OUT/citadelle.apk"

if [ "${1:-}" = "install" ]; then
  : "${ANDROID_SERIAL:?Indiquez l adresse de la box, par exemple : ANDROID_SERIAL=192.168.1.42:5555 ./build.sh install}"
  export ANDROID_SERIAL
  adb connect "$ANDROID_SERIAL" >/dev/null || true
  adb install -r "$OUT/citadelle.apk"
fi
