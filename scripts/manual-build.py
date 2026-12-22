#!/usr/bin/env python3
"""Manual ProNet APK build without Gradle daemon (no localhost sockets)."""
import os, glob, shutil, subprocess, sys, zipfile

HOME = os.path.expanduser('~')
CACHE = f'{HOME}/workspace/.gradle-home/caches/modules-2/files-2.1'
SDK = f'{HOME}/workspace/android-sdk'
BT = f'{SDK}/build-tools/35.0.0'
JAVA = f'{HOME}/workspace/jdk21/bin/java'
JAVAC = f'{HOME}/workspace/jdk21/bin/javac'
KEYTOOL = f'{HOME}/workspace/jdk21/bin/keytool'
ANDROID_JAR = f'{SDK}/platforms/android-35/android.jar'
APP = f'{HOME}/workspace/pronet/app'
WORK = f'{HOME}/workspace/.pronet-build'
DEPS = f'{HOME}/workspace/.pronet-deps'
os.makedirs(DEPS, exist_ok=True)
import re as _re
VERSION_CODE = _re.search(r'versionCode\s*=\s*(\d+)', open(f'{HOME}/workspace/pronet/app/build.gradle.kts').read()).group(1)
EXPECTED_CERT_SHA256 = '2d811bc9a5c1ab3e69bedc354a968ea4878626807794610f7f464dbf6bf56f09'

def run(cmd):
    print('+', cmd[0], '...')
    env = dict(os.environ)
    env['PATH'] = f'{HOME}/workspace/jdk21/bin:' + env.get('PATH', '')
    r = subprocess.run(cmd, capture_output=True, text=True, env=env)
    if r.returncode != 0:
        print(r.stdout[-8000:]); print(r.stderr[-8000:])
        sys.exit(f'FAILED: {cmd[0]}')
    return r

def download(url, dest):
    if not os.path.exists(dest) or os.path.getsize(dest) < 1000:
        run(['curl', '-sL', '-o', dest, url])
    return dest

def cache_file(g, a, v, ext='jar'):
    hits = glob.glob(f'{CACHE}/{g}/{a}/{v}/*/{a}-{v}.{ext}')
    if not hits:
        hits = [h for h in glob.glob(f'{CACHE}/{g}/{a}/{v}/*/*.{ext}') if 'sources' not in h]
    if not hits:
        sys.exit(f'missing {g}:{a}:{v}')
    return hits[0]

# compiler + extra deps
compiler = download('https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-compiler-embeddable/2.3.10/kotlin-compiler-embeddable-2.3.10.jar', f'{DEPS}/kotlin-compiler.jar')
compose_plugin = download('https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-compose-compiler-plugin-embeddable/2.3.10/kotlin-compose-compiler-plugin-embeddable-2.3.10.jar', f'{DEPS}/compose-plugin.jar')
stdlib = download('https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-stdlib/2.3.10/kotlin-stdlib-2.3.10.jar', f'{DEPS}/kotlin-stdlib.jar')
reflect = download('https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-reflect/2.3.10/kotlin-reflect-2.3.10.jar', f'{DEPS}/kotlin-reflect.jar')
zxing = download('https://repo1.maven.org/maven2/com/google/zxing/core/3.5.3/core-3.5.3.jar', f'{DEPS}/zxing.jar')


# Transitive AARs the manual list previously missed. versionedparcelable is the
# superclass of androidx IconCompat; without it connect crashed with
# 'Failed resolution of Landroidx/core/graphics/drawable/IconCompat;'.
for _name, _url in [
    ('versionedparcelable', 'https://maven.google.com/androidx/versionedparcelable/versionedparcelable/1.1.1/versionedparcelable-1.1.1.aar'),
    ('lifecycle-livedata', 'https://maven.google.com/androidx/lifecycle/lifecycle-livedata/2.8.4/lifecycle-livedata-2.8.4.aar'),
]:
    _dir = f'{WORK}/aars/{_name}'
    if not os.path.exists(f'{_dir}/classes.jar'):
        _aar = download(_url, f'{DEPS}/{_name}.aar')
        os.makedirs(_dir, exist_ok=True)
        with zipfile.ZipFile(_aar) as _z:
            _z.extractall(_dir)

# jars: extracted AARs (incl. shapes, lifecycle-runtime-compose) + cache jars
jars = glob.glob(f'{WORK}/aars/*/classes.jar') + glob.glob(f'{WORK}/aars/*/libs/*.jar')
for g, a, v in [
    ('androidx.collection', 'collection-jvm', '1.4.4'),
    ('androidx.collection', 'collection-ktx', '1.4.4'),
    ('androidx.annotation', 'annotation-jvm', '1.8.1'),
    ('androidx.concurrent', 'concurrent-futures', '1.1.0'),
    ('androidx.lifecycle', 'lifecycle-common-jvm', '2.8.4'),
    ('com.google.guava', 'guava', '33.0.0-android'),
    ('com.google.guava', 'failureaccess', '1.0.2'),
    ('androidx.arch.core', 'core-common', '2.2.0'),
    ('org.jetbrains.kotlinx', 'kotlinx-coroutines-android', '1.8.1'),
    ('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm', '1.8.1'),
    ('org.jetbrains', 'annotations', '23.0.0'),
]:
    jars.append(cache_file(g, a, v))
jars += [zxing, stdlib]
print(len(jars), 'jars')

# resources (reuse compiled flats + link again for safety)
flats = sorted([p for p in glob.glob(f'{WORK}/compiled/*.zip')
                if os.path.basename(p).split('.')[0].isdigit() and os.path.basename(p)!='0.zip'],
               key=lambda p: int(os.path.basename(p).split('.')[0]))
# add shapes/lifecycle-compose res if present and not compiled
extra_res = []
for name in ('shapes', 'lifecycle-runtime-compose-android'):
    rd = f'{WORK}/aars/{name}/res'
    if os.path.isdir(rd) and os.listdir(rd):
        out = f'{WORK}/compiled/{name}.zip'
        run([f'{BT}/aapt2', 'compile', '--dir', rd, '-o', out])
        extra_res.append(out)

import xml.etree.ElementTree as ET
packages = []
for d in sorted(glob.glob(f'{WORK}/aars/*')):
    mf = f'{d}/AndroidManifest.xml'
    if os.path.exists(mf):
        try:
            pkg = ET.parse(mf).getroot().get('package')
            if pkg and pkg not in packages:
                packages.append(pkg)
        except Exception:
            pass

shutil.rmtree(f'{WORK}/gen', ignore_errors=True)
os.makedirs(f'{WORK}/gen', exist_ok=True)
_mf = open(f'{APP}/src/main/AndroidManifest.xml').read()
if 'package=' not in _mf.split('>',2)[1]:
    _mf = _mf.replace('<manifest ', '<manifest package="com.pronet.android" ', 1)
open(f'{WORK}/AndroidManifest.xml','w').write(_mf)
cmd = [f'{BT}/aapt2', 'link', '-o', f'{WORK}/resources.apk', '-I', ANDROID_JAR,
       '--manifest', f'{WORK}/AndroidManifest.xml', '--java', f'{WORK}/gen',
       '--min-sdk-version', '26', '--target-sdk-version', '35',
       '--version-code', VERSION_CODE, '--version-name', '1.0.0', '--auto-add-overlay',
       '--extra-packages', ':'.join(p for p in packages if p != 'com.pronet.android')]
import tempfile
app_res_out = f'{WORK}/compiled/app-res.zip'
_res_tmp = tempfile.mkdtemp()
shutil.copytree(f'{APP}/src/main/res', _res_tmp, dirs_exist_ok=True)
run([f'{BT}/aapt2', 'compile', '--dir', _res_tmp, '-o', app_res_out])
cmd += flats + extra_res + [app_res_out]
run(cmd)

shutil.rmtree(f'{WORK}/rclasses', ignore_errors=True)
os.makedirs(f'{WORK}/rclasses', exist_ok=True)
run([JAVAC, '-source', '17', '-target', '17', '-cp', ANDROID_JAR,
     '-d', f'{WORK}/rclasses'] + glob.glob(f'{WORK}/gen/**/*.java', recursive=True))
jars.append(f'{WORK}/rclasses')

shutil.rmtree(f'{WORK}/classes', ignore_errors=True)
os.makedirs(f'{WORK}/classes', exist_ok=True)
coroutines = cache_file('org.jetbrains.kotlinx', 'kotlinx-coroutines-core-jvm', '1.8.1')
trove = cache_file('org.jetbrains.intellij.deps', 'trove4j', '1.0.20200330')
annotations = cache_file('org.jetbrains', 'annotations', '23.0.0')
sources = glob.glob(f'{APP}/src/main/java/com/pronet/android/*.kt')
run([JAVA, '-Xmx2g', '-cp', ':'.join([compiler, stdlib, coroutines, trove, reflect, annotations]),
     'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
     '-classpath', ':'.join([ANDROID_JAR] + jars),
     '-Xplugin=' + compose_plugin, '-jvm-target', '17', '-module-name', 'pronet',
     '-d', f'{WORK}/classes'] + sources)

app_jar = f'{WORK}/app-classes.jar'
with zipfile.ZipFile(app_jar, 'w') as z:
    for root_dir in (f'{WORK}/classes', f'{WORK}/rclasses'):
        for path in glob.glob(root_dir + '/**/*.class', recursive=True):
            z.write(path, os.path.relpath(path, root_dir))

shutil.rmtree(f'{WORK}/dex', ignore_errors=True)
os.makedirs(f'{WORK}/dex', exist_ok=True)
run([f'{BT}/d8', '--lib', ANDROID_JAR, '--min-api', '26', '--output', f'{WORK}/dex',
     app_jar] + [j for j in jars if j.endswith('.jar')])

apk = f'{WORK}/pronet-unsigned.apk'
shutil.copy(f'{WORK}/resources.apk', apk)
# One ABI per APK (separate release asset per architecture, like UAC):
# PRONET_ABI=arm64-v8a (default, modern phones) or armeabi-v7a.
TARGET_ABI = os.environ.get('PRONET_ABI', 'arm64-v8a')
if TARGET_ABI not in ('arm64-v8a', 'armeabi-v7a'):
    sys.exit(f'Unsupported PRONET_ABI: {TARGET_ABI}')
native = []
for so in glob.glob(f'{WORK}/aars/*/jni/*/*.so'):
    abi = so.split('/')[-2]
    if abi == TARGET_ABI:
        native.append((abi, so))
if not native:
    sys.exit(f'No native libraries found for {TARGET_ABI}')
with zipfile.ZipFile(apk, 'a', zipfile.ZIP_DEFLATED) as z:
    for dex in sorted(glob.glob(f'{WORK}/dex/*.dex')):
        z.write(dex, os.path.basename(dex))
    # Geo data MUST ship in assets: routing references geosite: categories
    # and core start fails without geosite.dat/geoip.dat in filesDir.
    _aar = f'{APP}/libs/libv2ray.aar'
    with zipfile.ZipFile(_aar) as _az:
        for _geo in ('assets/geosite.dat', 'assets/geoip.dat'):
            z.writestr(_geo, _az.read(_geo), compress_type=zipfile.ZIP_DEFLATED)
    seen = set()
    for abi, so in native:
        arc = f'lib/{abi}/{os.path.basename(so)}'
        if arc not in seen:
            z.write(so, arc, compress_type=zipfile.ZIP_STORED); seen.add(arc)

aligned = f'{WORK}/pronet-aligned.apk'
run([f'{BT}/zipalign', '-f', '-P', '16', '4', apk, aligned])
# Stable signing key OUTSIDE temp/repo. Missing key = build stops; never
# silently generate a new key (that breaks update installs).
keystore = os.environ.get('PRONET_KEYSTORE', f'{HOME}/workspace/pronet-signing/pronet-release.keystore')
if not os.path.exists(keystore):
    sys.exit(f'Signing keystore missing: {keystore}. Refusing to generate a new key.')
ks_pass = os.environ.get('PRONET_STORE_PASSWORD', 'android')
key_alias = os.environ.get('PRONET_KEY_ALIAS', 'androiddebugkey')
key_pass = os.environ.get('PRONET_KEY_PASSWORD', 'android')
_abi_suffix = 'arm64' if TARGET_ABI == 'arm64-v8a' else 'armeabi-v7a'
out_apk = f'{HOME}/workspace/your_files/pronet-1.0.0-{VERSION_CODE}-{_abi_suffix}.apk'
run([f'{BT}/apksigner', 'sign', '--ks', keystore, '--ks-pass', f'pass:{ks_pass}',
     '--ks-key-alias', key_alias, '--key-pass', f'pass:{key_pass}',
     '--v1-signing-enabled', 'true', '--v2-signing-enabled', 'true',
     '--v3-signing-enabled', 'true', '--v1-signer-name', 'CERT', '--min-sdk-version', '21',
     '--out', out_apk, aligned])
_verify = run([f'{BT}/apksigner', 'verify', '--verbose', '--print-certs', '--min-sdk-version', '21', out_apk])
print(_verify.stdout)
if EXPECTED_CERT_SHA256 not in _verify.stdout:
    sys.exit('Certificate fingerprint mismatch vs previous releases! Refusing to ship.')
for _scheme in ('v1 scheme (JAR signing): true','v2 scheme (APK Signature Scheme v2): true','v3 scheme (APK Signature Scheme v3): true'):
    if _scheme not in _verify.stdout: sys.exit(f'Missing signature scheme: {_scheme}')
run([f'{BT}/zipalign', '-c', '-P', '16', '4', out_apk])
run(['python3', f'{HOME}/workspace/pronet/scripts/verify-dex.py', out_apk, f'{BT}/dexdump'])
shutil.copy(out_apk, f'{HOME}/workspace/your_files/pronet-1.0.0.apk')
print('APK:', out_apk, os.path.getsize(out_apk))
