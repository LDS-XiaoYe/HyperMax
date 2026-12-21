"""Build the local, debug-signed M10-R companion with the Android SDK and QAIRT 2.47."""
import hashlib
import os
from pathlib import Path
import subprocess
import sys
from zipfile import ZipFile, ZIP_DEFLATED

camera, headers, runtime = map(lambda p: Path(p).resolve(), sys.argv[1:])
sdk = Path(os.environ["ANDROID_HOME"])
bt = sdk / "build-tools/37.0.0"
android = sdk / "platforms/android-37.0/android.jar"
clang = sdk / "ndk/28.2.13676358/toolchains/llvm/prebuilt/windows-x86_64/bin/clang++.exe"
jdk = Path(os.environ["JAVA_HOME"]) / "bin"
os.chdir(Path(__file__).parent)
out = Path("build")
libs = out / "lib/arm64-v8a"
libs.mkdir(parents=True, exist_ok=True)
models = {
    "high": "486dfed1eb1819e5fbaa0920ee37c67ab62809cbcaa071adcdb335ae655c1d53",
    "low": "f72a4870e86a292eca8f66b83e0c5bb9154e541a049ef0bd4203eb8802bdeca0",
}

def run(*args):
    subprocess.run(args, check=True)

with ZipFile(runtime) as aar:
    names = ["libQnn" + lib + ".so" for lib in ("Htp", "System", "HtpV79Stub", "HtpV79Skel")]
    for name in names:
        (libs / name).write_bytes(aar.read("jni/arm64-v8a/" + name))

run(clang, "--target=aarch64-linux-android35", "-std=c++17", "-O2", "-static-libstdc++",
    "-fPIC", "-shared", "-fvisibility=hidden", "-I", headers, "render.cpp", "-L", libs,
    "-lQnnSystem", "-lQnnHtp", "-landroid", "-ljnigraphics", "-llog", "-Wl,--allow-shlib-undefined",
    "-Wl,-z,max-page-size=16384", "-Wl,--strip-all", "-o", libs / "libhmclassic.so")
run(jdk / "javac.exe", "--release", "17", "-cp", android, "-d", out / "classes", "RenderProvider.java")
run(jdk / "java.exe", "-cp", bt / "lib/d8.jar", "com.android.tools.r8.D8", "--min-api", "35",
    "--lib", android, "--output", out, out / "classes/com/hypermax/m10r/RenderProvider.class")
raw = out / "raw.apk"
run(bt / "aapt2.exe", "link", "--manifest", "AndroidManifest.xml", "-I", android, "-o", raw)
with ZipFile(raw, "a", ZIP_DEFLATED) as apk, ZipFile(camera) as src:
    apk.write(out / "classes.dex", "classes.dex")
    for name in names + ["libhmclassic.so"]:
        apk.write(libs / name, (libs / name).relative_to(out))
    for band, digest in models.items():
        name = f"styletrans_{band}_m10r.bin"
        member = src.getinfo("assets/legendary/models/" + name)
        if member.file_size != 39452672:
            raise ValueError(name)
        data = src.read(member)
        if hashlib.sha256(data).hexdigest() != digest:
            raise ValueError(name)
        apk.writestr("assets/" + name, data, compresslevel=9)

aligned = out / "aligned.apk"
apk = out / "HyperMax-M10R.apk"
run(bt / "zipalign.exe", "-f", "4", raw, aligned)
signer = (jdk / "java.exe", "-jar", bt / "lib/apksigner.jar")
run(*signer, "sign", "--ks", Path.home() / ".android/debug.keystore", "--ks-key-alias",
    "androiddebugkey", "--ks-pass", "pass:android", "--key-pass", "pass:android", "--out", apk, aligned)
run(*signer, "verify", "--print-certs", apk)
# The injected camera cannot necessarily query HyperMax itself on Android 11+.
cert = subprocess.check_output([jdk / "keytool.exe", "-exportcert", "-keystore",
    Path.home() / ".android/debug.keystore", "-alias", "androiddebugkey", "-storepass", "android"])
pin = Path("../../app/src/debug/assets/m10r.cert")
pin.parent.mkdir(parents=True, exist_ok=True)
pin.write_bytes(hashlib.sha256(cert).digest())
print(apk.resolve())
