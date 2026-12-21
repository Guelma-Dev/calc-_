# Releases

Signed APKs ship as ordered base64 text parts (the push channel is
text-only): `comptoir-v<version>.apk.b64.001`, `.002`, … — concatenating
them in order and base64-decoding yields the APK:

    cat comptoir-v1.3.1.apk.b64.* | base64 -d > comptoir-v1.3.1.apk

`../update.json` lists the parts as `apkParts` (raw.githubusercontent.com
URLs) with the APK `size` + `sha256`; the app reassembles and verifies
before prompting install. Push parts first, `update.json` last.
