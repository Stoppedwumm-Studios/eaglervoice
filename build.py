#!/usr/bin/env python3
"""Build both Minecraft 1.8.8 client mods and the Spigot signaling plugin."""
import os
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import shutil
import subprocess
from urllib.request import Request, urlopen
from zipfile import ZIP_DEFLATED, ZipFile

ROOT = Path(__file__).resolve().parent
BUILD = ROOT / "build"
CACHE = BUILD / "dependencies"
OUT = BUILD / "libs"
MAVEN = "https://repo.maven.apache.org/maven2"
WEBRTC = f"{MAVEN}/dev/onvoid/webrtc/webrtc-java/0.20.0/webrtc-java-0.20.0"
VERSION = "0.1.0"
PLATFORMS = (
    "linux-x86_64", "linux-aarch64", "linux-aarch32",
    "macos-x86_64", "macos-aarch64", "windows-x86_64",
)


def fetch(url):
    path = CACHE / url.rsplit("/", 1)[1]
    if not path.exists():
        print(f"Downloading {path.name}", flush=True)
        temporary = path.with_suffix(path.suffix + ".part")
        request = Request(url, headers={"User-Agent": "EaglerVoice-build/0.1"})
        with urlopen(request, timeout=60) as response, temporary.open("wb") as file:
            shutil.copyfileobj(response, file)
        temporary.replace(path)
    return path


def compile_java(name, modules, dependencies, source_set="main"):
    target = BUILD / "classes" / name
    shutil.rmtree(target, ignore_errors=True)
    target.mkdir(parents=True)
    sources = [str(file) for module in modules for file in
               sorted((ROOT / module / "src" / source_set / "java").rglob("*.java"))]
    javac = os.environ.get("JAVAC", "javac")
    subprocess.run([javac, "-source", "8", "-target", "8", "-encoding", "UTF-8", "-proc:none",
                    "-classpath", os.pathsep.join(map(str, dependencies)), "-d", str(target), *sources], check=True)
    return target


def package(name, content, dependencies=(), license_file=None):
    target = OUT / f"eaglervoice-{name}-{VERSION}.jar"
    with ZipFile(target, "w", ZIP_DEFLATED) as jar:
        jar.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n\r\n")
        for directory in content:
            for file in sorted(directory.rglob("*")):
                if file.is_file():
                    jar.write(file, file.relative_to(directory).as_posix())
        if license_file:
            jar.write(license_file, "META-INF/licenses/webrtc-java-LICENSE.txt")
        written = set(jar.namelist())
        for dependency in dependencies:
            with ZipFile(dependency) as source:
                for entry in source.namelist():
                    if not entry.endswith("/") and entry not in written and entry != "module-info.class":
                        jar.writestr(entry, source.read(entry))
                        written.add(entry)
    print(target.relative_to(ROOT), flush=True)


def main():
    CACHE.mkdir(parents=True, exist_ok=True)
    OUT.mkdir(parents=True, exist_ok=True)
    spigot = fetch("https://hub.spigotmc.org/nexus/content/repositories/snapshots/org/spigotmc/"
                   "spigot-api/1.8.8-R0.1-SNAPSHOT/spigot-api-1.8.8-R0.1-20160221.082514-43.jar")
    forge = fetch("https://maven.minecraftforge.net/net/minecraftforge/forge/"
                  "1.8.8-11.15.0.1655/forge-1.8.8-11.15.0.1655-universal.jar")
    mixin = fetch("https://maven.fabricmc.net/net/fabricmc/sponge-mixin/0.15.5+mixin.0.8.7/"
                  "sponge-mixin-0.15.5+mixin.0.8.7.jar")
    netty = fetch(f"{MAVEN}/io/netty/netty-all/4.0.23.Final/netty-all-4.0.23.Final.jar")
    gson = fetch(f"{MAVEN}/com/google/code/gson/gson/2.2.4/gson-2.2.4.jar")
    lwjgl = fetch("https://libraries.minecraft.net/org/lwjgl/lwjgl/lwjgl/2.9.4-nightly-20150209/"
                  "lwjgl-2.9.4-nightly-20150209.jar")
    webrtc = fetch(f"{WEBRTC}.jar")
    license_file = fetch("https://raw.githubusercontent.com/devopvoid/webrtc-java/v0.20.0/LICENSE")
    with ThreadPoolExecutor() as pool:
        natives = list(pool.map(fetch, (f"{WEBRTC}-{platform}.jar" for platform in PLATFORMS)))

    server = compile_java("server", ("common", "server"), [spigot])
    tests = compile_java("test", ("test",), [server, spigot])
    subprocess.run(["java", "-cp", os.pathsep.join(map(str, (tests, server, spigot))),
                    "net.stoppedwumm.eaglervoice.VoiceRoomTest"], check=True)
    package("spigot-1.8.8", [server, ROOT / "server/src/main/resources"])
    for loader, dependency in (("forge", forge), ("fabric", mixin)):
        classes = compile_java(loader, ("common", "client", loader), [dependency, netty, gson, lwjgl, webrtc])
        package(f"{loader}-1.8.8", [classes, ROOT / loader / "src/main/resources"],
                [webrtc, *natives], license_file)

    input_tests = compile_java("client-test", ("client",), [classes], source_set="test")
    subprocess.run(["java", "-cp", os.pathsep.join(map(str, (input_tests, classes))),
                    "net.stoppedwumm.eaglervoice.TalkControlTest"], check=True)


if __name__ == "__main__":
    main()
