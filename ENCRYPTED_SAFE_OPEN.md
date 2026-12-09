# Room corruption policy
SQLCipher Android v4.21.0 SupportHelper uses a null error handler. DefaultDatabaseErrorHandler checks SQLiteDatabase.hasCodec() before destructive cleanup. An explicit local adapter now avoids relying on that conditional behavior, sets minimumSupportedVersion=0 (no deletion of old schema), and forwards Room lifecycle callbacks. Based on documented public constructor and inspected exact source:
https://github.com/sqlcipher/sqlcipher-android/blob/v4.21.0/sqlcipher/src/main/java/net/zetetic/database/sqlcipher/SQLiteOpenHelper.java
https://github.com/sqlcipher/sqlcipher-android/blob/v4.21.0/sqlcipher/src/main/java/net/zetetic/database/DefaultDatabaseErrorHandler.java
Synthetic tests verify Room opens and reopens encrypted records, rejects wrong keys and malformed files without changing file contents, and reads actual crypto provider version. This is experimental; repeat migrations and signed checks after integration. Original release files remain unchanged.
