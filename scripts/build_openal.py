import os
import subprocess
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / "app_pojavlauncher"
REVISION = "1e3764ed0622195b9fa1b67982daf93f5736420d"
ABIS = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")


def run(*args, cwd=None):
    subprocess.run(args, cwd=cwd, check=True)


def main():
    sdk = Path(os.environ.get("ANDROID_SDK_ROOT") or os.environ["ANDROID_HOME"])
    ndk = sdk / "ndk" / "27.3.13750724"
    if not ndk.is_dir():
        run("sdkmanager", "--install", "ndk;27.3.13750724")

    with tempfile.TemporaryDirectory() as directory:
        work = Path(directory)
        source = work / "openal-soft"
        run("git", "clone", "https://github.com/AngelAuraMC/openal-soft.git", str(source))
        run("git", "checkout", REVISION, cwd=source)
        run("git", "submodule", "update", "--init", "--recursive", cwd=source)

        backend = source / "alc/backends/oboe.cpp"
        original = backend.read_text()
        needle = "builder.setDirection(oboe::Direction::Input)\n"
        if original.count(needle) != 1:
            raise RuntimeError("Unexpected Oboe capture configuration")
        backend.write_text(original.replace(
            needle, needle + "        ->setInputPreset(oboe::InputPreset::VoiceCommunication)\n"
        ))

        libraries = {}
        for abi in ABIS:
            build = work / abi
            run(
                "cmake", "-S", str(source), "-B", str(build), "-G", "Ninja",
                "-DCMAKE_BUILD_TYPE=Release",
                f"-DCMAKE_TOOLCHAIN_FILE={ndk / 'build/cmake/android.toolchain.cmake'}",
                f"-DANDROID_ABI={abi}", "-DANDROID_PLATFORM=android-21",
                "-DANDROID_STL=c++_static",
                f"-DOBOE_SOURCE={source / 'oboe'}",
                "-DALSOFT_REQUIRE_OBOE=ON", "-DALSOFT_UTILS=OFF",
                "-DALSOFT_EXAMPLES=OFF", "-DALSOFT_TESTS=OFF",
                "-DALSOFT_INSTALL=OFF",
            )
            run("cmake", "--build", str(build), "--target", "OpenAL", "--parallel", "2")
            library = build / "libopenal.so"
            if not library.is_file():
                raise RuntimeError(f"OpenAL library not found for {abi}")
            libraries[abi] = library

        replaced = set()
        for abi, library in libraries.items():
            target = APP / "src/main/jniLibs" / abi / "libopenal.so"
            if target.is_file():
                target.write_bytes(library.read_bytes())
                replaced.add(abi)

        for archive in sorted((APP / "libs").rglob("*.aar")):
            with zipfile.ZipFile(archive) as original:
                entries = {
                    f"jni/{abi}/libopenal.so": abi for abi in ABIS
                    if f"jni/{abi}/libopenal.so" in original.namelist()
                }
                if not entries:
                    continue
                updated = work / archive.name
                with zipfile.ZipFile(updated, "w") as output:
                    for entry in original.infolist():
                        abi = entries.get(entry.filename)
                        if abi:
                            output.writestr(entry, libraries[abi].read_bytes())
                            replaced.add(abi)
                        else:
                            output.writestr(entry, original.read(entry))
            archive.write_bytes(updated.read_bytes())

        if replaced != set(ABIS):
            raise RuntimeError(f"Missing packaged OpenAL ABIs: {set(ABIS) - replaced}")
        print("Replaced OpenAL for " + ", ".join(sorted(replaced)))


if __name__ == "__main__":
    main()
