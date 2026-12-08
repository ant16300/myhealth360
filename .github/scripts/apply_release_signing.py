from pathlib import Path

gradle_path = Path(__file__).resolve().parents[2] / "Health360/app/build.gradle.kts"
gradle = gradle_path.read_text(encoding="utf-8")
if "RELEASE_KEYSTORE_PATH" not in gradle:
    anchor = "\n}\n\ndependencies {"
    signing = """
    // Production signing is activated only in CI when all release secrets are supplied.
    val releaseKeystorePath = System.getenv("RELEASE_KEYSTORE_PATH")
    if (!releaseKeystorePath.isNullOrBlank()) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = System.getenv("RELEASE_STORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
            }
        }
        buildTypes {
            getByName("release") {
                signingConfig = signingConfigs.getByName("release")
                isMinifyEnabled = false
            }
        }
    }
"""
    if anchor not in gradle:
        raise SystemExit("Could not locate android block end for production signing")
    gradle = gradle.replace(anchor, "\n" + signing + "}\n\ndependencies {", 1)
    gradle_path.write_text(gradle, encoding="utf-8")

if "RELEASE_KEYSTORE_PATH" not in gradle_path.read_text(encoding="utf-8"):
    raise SystemExit("Production signing configuration was not added")
print("Optional production signing configured; debug builds remain independent of release secrets")
