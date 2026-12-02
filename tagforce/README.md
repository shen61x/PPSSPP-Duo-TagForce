# tagforce/

Everything of the TagForce-Duo fork that is not part of the emulator source itself. The emulator source (repository root) is always exactly PPSSPP-Duo `duo-v0.13.0` plus the TagForce-Duo patches; this folder and our own files under `.github/` are added on top.

| Path | Content |
|---|---|
| `CHANGELOG.md` | Changes per version |
| `ROADMAP.md` | What comes next, and what will not be done |
| `BUILDING.md` | Reproducible APK build, signing with your own key |
| `RELEASING.md` | How a version is published (local development repository → build environment → device test → GitHub) |
| `LICENSES.md` | License obligations, notices, trademarks, game data |
| `release/` | Release notes per version |
| `screenshots/` | README screenshots (device screenshots, losslessly re-encoded without metadata) |
| `cocoon/` | Cocoon platform file and guide (German) |
| `docs/` | Technical analysis, architecture and license research (German): memory layout, file formats, lab evidence |
| `tools/` | Development tools: disc reader for your own ISO, libretro lab, analysis helpers, Fedora build script, `ci-tests.sh`, `check-publication.py`, `github-sync.sh` |
| `tests/` | Host tests (Java, C++, Python) with synthetic data; more tests run when you point them at files from your own disc |

Most tools expect the development layout of the original project (`emulator/` next to `tools/`, `tests/`, `patches/`); `tools/ci-tests.sh` builds that layout in a temporary folder. Tools that read game files only ever read the files you give them and write results to a local folder that must not be committed.
