#!/usr/bin/env python3
"""Capture actual signed APK on a disposable CI emulator using only synthetic UI input."""
import hashlib
import json
import os
import pathlib
import re
import struct
import subprocess
import time
import xml.etree.ElementTree as ET

PKG = "ru.health360.app"
APK = pathlib.Path("app/build/outputs/apk/release/app-release.apk")
OUT = pathlib.Path("store-review")
WIDTH, HEIGHT = 1080, 1920
DUMP = "/sdcard/health-store-review.xml"


def adb(*args, binary=False):
    return subprocess.check_output(["adb", *args], timeout=35,
                                   text=not binary, stderr=subprocess.STDOUT)


def shell(*args):
    return adb("shell", *args)


def nodes():
    shell("rm", "-f", DUMP)
    shell("uiautomator", "dump", DUMP)
    return list(ET.fromstring(adb("exec-out", "cat", DUMP)).iter("node"))


def bounds(node):
    m = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
    if not m:
        return None
    x1, y1, x2, y2 = map(int, m.groups())
    if not (0 <= x1 < x2 <= WIDTH and 0 <= y1 < y2 <= HEIGHT):
        return None
    return (x1 + x2) // 2, (y1 + y2) // 2


def wait_node(predicate, description, timeout=25):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        try:
            for n in nodes():
                if n.get("package") == PKG and bounds(n) and predicate(n):
                    return n
        except (ET.ParseError, subprocess.SubprocessError):
            pass
        time.sleep(0.5)
    raise AssertionError("Missing or off-screen UI element: " + description)


def label_is(node, label):
    return label in (node.get("text"), node.get("content-desc"))


def visible(label):
    return wait_node(lambda n: label_is(n, label), label)


def tap(label):
    x, y = bounds(visible(label))
    shell("input", "tap", str(x), str(y))
    time.sleep(0.45)


def field_label(n):
    return " ".join(n.get(k, "") for k in ("text", "content-desc", "hint"))


def find_editable(label, index, excluded=(), tag=None):
    """Compose may expose a field's label as a separate Text node.

    Prefer a matching EditText. Otherwise use the known form order, with
    a strict count check at the pressure form and verification after entry.
    """
    deadline = time.monotonic() + 20
    while time.monotonic() < deadline:
        try:
            all_nodes = nodes()
            edits = [n for n in all_nodes
                     if n.get("package") == PKG
                     and n.get("class") == "android.widget.EditText"
                     and n.get("enabled") == "true" and bounds(n)]
            edits.sort(key=lambda n: (bounds(n)[1], bounds(n)[0]))
            if tag:
                for n in edits:
                    if n.get("resource-id") in (tag, PKG + ":id/" + tag):
                        return n
                time.sleep(0.5)
                continue
            for n in edits:
                if label in field_label(n):
                    return n
            fields = [n for n in edits if not any(
                n.get("text") == text for text in excluded)]
            if excluded and len(fields) != 3:
                time.sleep(0.5)
                continue
            if len(fields) > index:
                return fields[index]
        except (ET.ParseError, subprocess.SubprocessError):
            pass
        time.sleep(0.5)
    raise AssertionError("Editable field not found: " + label)


def fill(label, value, dialog, index, excluded=(), tag=None):
    node = find_editable(label, index, excluded, tag)
    x, y = bounds(node)
    shell("input", "tap", str(x), str(y))
    # Confirm that the intended editable field actually gained focus.
    wait_node(lambda n: n.get("class") == "android.widget.EditText"
              and n.get("focused") == "true", "focused " + label)
    shell("input", "text", value.replace(" ", "%s"))
    wait_node(lambda n: n.get("class") == "android.widget.EditText"
              and n.get("focused") == "true"
              and value in n.get("text", ""), "entered " + label)
    # Use IME visibility rather than sending Back to a dialog without a keyboard.
    ime = shell("dumpsys", "input_method")
    if re.search(r"\b(?:mInputShown|mIsInputViewShown)=true\b", ime):
        shell("input", "keyevent", "KEYCODE_BACK")
    visible(dialog)

def more(label, expected):
    tap("Ещё")
    tap(label)
    visible(expected)


def capture(name, label):
    visible(label)
    time.sleep(0.8)
    data = adb("exec-out", "screencap", "-p", binary=True)
    assert data.startswith(b"\x89PNG\r\n\x1a\n") and data[12:16] == b"IHDR", name
    assert struct.unpack(">II", data[16:24]) == (WIDTH, HEIGHT), name
    assert 24 < len(data) <= 3_000_000, name
    path = OUT / (name + ".png")
    path.write_bytes(data)
    print("Captured", path.name, len(data), "bytes", flush=True)


def record(upper, lower, pulse):
    tap("Добавить измерение")
    visible("Новое измерение")
    fill("Верхнее давление", upper, "Новое измерение", 0, tag="measurement-upper")
    fill("Нижнее давление", lower, "Новое измерение", 1, tag="measurement-lower")
    fill("Пульс, уд/мин", pulse, "Новое измерение", 2, tag="measurement-pulse")
    print("Three synthetic pressure/pulse fields entered; saving", flush=True)
    tap("Сохранить")
    visible("Добавить измерение")
    wait_node(lambda n: re.search(r"\b" + upper + r"\s*/\s*" + lower + r"\b",
                                 n.get("text", "")) is not None, "saved synthetic pressure")


def main():
    assert os.environ.get("GITHUB_ACTIONS") == "true", "CI only"
    assert shell("getprop", "ro.kernel.qemu").strip() == "1", "emulator only"
    assert APK.is_file()
    assert "Physical size: 1080x1920" in shell("wm", "size")
    assert re.search(r"\bversionName=2\.1\.0\b", shell("dumpsys", "package", PKG))
    OUT.mkdir(exist_ok=False)
    shell("cmd", "uimode", "night", "no")
    shell("settings", "put", "system", "font_scale", "1.0")
    shell("am", "start", "-W", "-n", PKG + "/.MainActivity")
    visible("Главная")
    tap("Дневник")
    record("128", "78", "72")
    record("132", "80", "74")
    capture("02-diary", "Добавить измерение")
    tap("Главная")
    capture("01-home", "ВАШЕ ЗДОРОВЬЕ")
    tap("Дневник")
    tap("Добавить измерение")
    capture("03-measurement", "Новое измерение")
    tap("Отмена")
    visible("Добавить измерение")
    tap("Лекарства")
    tap("Добавить препарат")
    fill("Название", "Demo A", "Новый препарат", 0)
    fill("Разовая дозировка", "5 mg", "Новый препарат", 1)
    tap("Сохранить")
    capture("04-medicines", "Demo A")
    more("Аналитика", "Аналитика")
    capture("05-analytics", "Аналитика")
    # Scroll the actual page, never crop a screenshot to imply another view.
    for _ in range(6):
        try:
            wait_node(lambda n: label_is(n, "Отчёт врачу"), "report", timeout=3)
            break
        except AssertionError:
            shell("input", "swipe", "540", "1400", "540", "650", "400")
    tap("Отчёт врачу")
    tap("Сформировать отчёт")
    tap("Посмотреть отчёт")
    capture("06-report", "Страница 1, масштаб 100 %")
    tap("Закрыть")
    tap("Готово")
    more("Анализы", "Ввести вручную")
    capture("07-lab", "Ввести вручную")
    more("Оформление", "Как на устройстве")
    tap("Тёмная")
    tap("Главная")
    capture("08-dark-home", "ВАШЕ ЗДОРОВЬЕ")
    images = sorted(p.name for p in OUT.glob("*.png"))
    assert len(images) == 8
    (OUT / "capture.json").write_text(json.dumps({
        "commit": os.environ["GITHUB_SHA"],
        "apk_sha256": hashlib.sha256(APK.read_bytes()).hexdigest(),
        "screen": [WIDTH, HEIGHT],
        "source": "production-signed APK, disposable CI emulator, synthetic data",
        "files": images,
    }, ensure_ascii=False, indent=2), encoding="utf-8")


if __name__ == "__main__":
    try:
        main()
    except Exception:
        # Diagnostics are restricted to the disposable CI emulator with synthetic data.
        if os.environ.get("GITHUB_ACTIONS") == "true" and shell("getprop", "ro.kernel.qemu").strip() == "1":
            evidence = pathlib.Path("signed-evidence")
            evidence.mkdir(exist_ok=True)
            for name, args in (
                ("failure-window.txt", ("shell", "dumpsys", "window")),
                ("failure-activities.txt", ("shell", "dumpsys", "activity", "activities")),
                ("failure-crash.txt", ("logcat", "-d", "-b", "crash")),
                ("failure-screen.png", ("exec-out", "screencap", "-p")),
            ):
                try:
                    (evidence / name).write_bytes(adb(*args, binary=True))
                except Exception as diagnostic_error:
                    print("Unable to collect", name, diagnostic_error, flush=True)
            try:
                all_nodes = nodes()
                (evidence / "failure-ui.xml").write_bytes(adb("exec-out", "cat", DUMP, binary=True))
                print("Visible packages:", sorted({n.get("package", "") for n in all_nodes}), flush=True)
                for n in all_nodes:
                    if n.get("package") == PKG:
                        print({k: n.get(k) for k in ("class", "resource-id", "text", "content-desc", "bounds", "focused")}, flush=True)
            except Exception as diagnostic_error:
                print("Unable to capture diagnostic UI:", diagnostic_error, flush=True)
        raise
