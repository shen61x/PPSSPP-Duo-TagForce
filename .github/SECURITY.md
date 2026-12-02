# Security policy

## Supported versions

Only the latest release of TagForce-Duo receives fixes.

## Reporting a vulnerability

Please report security problems **privately** through GitHub's "Report a vulnerability" button on the Security tab of this repository (private vulnerability reporting). Do not open a public issue for them. You should get an answer within two weeks.

Issues in the emulator core that also affect PPSSPP or PPSSPP-Duo should additionally go to those projects.

## What counts

- Anything that lets a game, a file or another app read or write outside the app's storage, or start code it should not.
- Problems in the save import/export (ZIP handling).
- Leaks of personal data or signing material in releases or in this repository.

## Release integrity

Release APKs are built from the tagged source and signed with the maintainer's own key, which is never stored on GitHub. Each release lists the SHA-256 of the APK, the source tag and the signing certificate (SHA-256 `e830639c52687806231566842bfff436f37f09580b0a7b651ee3570982e03ae3`). An APK with another certificate is not an official TagForce-Duo build.
