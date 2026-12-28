#!/bin/sh
# Builds the signed app and puts it in android-app/, which the container serves to phones as the update.
# Raise versionCode and versionName in app/build.gradle.kts first. Needs keystore.properties (see README.md).
set -eu
cd "$(dirname "$0")"
[ -f keystore.properties ] || { echo "keystore.properties is missing, so the app can't be signed." >&2; exit 1; }
${GRADLE:-./gradlew} :app:assembleRelease --console=plain -q
python3 - <<'PY'
import hashlib, json, re, shutil
gradle = open("app/build.gradle.kts").read()
apk = "app/build/outputs/apk/release/app-release.apk"
data = open(apk, "rb").read()
shutil.copyfile(apk, "../android-app/Credit-KeepAlive.apk")
info = {"code": int(re.search(r"versionCode = (\d+)", gradle)[1]), "version": re.search(r'versionName = "([^"]+)"', gradle)[1],
        "size": len(data), "sha256": hashlib.sha256(data).hexdigest()}
json.dump(info, open("../android-app/version.json", "w"), indent=2)
print(info)
PY
