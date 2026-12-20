#!/usr/bin/env python3
"""Reject accidental opt-in to Android system backups of medical diary storage."""
from pathlib import Path
import xml.etree.ElementTree as ET

src = Path("app/src/main")
android = "{http://schemas.android.com/apk/res/android}"
app = ET.parse(src / "AndroidManifest.xml").getroot().find("application")
assert app is not None
assert app.get(android + "allowBackup") == "false"
assert app.get(android + "fullBackupContent") == "@xml/backup_rules"
assert app.get(android + "dataExtractionRules") == "@xml/data_extraction_rules"
domains = {
    "root", "file", "database", "sharedpref", "external",
    "device_root", "device_file", "device_database", "device_sharedpref",
}

def check_exclusions(node):
    assert node is not None
    assert len(node) == len(domains)
    assert all(child.tag == "exclude" and child.get("path") == "." for child in node)
    assert {child.get("domain") for child in node} == domains

legacy = ET.parse(src / "res/xml/backup_rules.xml").getroot()
assert legacy.tag == "full-backup-content"
check_exclusions(legacy)
modern = ET.parse(src / "res/xml/data_extraction_rules.xml").getroot()
assert modern.tag == "data-extraction-rules"
assert sorted(child.tag for child in modern) == ["cloud-backup", "device-transfer"]
check_exclusions(modern.find("cloud-backup"))
check_exclusions(modern.find("device-transfer"))
print("System backup and device-transfer exclusions verified in source")
