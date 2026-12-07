from pathlib import Path

root = Path(__file__).resolve().parents[2] / "Health360"
required = [
    root / "app/src/main/java/ru/health360/app/MainActivity.kt",
    root / "app/src/main/java/ru/health360/app/data/HealthDatabase.kt",
    root / "app/src/main/java/ru/health360/app/health/HealthConnectSync.kt",
    root / "app/src/main/java/ru/health360/app/PermissionsRationaleActivity.kt",
    root / "app/src/main/AndroidManifest.xml",
]
missing = [str(path) for path in required if not path.is_file()]
if missing:
    raise SystemExit("Missing required Health360 files: " + ", ".join(missing))
main_path = required[0]
main = main_path.read_text(encoding="utf-8")
if "import androidx.compose.foundation.verticalScroll" not in main:
    main = main.replace(
        "import androidx.compose.foundation.horizontalScroll\n",
        "import androidx.compose.foundation.horizontalScroll\nimport androidx.compose.foundation.verticalScroll\n",
    )
main_path.write_text(main, encoding="utf-8")
for feature in ("ArchiveScreen", "AnalyticsScreen", "MedicinesScreen", "HealthConnectCard", "BackupPayload"):
    if feature not in main:
        raise SystemExit(f"Required feature missing: {feature}")
print("Health360 1.2.0 source validation passed")
