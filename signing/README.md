# Enhanced Glance signing keys

Enhanced Glance (package `dev.dawnofwar911.enhancedglance`) is signed with two keys, using
[APK Signature Scheme v3 key rotation](https://source.android.com/docs/security/features/apksigning/v3#key-rotation)
(the same scheme as Origami, dawnofwar911/origami PR #34), so installed builds keep updating in place
while the key that matters is a private one.

| File | Alias | Password | Role | Certificate SHA-256 |
|---|---|---|---|---|
| `ci.p12` | `glance` | `enhancedglance` (public) | **Retired.** Original CI key (CN=Enhanced Glance CI). Still signs v1/v2 so older installs accept the APK, and is the first entry of the rotation lineage, with rollback disabled. | `A5:F4:3E:A9:CA:9C:32:41:7D:21:66:31:B3:3F:B3:A8:05:EC:F5:2F:2B:55:F4:97:E9:7F:70:DD:2A:DA:A1:44` |
| `glance-release.p12` | `glance-release` | private, see below | **Current** signing key (RSA 4096, CN=Enhanced Glance, O=dawnofwar911, valid to 2054). v3 signer. | `08:48:D5:3C:24:2E:5F:F2:39:A2:8B:88:1A:CD:24:51:C3:90:67:E4:CA:69:4B:B8:7C:FA:41:A2:82:C0:16:D7` |
| `lineage.bin` | | | Proof-of-rotation lineage `ci` → `glance-release` (made with `apksigner rotate --set-rollback false`). | |

## Why

`ci.p12` and its password are committed, so anyone could sign an APK Android would accept as a
Enhanced Glance update. Replacing it outright would force an uninstall (and lose settings), so it is rotated.

## How CI signs (`.github/workflows/build.yml`)

1. Gradle signs the release APK with `ci.p12` (v2; minSdk is 31, so no v1).
2. "Rotate signing key (v3 lineage)" checks that `signing/lineage.bin` runs `ci` → `glance-release`,
   then re-signs with `apksigner sign <ci> --next-signer <glance-release> --lineage signing/lineage.bin
   --rotation-min-sdk-version 28`. Result: v2 signed by `ci`, v3 signed by `glance-release` carrying
   the lineage.
3. The build fails unless `apksigner verify --print-certs` shows the v3 signer is `glance-release`,
   the v2 signer (API 26-27 pass) is `ci`, and `apksigner lineage` on the APK starts at `ci`
   (rollback disabled) and hands over to `glance-release`. Both SHA-256s go in the job summary.

The installed build (signed with `ci` only) accepts the first rotated build because the lineage
proves `ci` handed over. From then on the phone trusts `glance-release`, and since `ci` lost the
rollback capability, **an APK signed only with `ci.p12` can no longer update Enhanced Glance**.

## Where the secret lives

- `glance-release.p12` is committed; it is a PKCS12 keystore encrypted with AES-256-CBC (PBES2,
  PBKDF2-HMAC-SHA256), useless without its password.
- The password is the GitHub Actions secret `GLANCE_KEY_PASSWORD`, and is also kept in the owner's password
  vault. Never put it in the repo, a log or a command line literal (the workflow passes it with
  `--ks-pass env:...`).
- Losing the password means losing the ability to ship updates that install in place. Keep the
  vault copy.

## Builds without the secret

Pull requests from forks don't get repository secrets. Those builds skip rotation and warn: the APK
is signed with `ci.p12` only and will **not** install over a rotated Enhanced Glance. That is expected.

## Rotating again

Extend the committed lineage (`apksigner rotate --in signing/lineage.bin --old-signer <glance-release>
--new-signer <next key> --out lineage2.bin`) and keep signing with every key in order
(`--next-signer` for each). Never start a fresh lineage from `ci.p12`.
