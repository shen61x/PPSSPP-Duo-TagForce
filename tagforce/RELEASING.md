# Releasing a version

The local development repository stays the place of development; its released patches are the source of truth. This public repository is generated from them, so nothing is maintained twice.

```
local development repository ──patches──► build environment (APK, signed) ──► device test ──approval──► GitHub
          └── tools/github-sync.sh ──► local repository (public history) ──push──► github.com
```

## Files the built-in updater needs (0.5.0 and later)

The updater in the app (Settings → System) reads `https://api.github.com/repos/shen61x/PPSSPP-Duo-TagForce/releases/latest`. It only sees a release when **all** of these hold, so keep them for every release:

- Published, **not a draft and not a pre-release** (GitHub's "latest" is the newest such release).
- Tag `tagforce-vX.Y.Z`, numbers only (no `-rc1` or other suffix); the version must be higher than every earlier release.
- Assets uploaded completely, named exactly `TagForce-Duo-X.Y.Z-arm64.apk` and `TagForce-Duo-X.Y.Z-arm64.apk.sha256` (one line, `sha256sum` format), downloaded through `https://github.com/shen61x/PPSSPP-Duo-TagForce/releases/download/tagforce-vX.Y.Z/…`.
- The APK: package `org.tagforceduo.android`, the same signing certificate as always (`e830639c…`), versionName `X.Y.Z (…)` equal to the tag, a higher versionCode, minSdk 26, arm64-v8a.
- The release text (English) is shown in the app as the change log; plain Markdown (headings, lists, tables) reads best.

The updater refuses anything else and never installs without the player's confirmation in Android's own dialog. Test versions for the updater (`build-fedora.sh --updater-test`, package `…updatetest`) are never uploaded, not even as pre-releases.

## 1. Develop and build

1. In the local development repository: develop, run all tests, export both patches, write `patches/SHA256SUMS.txt`, keep a compact rollback.
2. In the build environment (Fedora Linux x86-64): `./tools/build-fedora.sh --auto` builds `TagForce-Duo-<version>-arm64.apk` (copied to `~/Downloads`), checks version, ABI, permissions and that the certificate equals all previous releases.
3. Test on the device with a copy of a save.

**A version is published only after the maintainer's explicit device approval.**

## 2. Update the local repository

```bash
tools/github-sync.sh source <local-repository> <version> patches publish/commit/<version>.txt
tools/github-sync.sh files  <local-repository>
tools/github-sync.sh tag    <local-repository> <version> --device-approved
tools/github-sync.sh check  <local-repository> patches
```

- `source` makes one commit "TagForce-Duo <version>" whose source tree is exactly `duo-v0.13.0` + the patches, and checks it.
- `files` copies README, CI, docs, tools and tests, gives the copies neutral wording and refuses to commit when the publication check finds game data, keys, binaries, local paths or private words.
- `tag` creates the annotated tag `tagforce-v<version>` on the source commit, only with `--device-approved`.
- Nothing is pushed and history is never rewritten.

## 3. Push

From a local repository with the remote `origin` = `https://github.com/shen61x/PPSSPP-Duo-TagForce.git`:

```bash
python3 tagforce/tools/check-publication.py .
git push origin main
git push origin tagforce-v<version>
```

Never use `--force`. If `git push` is rejected, fetch `origin` and look at what changed there first.

## 4. GitHub release

1. On GitHub: Releases → Draft a new release → tag `tagforce-v<version>`, title `TagForce-Duo <version>`.
2. For future releases, use the [release notes template](release/TEMPLATE.md) to prepare `tagforce/release/v<version>.md`. Keep the official TagForce-Duo Discord link in **Community & Support**. Fill in the APK SHA-256 and use the completed notes as the description.
3. Assets:
   - `TagForce-Duo-<version>-arm64.apk` (the device-tested file, unchanged)
   - `TagForce-Duo-<version>-arm64.apk.sha256` (`sha256sum TagForce-Duo-<version>-arm64.apk > TagForce-Duo-<version>-arm64.apk.sha256`)
   - `psp-tagforce-duo.yaml` (Cocoon platform file from `tagforce/cocoon/`)
   GitHub adds the source archives of the tag automatically.
4. Not a pre-release, publish. Lab-only versions are not published, not even as pre-releases.

## 5. Clean up the build environment

```bash
./tools/build-fedora.sh --cleanup <version> /path/to/backup --preview
./tools/build-fedora.sh --cleanup <version> /path/to/backup
```

`/path/to/backup` is any folder outside the build folder that holds a byte-identical copy of the released APK.

## Naming

| Item | Scheme |
|---|---|
| Tag | `tagforce-vX.Y.Z` (upstream uses `duo-v*`, PPSSPP `v*`) |
| Release title | `TagForce-Duo X.Y.Z` |
| APK | `TagForce-Duo-X.Y.Z-arm64.apk` plus `.sha256` |
| Package / signature | `org.tagforceduo.android`, certificate SHA-256 `e830639c52687806231566842bfff436f37f09580b0a7b651ee3570982e03ae3`, never changed |
| versionName in the APK | `X.Y.Z (<12 characters of the patch SHA-256>)` |

Obtainium: repository URL, APK filter `TagForce-Duo-.*-arm64\.apk$`, pre-releases off.
