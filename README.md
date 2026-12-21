# Comptoir

Android POS for a neighbourhood grocery shop: barcode scanning (ML Kit,
EAN/UPC), embedded Open Food Facts catalog (~9.2k products with images),
cash/debt sales, customer debt ledger, invoices (PDF), in-app updates.

- Package: `dz.guelma.hanout` · Version 1.4.1 (code 7) · ARM only
  (arm64-v8a + armeabi-v7a; x86 emulator libs excluded)
- Build (no Gradle): first `./restore-binaries.sh` (decodes the `.b64`
  text files back to `vendor/*.aar|jar`, `assets/fonts/*.ttf`,
  `assets/catalog-off.json.gz` — binaries are stored as base64 because
  the push channel is text-only), then `./build.sh`. Needs JDK 17,
  Android build-tools 34, platform android-34, R8 jar, and the release
  keystore (`hanout.jks` + `keystore.properties`, never committed).
- Tests (JVM): MoneyTest, CatalogTest, BarcodeScanTest, UpdateCheckTest
  in `tests/`; launch gate: `tests/run-launch-test.sh` (Robolectric) +
  `tests/check-manifest-components.py <apk>` (every manifest component
  instantiable in the shrunk dex — regression gate for the v1.3
  FileProvider launch crash).
- Updates: the app checks
  https://raw.githubusercontent.com/Guelma-Dev/calc-_/main/update.json
  on launch. The APK ships as ordered base64 text parts
  (`releases/comptoir-v<version>.apk.b64.001`, `.002`, … listed in
  `update.json` as `apkParts`); the app downloads them in order,
  base64-decodes the concatenated stream, and verifies `size` +
  `sha256` before prompting install. Legacy single `apkUrl` still works.
  Publish a release: put the new parts in `releases/`, update
  `update.json` (versionCode, versionName, apkParts, notes, mandatory,
  size, sha256) — parts first, `update.json` last.

Product data/images: Open Food Facts (ODbL v1.0; images CC-BY-SA).
