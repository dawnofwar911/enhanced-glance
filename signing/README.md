# Enhanced Glance signing keys

Enhanced Glance (package `dev.dawnofwar911.enhancedglance`) is signed with two keys, using
[APK Signature Scheme v3 key rotation](https://source.android.com/docs/security/features/apksigning/v3#key-rotation)
(the same scheme as Origami, dawnofwar911/origami PR #34), so installed builds keep updating in place
while the key that matters is a private one.

**No key is in git.** Since 30 Dec 2026 (`eg-signing-secrets`) every signing file lives only in
GitHub Actions secrets, base64-encoded, and CI decodes them into `$RUNNER_TEMP` for the build and
deletes them afterwards. The files were committed here until then (they remain in the private repo's
history; the repo was never public, so the keys were not rotated, see below).

| Key / file | Alias | Actions secrets | Role | Certificate SHA-256 |
|---|---|---|---|---|
| `ci.p12` | `glance` | `GLANCE_CI_KEYSTORE_B64`, password `GLANCE_CI_KEY_PASSWORD` | **Retired.** Original CI key (CN=Enhanced Glance CI). Still signs v2 so older installs accept the APK, and is the first entry of the rotation lineage, with rollback disabled. | `A5:F4:3E:A9:CA:9C:32:41:7D:21:66:31:B3:3F:B3:A8:05:EC:F5:2F:2B:55:F4:97:E9:7F:70:DD:2A:DA:A1:44` |
| `glance-release.p12` | `glance-release` | `GLANCE_RELEASE_KEYSTORE_B64`, password `GLANCE_KEY_PASSWORD` | **Current** signing key (RSA 4096, CN=Enhanced Glance, O=dawnofwar911, valid to 2054). v3 signer. | `08:48:D5:3C:24:2E:5F:F2:39:A2:8B:88:1A:CD:24:51:C3:90:67:E4:CA:69:4B:B8:7C:FA:41:A2:82:C0:16:D7` |
| `lineage.bin` | | `GLANCE_LINEAGE_B64` | Proof-of-rotation lineage `ci` → `glance-release` (made with `apksigner rotate --set-rollback false`). | |

`ci.p12` was re-wrapped when it moved to secrets: same private key and certificate (`A5:F4…A1:44`),
new random keystore password in `GLANCE_CI_KEY_PASSWORD`. The old password was the package name, and
GitHub masks every secret value in logs, so keeping it would have turned every
`dev.dawnofwar911.enhancedglance` in the build log into `***`.

## How CI signs (`.github/workflows/build.yml`)

1. "Decode signing keys" writes `ci.p12`, `glance-release.p12` and `lineage.bin` from the secrets
   into `$RUNNER_TEMP/signing` (mode 600) and points `keystore.properties` at `ci.p12`.
2. Gradle signs the release APK with `ci.p12` (v2; minSdk is 31, so no v1).
3. "Rotate signing key (v3 lineage)" checks that the lineage runs `ci` → `glance-release`, then
   re-signs with `apksigner sign <ci> --next-signer <glance-release> --lineage lineage.bin
   --rotation-min-sdk-version 28`. Result: v2 signed by `ci`, v3 signed by `glance-release` carrying
   the lineage.
4. The build fails unless `apksigner verify --print-certs` shows the v3 signer is `glance-release`,
   the v2 signer (API 26-27 pass) is `ci`, and `apksigner lineage` on the APK starts at `ci`
   (rollback disabled) and hands over to `glance-release`. Both SHA-256s go in the job summary.
5. "Remove decoded signing keys" deletes them again, whatever happened.

The installed build (signed with `ci` only) accepted the first rotated build because the lineage
proves `ci` handed over. From then on the phone trusts `glance-release`, and since `ci` lost the
rollback capability, **an APK signed only with `ci.p12` can no longer update Enhanced Glance**.

## Why the keys were not rotated when they left git

The repo has been private since it was created (29 Dec 2026) and was never public, so the committed
keystores were only ever readable by the owner and the apps they granted access. Rotating to a new key would
change the certificate every trusting app pins (Origami's `hasSigningCertificate` check, origami-core
`SigningPins`) for no real gain. If the repo is ever made public, rotate first: the history still
holds the old files.

## Keeping the keys safe

- Actions secrets are write-only: GitHub never shows them again. Keep an offline copy of
  `glance-release.p12` and its password (the owner's password vault). Losing either means losing the
  ability to ship updates that install in place.
- Never put a key, its base64 or a password in the repo, a log or a command line literal (the
  workflow passes passwords with `--ks-pass env:...`).
- To replace a secret: `base64 -w0 glance-release.p12` and store it as `GLANCE_RELEASE_KEYSTORE_B64`
  (Settings → Secrets and variables → Actions, or the API with a sealed-box-encrypted value).

## Builds without the secrets

Pull requests from forks don't get repository secrets. Those builds skip rotation and warn: the APK
is signed with the debug key and will **not** install over Enhanced Glance. That is expected. A push
to `main` without the secrets fails instead, so the nightly never carries an unrotated APK.

## Rotating again

Extend the lineage (`apksigner rotate --in lineage.bin --old-signer <glance-release>
--new-signer <next key> --out lineage2.bin`), store the new lineage and key as secrets, and keep
signing with every key in order (`--next-signer` for each). Never start a fresh lineage from `ci.p12`.
