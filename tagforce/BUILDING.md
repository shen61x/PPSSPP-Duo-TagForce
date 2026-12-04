# Building TagForce-Duo

The release APK is built on Fedora Linux x86-64 with exactly these tools:

| Tool | Version |
|---|---|
| JDK | Eclipse Temurin 17.0.21.1+2 |
| Android SDK platform / build tools | android-37.0 / 37.0.0 |
| Android NDK | 29.0.14206865 |
| CMake | 3.31.6 |
| Gradle / Android Gradle Plugin | 9.7.1 (wrapper) / 9.4.1 |

Only `arm64-v8a` is built (`DuoOptimized` variant, no debugging).

## 1. Source

```bash
git clone https://github.com/shen61x/PPSSPP-Duo-TagForce.git
cd PPSSPP-Duo-TagForce
# Check that a tag holds the released source: the result must equal "source tree" in its release notes.
python3 tagforce/tools/check-publication.py . --source-tree tagforce-v0.4.0    # 38f7db7390fa2d5aac6a627450dcfa0cf4795a38
git checkout tagforce-v0.4.0            # or the tag of the release you want to rebuild
git submodule update --init --recursive --depth 1 -- \
    assets/debugger ext/OpenXR-SDK ext/SPIRV-Cross ext/aemu_postoffice ext/armips ext/cpu_features \
    ext/discord-rpc ext/freetype ext/glslang ext/libadrenotools ext/libchdr ext/lua ext/miniupnp \
    ext/nanosvg ext/rapidjson ext/rcheevos ext/zstd ffmpeg
```

The "source tree" is the repository content without the publication files (`tagforce/`, our own `.github` files and the marked `.gitignore` block), i.e. exactly PPSSPP-Duo `duo-v0.13.0` plus the TagForce-Duo patches the APK was built from.

## 2. Build

```bash
export JAVA_HOME=/path/to/temurin-17.0.21.1+2
export ANDROID_HOME=/path/to/Android/Sdk
./gradlew --no-daemon -Pandroid.builder.sdkDownload=false \
    -PtagforceSourceId="$(git rev-parse --short=12 HEAD)" :android:assembleDuoOptimized
```

Result is `android/build/outputs/apk/duo/optimized/android-duo-optimized-unsigned.apk`. The Fedora build and the manual GitHub workflow pass the first 12 characters of the combined patch SHA-256 as `tagforceSourceId` (shown in Settings → System → Version). They also pass `tagforceMetadataDir` so the APK contains `assets/tagforce-duo-build.json`.

## 3. Sign with your own key

```bash
bt="$ANDROID_HOME/build-tools/37.0.0"
"$bt/zipalign" -P 16 -f 4 android/build/outputs/apk/duo/optimized/android-duo-optimized-unsigned.apk aligned.apk
"$bt/apksigner" sign --ks your-key.p12 --ks-type PKCS12 --ks-key-alias your-alias --out TagForce-Duo-custom-arm64.apk aligned.apk
"$bt/apksigner" verify --print-certs TagForce-Duo-custom-arm64.apk
```

An APK signed with your own key cannot update an installed official release (Android refuses a different certificate). Export your Tag Force 3 saves, uninstall, then install your build. The built-in updater (0.5.0 and later) of such a build never installs official releases either: it requires the same signing certificate as the installed app and reports "not signed with the same key".

## Maintainer build

The maintainer builds releases with `tagforce/tools/build-fedora.sh --auto`, which reconstructs this exact source from the released patches, checks patch checksums, pinned submodules, the NDK used by CMake, manifest, permissions, ABI, JNI symbols, version, signing certificate (same as all previous releases) and that the APK contains no game data, then copies `TagForce-Duo-<version>-arm64.apk` to `~/Downloads`. The script expects the development layout of the TagForce-Duo project (`patches/`, `.local/`); see `RELEASING.md`.

The maintainer can also dispatch **TagForce-Duo unsigned APK (manual)** on `main` with the full SHA of a reviewed source commit. The workflow reads the patch digests from the commit, recomputes its normalized source tree and assembles the clean detached checkout with the pinned Android packages and submodules. It records the actual Temurin 17 runtime, Gradle and AGP versions, the selected SDK packages, and the CMake and NDK compiler checks for arm64. The workflow publishes a short-lived Actions artifact. On Fedora, `tools/sign-github-apk.py` downloads and verifies the artifact and uses the existing local release key after one passphrase prompt. See [RELEASING.md](RELEASING.md#4-optional-github-build-and-local-signing).

## Updater test builds (maintainer only, never published)

To test the whole update flow on a device without publishing a release, `build-fedora.sh --updater-test VERSION CODE …` builds a separate package `org.tagforceduo.android.updatetest` ("PPSSPP-Duo Updatertest", own storage, same key) that also contains `android/duo/updatetest/src/…/TagForce3UpdateTestFeed`. That class answers the updater's GitHub addresses from a local folder made by `tagforce/tools/tf3_updatetest.py`; every check stays the same. Gradle: `-PtagforceUpdaterTest=true -PtagforceTestVersionName=0.5.1 -PtagforceTestVersionCode=16`. Release builds never set these properties, and `build-fedora.sh` refuses a release APK that contains the test feed.

## Tests

```bash
JAVA_HOME=/path/to/jdk-17 tagforce/tools/ci-tests.sh
```

Runs the host tests without game data, as GitHub Actions does.
