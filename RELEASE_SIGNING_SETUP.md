# Production signing setup for RuStore

A permanent release keystore has been generated for the Android application.

- Alias: `moezdorovie-release`
- Keystore format: JKS
- Certificate SHA-256: `3F:7C:5F:8D:E5:DB:52:78:D5:A1:E8:01:72:01:55:92:BA:80:9B:89:DB:01:98:D8:15:BF:E6:77:D1:D0:63:8B`
- The keystore file itself is not stored in this repository.

## GitHub Actions secrets

In the repository, open **Settings → Secrets and variables → Actions** and create these four repository secrets using the matching values from the private credentials file:

1. `RELEASE_KEYSTORE_BASE64`
2. `RELEASE_STORE_PASSWORD`
3. `RELEASE_KEY_ALIAS`
4. `RELEASE_KEY_PASSWORD`

Do not paste these values into issues, pull requests, source files, commits, or chat messages. Never upload the JKS file to the public repository.

After all four secrets are present, open **Actions → Android APK → Run workflow**. The workflow will build:
- a debug APK for device testing;
- a production-signed release APK for RuStore.

If the secrets are absent or incomplete, the release step is skipped and only the debug APK is built.

## Important migration warning

The current 1.6.x/1.7.0 test APKs are signed with the Android debug certificate. The production keystore has a different certificate. Android will not install a differently signed APK as an in-place update.

Before switching an installed debug build to the production-signed build:
- export a JSON backup from the app;
- keep the backup outside the phone;
- do not uninstall the debug build until the backup has been checked and the release migration plan is confirmed.

The current JSON backup includes measurements, medicines, reminders and medication-intake records. It does not yet package the actual files referenced by the medical archive, so archive documents may need to be added again after a signature change.

**This keystore is permanent.** Back it up in at least two secure locations. If it is lost, future updates cannot be signed with the same certificate.
