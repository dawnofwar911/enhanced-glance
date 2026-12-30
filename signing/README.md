# Enhanced Glance signing keys

Enhanced Glance (package `dev.dawnofwar911.enhancedglance`) is signed with
[APK Signature Scheme v3 key rotation](https://source.android.com/docs/security/features/apksigning/v3#key-rotation)
(the same scheme as Origami), so builds already on a phone keep updating in place while only the
current, private key can sign an update.

**No key is in git.** Every signing file lives only in GitHub Actions secrets (base64); CI decodes
them into `$RUNNER_TEMP` for the build and deletes them afterwards.

| Key / file | Alias | Actions secrets | Role | Certificate SHA-256 |
|---|---|---|---|---|
| `ci.p12` | `glance` | none (removed) | **Retired, compromised.** Original CI key (CN=Enhanced Glance CI), once committed to this repo. Lineage entry #1, rollback disabled. | `A5:F4:3E:A9:CA:9C:32:41:7D:21:66:31:B3:3F:B3:A8:05:EC:F5:2F:2B:55:F4:97:E9:7F:70:DD:2A:DA:A1:44` |
| `glance-release.p12` | `glance-release` | none (removed) | **Retired, compromised.** Release key Dec 2026 (CN=Enhanced Glance); an encrypted copy was once committed to this repo. Lineage entry #2, rollback disabled. | `08:48:D5:3C:24:2E:5F:F2:39:A2:8B:88:1A:CD:24:51:C3:90:67:E4:CA:69:4B:B8:7C:FA:41:A2:82:C0:16:D7` |
| `glance-release-2.p12` | `glance-release-2` | `GLANCE_RELEASE2_KEYSTORE_B64`, password `GLANCE_RELEASE2_KEY_PASSWORD` | **Current** signing key (RSA 4096, CN=Enhanced Glance, O=dawnofwar911, valid to 2059). The only v3 signer. Never committed. | `1D:3E:E5:87:84:24:F6:C7:D0:FD:72:92:B7:DA:20:A0:54:E0:F9:4E:9B:7E:28:EF:9C:71:80:5F:CE:38:DA:40` |
| `lineage2.bin` | | `GLANCE_LINEAGE2_B64` | Proof-of-rotation lineage `ci` → `glance-release` → `glance-release-2` (rollback disabled on both retired keys; installed-data, shared-UID, permission and auth kept). Not secret (every APK carries it), kept with the key so they move together. | |

## History

- 29 Dec 2026: builds rotated from the committed `ci.p12` to `glance-release` (v2 by `ci`, v3 by
  `glance-release`).
- 30 Dec 2026: the keystores moved out of the tree into Actions secrets. When the repo became public,
  the earlier commits that had added `ci.p12` and `glance-release.p12` were still reachable in its
  history, so both private keys must be treated as exposed.
- 30 Dec 2026: rotated again to the new `glance-release-2` key (generated outside the repo, never
  committed), signing switched to v3 only, and the key files were purged from the repo's history.

## How CI signs (`.github/workflows/build.yml`, `release.yml`)

1. "Decode signing keys" writes `release.p12` and `lineage.bin` from the secrets into
   `$RUNNER_TEMP/signing` (mode 600). Any event other than a pull request (a push to `main`, a tag,
   a manual run) **fails right there** when a secret is missing.
2. Gradle builds the release APK signed with the debug key (no `keystore.properties`).
3. "Sign APK" re-signs it with `apksigner sign --ks release.p12 --lineage lineage.bin
   --min-sdk-version 31 --rotation-min-sdk-version 28 --v1-signing-enabled false
   --v2-signing-enabled false --v3-signing-enabled true`: **v3 only**. v1/v2 stay off because
   apksigner would sign them with the oldest key of the lineage (the retired `ci`); minSdk is 31, so
   every supported device reads v3.
4. The build fails unless `apksigner verify --print-certs` shows exactly one signer,
   `glance-release-2`, no v2 signature, and `apksigner lineage` on the APK lists `ci` → `glance-release` →
   `glance-release-2` with rollback disabled on both retired keys and installed-data kept on
   `glance-release`. The three SHA-256s go in the job summary.
5. "Remove decoded signing keys" deletes them again, whatever happened.

An installed build signed with `glance-release` (or `ci`) accepts the new build because the lineage
proves the hand-over. Because both retired keys lost the rollback capability, **an APK signed with
`ci.p12` or `glance-release.p12` can no longer update Enhanced Glance** once a phone has a release-2 build.
The in-app updater (Settings › About › Updates) accepts an APK when it is signed by `glance-release-2`
or when its lineage contains the certificate the install is currently signed with.

## Keeping the key safe

- Actions secrets are write-only: GitHub never shows them again. The owner keeps an offline copy of
  `glance-release-2.p12`, `lineage2.bin` and the password in a password manager. Losing the key or its
  password means losing the ability to ship updates that install in place.
- Never put a key, its base64 or a password in the repo, a log or a command-line literal (the
  workflow passes passwords with `--ks-pass env:...`).
- To replace a secret: `base64 -w0 glance-release-2.p12` and store it as `GLANCE_RELEASE2_KEYSTORE_B64`
  (Settings → Secrets and variables → Actions, or the API with a sealed-box-encrypted value).

## Builds without the secrets

Pull requests from forks don't get repository secrets. Those builds warn and stay signed with the
debug key: the APK will **not** install over Enhanced Glance. That is expected. Anything else without
the secrets fails, so the nightly and stable releases are never debug-signed.

## Rotating again

Extend the lineage with the current key as the old signer
(`apksigner rotate --in lineage2.bin --out lineage3.bin --old-signer --ks glance-release-2.p12 ...
--set-rollback false --new-signer --ks <next key> ...`), store the new key, its password and the new
lineage as secrets, and switch the signer and the expected digests in both workflows. The private
key of an old signer is needed for this, so it can be done in a one-off workflow that reads it from
the secrets. Never start a fresh lineage: installs would refuse the update.
