#!/usr/bin/env python3
"""Regression gate for the v1.3 launch crash.

Android instantiates every manifest component (activities, providers,
services, receivers) + appComponentFactory by reflection. R8 shrink can
strip a component's constructor/onCreate when code only references it
statically (v1.3: androidx FileProvider became ABSTRACT with no <init>,
so the app crashed before MainActivity on every launch).

This check parses the FINAL apk: manifest component class names via
aapt2 xmltree, then verifies in the dex that each class exists, is not
abstract, and has a public no-arg constructor.
Usage: check-manifest-components.py <apk>
"""
import os, re, subprocess, sys, tempfile, zipfile

BT = os.path.expanduser("~/workspace/tools/android-sdk/build-tools/34.0.0")
apk = sys.argv[1]

xml = subprocess.check_output(
    [f"{BT}/aapt2", "dump", "xmltree", apk, "--file", "AndroidManifest.xml"],
    text=True)
# component class names: android:name="..." on activity/provider/service/receiver
# + appComponentFactory. Permissions/features also use android:name but are
# dotted android.* names; keep only names that look like classes in our/vendor pkgs.
names = set()
for m in re.finditer(r'appComponentFactory[^=]*="([\w.]+)"', xml):
    names.add(m.group(1))
for m in re.finditer(r'android:name\([^)]*\)="([\w.]+)"', xml):
    n = m.group(1)
    if n.startswith(("dz.guelma.", "androidx.", "com.google.")) and n.rsplit(".",1)[1][:1].isupper():
        names.add(n)
assert names, "no components found in manifest"

with tempfile.TemporaryDirectory() as td:
    with zipfile.ZipFile(apk) as z:
        dexes = [n for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n)]
        for d in dexes:
            z.extract(d, td)
    dump = ""
    for d in dexes:
        dump += subprocess.check_output([f"{BT}/dexdump", os.path.join(td, d)],
                                        text=True, stderr=subprocess.DEVNULL)

# split dump into class blocks
blocks = {}
for part in re.split(r"\nClass #\d+", dump):
    m = re.search(r"Class descriptor\s+: 'L([\w/$]+);'", part)
    if m:
        blocks[m.group(1).replace("/", ".")] = part

failed = []
for n in sorted(names):
    b = blocks.get(n)
    if b is None:
        failed.append(f"{n}: MISSING from dex")
        continue
    acc = re.search(r"Access flags\s+: 0x[0-9a-f]+ \(([^)]*)\)", b)
    flags = acc.group(1) if acc else ""
    if "ABSTRACT" in flags:
        failed.append(f"{n}: ABSTRACT in dex (R8 stripped it)")
        continue
    if not re.search(r"name\s+: '<init>'\s*\n\s+type\s+: '\(\)V'\s*\n\s+access\s+: 0x[0-9a-f]+ \(PUBLIC CONSTRUCTOR\)", b):
        failed.append(f"{n}: no public no-arg constructor in dex")
        continue
    print(f"OK  {n}")

if failed:
    print("\nFAIL — manifest components Android cannot instantiate:")
    for f in failed:
        print("  " + f)
    sys.exit(1)
print(f"\nPASS {len(names)}/{len(names)} manifest components instantiable")
