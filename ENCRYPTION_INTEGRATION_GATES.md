# Experimental integration, not ready for release
- Verified migration prototype from Actions run 48417952647 copied onto current main preparation branch.
- Application now opens the encrypted database off the UI thread, with no user password or PIN. A persistent marker prevents silent fallback if the committed file disappears.
- Upgrade CI checks actual encrypted file and previous diary and document access.
- The original plaintext database is intentionally retained until verified production cleanup is designed; encryption at rest is not complete. Room SQLCipher helper may have its own corruption behavior; must validate and replace unsafe default if necessary. Test lost key, damaged database, power loss, low space, fresh install, erase, old versions, background receivers, licensing and final 16 KiB alignment. Do not merge or publish before these gates.
