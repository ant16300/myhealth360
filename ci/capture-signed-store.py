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


def fill(label, value, dialog):
    node = wait_node(
        lambda n: n.get("class") == "android.widget.EditText"
        and label in (n.get("text", "") + " " + n.get("content-desc", "")),
        "editable " + label,
    )
    x, y = bounds(node)
    shell("input", "tap", str(x), str(y))
    shell("input", "text", value.replace(" ", "%s"))
    wait_node(lambda n: n.get("class") == "android.widget.EditText"
              and value in n.get("text", ""), "entered value")
    # Back dismisses the IME; if the dialog was dismissed instead, fail rather
    # than continuing with a misleading screenshot or partially saved record.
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
    fill("Верхнее давление", upper, "Новое измерение")
    fill("Нижнее давление", lower, "Новое измерение")
    fill("Пульс, уд/мин", pulse, "Новое измерение")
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
    fill("Название", "Demo A", "Новый препарат")
    fill("Разовая дозировка", "5 mg", "Новый препарат")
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
    main()
