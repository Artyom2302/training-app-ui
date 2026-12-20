#!/usr/bin/env python
"""Looks into a debug record of the kbell app and tells what it can see: how the camera did,
how the signal behaved against the thresholds, what was counted and what was not.

    python tools/analyze_debug.py <record folder or its zip> [--out DIR]

Writes into <out>/ (by default "<record>/_analysis"): analysis_N.png, the signal of every part of
the session against the thresholds, and stills.png, the camera stills as one sheet. Prints what
it found. Needs Pillow for the pictures; the text comes without it.
"""
import argparse
import math
import os
import re
import statistics
import sys
import zipfile

COLUMNS = "t dt pose stage side armed set reps smooth ruleRaw wristL wristR elbowL elbowR kneeL kneeR hip torso posture fps".split()
INTS = {"t", "dt", "set", "reps", "fps"}
FLOATS = "smooth ruleRaw wristL wristR elbowL elbowR kneeL kneeR hip torso".split()
FONT_FILES = [
    "C:/Windows/Fonts/segoeui.ttf", "C:/Windows/Fonts/arial.ttf", "C:/Windows/Fonts/tahoma.ttf",
    "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf", "/usr/share/fonts/TTF/DejaVuSans.ttf",
    "/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf",
    "/System/Library/Fonts/Helvetica.ttc",
]


# ----------------------------------------------------------------------------- reading

def parse_report(path):
    headers, events, frames = {}, [], []
    with open(path, encoding="utf-8") as f:
        for raw in f:
            line = raw.rstrip("\r\n")
            if line.startswith("# "):
                name, sep, value = line[2:].partition(": ")
                if sep:
                    headers[name] = value
            elif line.startswith("E\t"):
                parts = line.split("\t", 3)
                events.append((int(parts[1]), parts[2], parts[3] if len(parts) > 3 else ""))
            elif line.startswith("F\t"):
                p = line.split("\t")
                row = {}
                for i, name in enumerate(COLUMNS, start=1):
                    v = p[i] if i < len(p) else "-"
                    if name in INTS:
                        row[name] = int(v) if re.fullmatch(r"-?\d+", v) else 0
                    elif name in FLOATS:
                        row[name] = None if v in ("-", "nan") else float(v)
                    else:
                        row[name] = v
                frames.append(row)
    return headers, events, frames


def kv(text):
    """key=value pairs of an event text; a value in quotes may have spaces."""
    out = {}
    for key, value in re.findall(r'(\w+)=("[^"]*"|\S+)', text):
        out[key] = value[1:-1] if value.startswith('"') else value
    return out


def clock(t_ms):
    s = t_ms // 1000
    return "%d:%02d" % (s // 60, s % 60)


def moment(t_ms):
    """The time with tenths of a second, for pauses shorter than a breath."""
    s = t_ms / 1000
    return "%d:%04.1f" % (int(s // 60), s % 60)


def unpack(target):
    """A record folder; a zip is unpacked next to itself. The record is the folder with the report."""
    if os.path.isdir(target):
        return target
    out = os.path.splitext(target)[0] + "_unpacked"
    with zipfile.ZipFile(target) as z:
        z.extractall(out)
    if os.path.isfile(os.path.join(out, "report.txt")):
        return out
    for name in sorted(os.listdir(out)):
        inner = os.path.join(out, name)
        if os.path.isdir(inner) and os.path.isfile(os.path.join(inner, "report.txt")):
            return inner
    return out


def parse_skeleton(path):
    """Frames of skeleton.txt: the time, the frame size and the place of each of the 33 points.
    The newer builds write the visibility of each point after them."""
    frames = []
    with open(path, encoding="utf-8") as f:
        for raw in f:
            parts = raw.split()
            if len(parts) < 3 + 33 * 6:
                continue
            try:
                frame = {
                    "t": int(parts[0]), "w": int(parts[1]), "h": int(parts[2]),
                    "p": [float(x) for x in parts[3:3 + 33 * 6]],
                }
                if len(parts) >= 3 + 33 * 7 and parts[3 + 33 * 6] == "v":
                    frame["v"] = [float(x) for x in parts[4 + 33 * 6:4 + 33 * 7]]
                frames.append(frame)
            except ValueError:
                continue
    return frames


def _dist(a, b):
    return math.sqrt(sum((x - y) ** 2 for x, y in zip(a, b)))


def _angle(a, v, c):
    """The angle at v, in degrees, as the app measures it on the points of the body."""
    u = [x - y for x, y in zip(a, v)]
    w = [x - y for x, y in zip(c, v)]
    n = _dist(u, (0.0, 0.0, 0.0)) * _dist(w, (0.0, 0.0, 0.0))
    if n < 1e-12:
        return 180.0
    return math.degrees(math.acos(max(-1.0, min(1.0, sum(x * y for x, y in zip(u, w)) / n))))


def clip_signals(frames):
    """A clip's points in the units of the app: heights in torso lengths from between the hips,
    angles in degrees. A frame without a person is left out."""
    out = []
    for f in frames:
        world = lambda i: f["p"][i * 6:i * 6 + 3]
        mid = lambda a, b: tuple((x + y) / 2 for x, y in zip(a, b))
        shoulder, hip, ankle = mid(world(11), world(12)), mid(world(23), world(24)), mid(world(27), world(28))
        torso = _dist(shoulder, hip)
        if torso < 1e-6:
            continue
        out.append({
            "t": f["t"], "torso": torso,
            "wristL": -(world(15)[1] - hip[1]) / torso, "wristR": -(world(16)[1] - hip[1]) / torso,
            "elbowL": _angle(world(11), world(13), world(15)), "elbowR": _angle(world(12), world(14), world(16)),
            "kneeL": _angle(world(23), world(25), world(27)), "kneeR": _angle(world(24), world(26), world(28)),
            "hip": -(hip[1] - ankle[1]) / torso,
        })
    return out


def tracking_quality(path):
    """Lines about how far the points of a record can be trusted, read from the skeleton log.
    A rigid segment keeps its length while the person moves; where the length of an arm segment
    jumps, its points are guessed rather than seen. Visibility is written by the newer builds
    only; its longest low stretch is what freezing the counter on it would cost."""
    if not os.path.isfile(path):
        return []
    rows = []
    total = 0
    for f in parse_skeleton(path):
        total += 1
        world = lambda i: f["p"][i * 6:i * 6 + 3]
        mid = lambda a, b: tuple((x + y) / 2 for x, y in zip(a, b))
        lengths = {
            "торс": _dist(mid(world(11), world(12)), mid(world(23), world(24))),
            "бедро": _dist(world(23), world(25)), "голень": _dist(world(25), world(27)),
            "плечо": _dist(world(11), world(13)), "предплечье": _dist(world(13), world(15)),
        }
        if lengths["торс"] > 1e-6:
            rows.append((f, lengths))
    out = ["Слежение по журналу скелета: %d кадров с человеком из %d." % (len(rows), total)]
    if not rows:
        return out
    out.append("  Длина сегмента: медиана; отклонение, до которого держится 95% кадров; доля кадров с отклонением больше 40%.")
    for name in ("торс", "бедро", "голень", "плечо", "предплечье"):
        values = [lengths[name] for _, lengths in rows]
        median = statistics.median(values)
        deviation = sorted(abs(v - median) / median for v in values)
        out.append("    %-11s %.2f м: до %3.0f%%, разбито %s кадров." % (
            name, median, 100 * deviation[int(len(deviation) * 0.95)],
            percent(sum(d > 0.4 for d in deviation), len(deviation))))
    seen = [f for f, _ in rows if "v" in f]
    if not seen:
        out.append("  Видимость точек в этой записи нет: её пишут более новые сборки.")
        return out
    out.append("  Видимость точек ниже 0.5: доля кадров и самая долгая серия подряд.")
    for name, points in (("запястья", (15, 16)), ("локти", (13, 14)), ("бёдра", (23, 24)), ("колени", (25, 26)), ("стопы", (27, 28))):
        longest, start, low = 0, None, 0
        for f in seen:
            if min(f["v"][i] for i in points) < 0.5:
                low += 1
                start = f["t"] if start is None else start
                longest = max(longest, f["t"] - start)
            else:
                start = None
        out.append("    %-11s %s кадров, дольше %.1f с." % (name, percent(low, len(seen)), longest / 1000))
    return out


# ----------------------------------------------------------------------------- counting

def counted_reps(frames, from_t):
    """Times at which a repetition appears in the counters of the running exercise.

    Several repetitions may be counted between two frames that reached the record; they are
    spread evenly over that pause.
    """
    reps, sets = [], []
    current = None
    previous_t = None
    for f in sorted(frames, key=lambda r: r["t"]):
        if f["stage"] != "R" or f["t"] < from_t or not f["pose"]:
            continue
        if current is None or f["set"] != current["set"]:
            current = {"set": f["set"], "side": f["side"], "reps": 0, "at": []}
            sets.append(current)
        gain = f["reps"] - current["reps"]
        if gain > 0:
            start = previous_t if previous_t is not None else f["t"]
            added = [start + (f["t"] - start) * (k + 1) / gain for k in range(gain)]
            current["reps"] = f["reps"]
            current["at"] += added
            reps += added
        previous_t = f["t"]
    return reps, sets


def cycles(points, enter, exit_):
    """Turns of the signal: every working extreme with the return extreme that follows it.

    A cycle is told by the signal turning back by a quarter of the way between the thresholds.
    `*_reached` says whether the extreme got as far as its threshold; `*_part` is how much of
    the way it made.
    """
    span = abs(exit_ - enter)
    if span < 1e-9 or len(points) < 3:
        return []
    low_is_working = enter < exit_
    turn = 0.25 * span

    extremes = []  # (t, value, is_valley)
    trend = 0
    lo_t, lo_v = points[0]
    hi_t, hi_v = points[0]
    ext_t, ext_v = points[0]
    for t, v in points[1:]:
        if trend == 0:
            if v < lo_v:
                lo_t, lo_v = t, v
            if v > hi_v:
                hi_t, hi_v = t, v
            if v >= lo_v + turn:  # rose from the lowest point seen: that was a valley
                extremes.append((lo_t, lo_v, True))
                trend, ext_t, ext_v = 1, t, v
            elif v <= hi_v - turn:
                extremes.append((hi_t, hi_v, False))
                trend, ext_t, ext_v = -1, t, v
        elif trend == 1:
            if v >= ext_v:
                ext_t, ext_v = t, v
            elif v <= ext_v - turn:
                extremes.append((ext_t, ext_v, False))
                trend, ext_t, ext_v = -1, t, v
        else:
            if v <= ext_v:
                ext_t, ext_v = t, v
            elif v >= ext_v + turn:
                extremes.append((ext_t, ext_v, True))
                trend, ext_t, ext_v = 1, t, v

    out = []
    for i in range(len(extremes) - 1):
        (tw, vw, valley), (tr, vr, _) = extremes[i], extremes[i + 1]
        if valley != low_is_working:
            continue  # the first extreme of a pair must be the working one
        if low_is_working:
            out.append({
                "work": tw, "work_reached": vw <= enter, "work_part": (exit_ - vw) / span,
                "back": tr, "back_reached": vr >= exit_, "back_part": (vr - enter) / span,
            })
        else:
            out.append({
                "work": tw, "work_reached": vw >= enter, "work_part": (vw - exit_) / span,
                "back": tr, "back_reached": vr <= exit_, "back_part": (enter - vr) / span,
            })
    return out


# ----------------------------------------------------------------------------- pictures

_fonts = {}


def font(size):
    """A font that has Cyrillic letters, from the usual places of a few systems."""
    from PIL import ImageFont
    if size not in _fonts:
        for path in FONT_FILES:
            if os.path.exists(path):
                try:
                    _fonts[size] = ImageFont.truetype(path, size)
                    break
                except Exception:
                    continue
        else:
            try:
                _fonts[size] = ImageFont.load_default(size=size)
            except Exception:
                _fonts[size] = ImageFont.load_default()
    return _fonts[size]


def nice_step(lo, hi, most=9):
    """A round distance between the lines of the grid that leaves at most [most] of them."""
    candidates = sorted(m * 10.0 ** k for k in range(-3, 4) for m in (1, 2, 5))
    return next(step for step in candidates if (hi - lo) / step <= most)


def draw_pages(frames, rule, marks, out_dir):
    """The signal over the whole session; a page shows five minutes at most."""
    from PIL import Image, ImageDraw

    if not frames or rule is None:
        return []
    left, legend_h, marks_h, signal_h, rate_h, bottom = 78, 40, 44, 430, 110, 30
    top = legend_h + marks_h
    t0, t1 = frames[0]["t"], frames[-1]["t"]
    page_s = max(20, min(300, (t1 - t0) // 1000 + 3))
    px = max(2.0, min(40.0, 1500.0 / page_s))
    tick_s = 5 if page_s <= 40 else 15 if page_s <= 120 else 30
    pages = []
    enter, exit_ = rule["enter"], rule["exit"]
    small, tiny = font(14), font(12)
    for page_start in range(t0, t1 + 1, page_s * 1000):
        part = [f for f in frames if page_start <= f["t"] < page_start + page_s * 1000]
        if not part:
            break
        width = int(left + page_s * px + 20)
        image = Image.new("RGB", (width, top + signal_h + rate_h + bottom), "white")
        d = ImageDraw.Draw(image)
        end_t = min(t1, page_start + page_s * 1000 - 1)

        def x(t):
            return left + (t - page_start) / 1000 * px

        values = [v for f in part for v in (f["smooth"], f["ruleRaw"]) if v is not None]
        lo = min(values + [enter, exit_])
        hi = max(values + [enter, exit_])
        pad = max(0.12 * (hi - lo), 0.05)
        lo, hi = lo - pad, hi + pad

        def y(v):
            return top + (hi - v) / (hi - lo) * signal_h

        # No person in the frame: grey bands.
        run = None
        for f in part + [{"t": end_t + 1, "pose": 1}]:
            if not f["pose"]:
                run = run if run is not None else f["t"]
            elif run is not None:
                d.rectangle([x(run), top, x(f["t"]), top + signal_h], fill=(232, 232, 232))
                run = None

        step = nice_step(lo, hi)
        v = math.ceil(lo / step) * step
        while v <= hi:
            label = "0" if abs(v) < 1e-9 else ("%+.2f" % v).rstrip("0").rstrip(".")
            d.line([left, y(v), width - 20, y(v)], fill=(228, 228, 228))
            d.text((6, y(v) - 7), label, fill=(90, 90, 90), font=tiny)
            v += step
        for s in range(0, page_s + 1, tick_s):
            xx = left + s * px
            d.line([xx, top, xx, top + signal_h], fill=(240, 240, 240))
            d.text((xx - 12, top + signal_h + 4), clock(page_start + s * 1000), fill=(90, 90, 90), font=tiny)

        def polyline(column, colour):
            pts = [(x(f["t"]), y(f[column])) for f in part if f[column] is not None]
            for a, b in zip(pts, pts[1:]):
                if b[0] - a[0] < 60 * px / 25:  # a hole in the record is not a line
                    d.line([a, b], fill=colour, width=2)

        def dashed(v, colour):
            xx = left
            while xx < width - 20:
                d.line([xx, y(v), xx + 8, y(v)], fill=colour, width=2)
                xx += 14

        polyline("ruleRaw", (205, 205, 205))
        polyline("smooth", (30, 90, 200))
        dashed(enter, (210, 30, 30))
        dashed(exit_, (230, 140, 0))

        for t in marks["reps"]:
            if page_start <= t <= end_t:
                d.line([x(t), top - 22, x(t), top], fill=(20, 150, 40), width=3)
        for t in marks["missed"]:
            if page_start <= t <= end_t:
                d.line([x(t), top - 40, x(t), top - 22], fill=(200, 20, 160), width=3)
        for t, label in marks["sets"]:
            if page_start <= t <= end_t:
                d.line([x(t), top, x(t), top + signal_h], fill=(20, 20, 20), width=2)
                d.text((x(t) + 3, top + 2), label, fill=(20, 20, 20), font=tiny)

        # Working side, as a strip under the signal: blue for the left one, green for the right one.
        if marks["sides"]:
            for (a, b, side) in marks["sides"]:
                if b >= page_start and a <= end_t:
                    colour = (150, 190, 240) if side == "L" else (150, 220, 170) if side == "R" else (210, 210, 210)
                    d.rectangle([x(max(a, page_start)), top + signal_h, x(min(b, end_t)), top + signal_h + 6], fill=colour)

        # Frames a second, as the app measured them.
        rate_top = top + signal_h + 26
        d.text((6, rate_top), "кадров/с", fill=(90, 90, 90), font=tiny)
        max_fps = max([f["fps"] for f in part] + [10])
        for f in part:
            h = f["fps"] / max_fps * rate_h
            d.line([x(f["t"]), rate_top + rate_h - h, x(f["t"]), rate_top + rate_h], fill=(120, 120, 120), width=2)
        d.text((6, rate_top + rate_h - 7), str(max_fps), fill=(150, 150, 150), font=tiny)
        d.text((6, rate_top + rate_h + 1), "0", fill=(150, 150, 150), font=tiny)

        d.text((left, 4), "Сигнал счёта: синяя линия — после сглаживания, серая — до; красный порог — вход, оранжевый — выход.",
               fill=(40, 40, 40), font=small)
        d.text((left, 22), "Зелёные метки — засчитанные повторения, розовые — полные циклы без счёта, серый фон — человека нет в кадре.",
               fill=(40, 40, 40), font=small)
        name = os.path.join(out_dir, "analysis_%d.png" % (len(pages) + 1))
        image.save(name)
        pages.append(name)
    return pages


def draw_clip(signals, rule, out_dir):
    """The signals of a recorded clip; the rule of the draft, when it has one, as two lines."""
    from PIL import Image, ImageDraw

    if not signals:
        return None
    left, top, width, gap, bottom = 84, 76, 1500, 58, 34
    heights = {"wrist": 330, "angles": 330, "hip": 170}
    rule = rule or {}
    t0 = signals[0]["t"]
    seconds = max(1.0, (signals[-1]["t"] - t0) / 1000)
    px = width / seconds
    total = top + heights["wrist"] + gap + heights["angles"] + gap + heights["hip"] + bottom
    image = Image.new("RGB", (left + width + 20, total), "white")
    d = ImageDraw.Draw(image)
    small, tiny = font(14), font(12)

    def x(t):
        return left + (t - t0) / 1000 * px

    def panel(y0, h, series, lines, title):
        values = [value for _, pts in series for _, value in pts if value is not None] + [v for _, v in lines]
        lo, hi = min(values), max(values)
        pad = max(0.12 * (hi - lo), 0.05)
        lo, hi = lo - pad, hi + pad

        def y(v):
            return y0 + (hi - v) / (hi - lo) * h

        step = nice_step(lo, hi, 7)
        v = math.ceil(lo / step) * step
        while v <= hi:
            label = "0" if abs(v) < 1e-9 else ("%+.2f" % v).rstrip("0").rstrip(".")
            d.line([left, y(v), left + width, y(v)], fill=(228, 228, 228))
            d.text((6, y(v) - 7), label, fill=(90, 90, 90), font=tiny)
            v += step
        for colour, pts in series:
            xy = [(x(t), y(value)) for t, value in pts if value is not None]
            for a, b in zip(xy, xy[1:]):
                if b[0] - a[0] < 60 * px / 25:  # a hole in the record is not a line
                    d.line([a, b], fill=colour, width=2)
        for colour, v in lines:
            xx = left
            while xx < left + width:
                d.line([xx, y(v), xx + 8, y(v)], fill=colour, width=2)
                xx += 14
        d.text((left, y0 - 24), title, fill=(40, 40, 40), font=small)

    def series(name, colour):
        return (colour, [(s["t"], s[name]) for s in signals])

    # The thresholds of the draft stand in the panel of their signal.
    thresholds = [((210, 30, 30), rule["enter"]), ((230, 140, 0), rule["exit"])] if "enter" in rule else []
    where = {"WRIST_HEIGHT": "wrist", "HIP_HEIGHT": "hip", "KNEE_ANGLE": "angles", "ELBOW_ANGLE": "angles"}.get(rule.get("signal"))

    def lines(panel_name):
        return thresholds if where == panel_name else []

    y0 = top
    panel(y0, heights["wrist"], [series("wristL", (30, 90, 200)), series("wristR", (20, 140, 160))], lines("wrist"),
          "Высота запястий над тазом в долях торса: синяя линия — левое, зелёная — правое.")
    y0 += heights["wrist"] + gap
    panel(y0, heights["angles"], [series("kneeL", (30, 90, 200)), series("kneeR", (20, 140, 160)),
                                  series("elbowL", (176, 120, 20)), series("elbowR", (196, 70, 170))], lines("angles"),
          "Углы в градусах: колени (синий, зелёный), локти (охра, розовый).")
    y0 += heights["angles"] + gap
    panel(y0, heights["hip"], [series("hip", (110, 110, 110))], lines("hip"),
          "Высота таза над стопами в долях торса.")

    axis_y = y0 + heights["hip"] + 6
    tick = nice_step(0, seconds, 12)
    s = 0.0
    while s <= seconds:
        d.text((left + s * px - 10, axis_y), "%d:%02d" % (int(s // 60), int(s % 60)), fill=(90, 90, 90), font=tiny)
        s += tick
    d.text((left, 4), "Записанный клип по точкам скелета.", fill=(40, 40, 40), font=small)
    if rule:
        d.text((left, 24), "Пороги черновика (%s): красный — вход %.2f, оранжевый — выход %.2f." % (
            rule.get("signal"), rule.get("enter", 0), rule.get("exit", 0)), fill=(40, 40, 40), font=small)
    name = os.path.join(out_dir, "clip.png")
    image.save(name)
    return name


def still_ms(name):
    m = re.search(r"f_(-?\d+)", name)
    return (0, int(m.group(1))) if m else (1, name)


def contact_sheet(frames_dir, out_path, cells=48, cell=(180, 240), columns=8):
    """Up to [cells] camera stills, evenly spread over the record, with their times."""
    from PIL import Image, ImageDraw

    if not os.path.isdir(frames_dir):
        return None
    names = sorted((n for n in os.listdir(frames_dir) if n.endswith(".jpg")), key=still_ms)
    if not names:
        return None
    if len(names) > cells:
        pick = sorted({round(i * (len(names) - 1) / (cells - 1)) for i in range(cells)})
        names = [names[i] for i in pick]
    rows = (len(names) + columns - 1) // columns
    w, h = cell[0] * columns, (cell[1] + 18) * rows
    sheet = Image.new("RGB", (w, h), "white")
    d = ImageDraw.Draw(sheet)
    tiny = font(12)
    for i, name in enumerate(names):
        try:
            im = Image.open(os.path.join(frames_dir, name)).convert("RGB")
        except Exception:
            continue
        im.thumbnail(cell)
        cx, cy = (i % columns) * cell[0], (i // columns) * (cell[1] + 18)
        sheet.paste(im, (cx + (cell[0] - im.width) // 2, cy))
        key = still_ms(name)
        d.text((cx + 4, cy + cell[1] + 2), clock(key[1]) if key[0] == 0 else name, fill=(60, 60, 60), font=tiny)
    sheet.save(out_path)
    return out_path


# ----------------------------------------------------------------------------- the story

def percent(a, b):
    return "%.0f%%" % (100.0 * a / b) if b else "—"


def main():
    ap = argparse.ArgumentParser(description="Разбор отладочной записи приложения «Тренер с гирей».")
    ap.add_argument("record", help="папка записи или её zip-архив")
    ap.add_argument("--out", help="куда писать картинки (по умолчанию <запись>/_analysis)")
    args = ap.parse_args()

    # The console may expect any encoding; the text is Russian.
    try:
        sys.stdout.reconfigure(encoding="utf-8")
    except Exception:
        pass

    record = os.path.abspath(unpack(args.record))
    report = os.path.join(record, "report.txt")
    if not os.path.isfile(report):
        sys.exit("В записи нет report.txt: %s" % record)
    out_dir = args.out or os.path.join(record, "_analysis")
    os.makedirs(out_dir, exist_ok=True)

    headers, events, frames = parse_report(report)
    by_kind = {}
    for t, kind, text in events:
        by_kind.setdefault(kind, []).append((t, text))

    print("=== Запись %s" % os.path.basename(record))
    for key in ("time", "device", "app", "source", "settings", "selection", "provider"):
        if key in headers:
            print("%-9s %s" % (key + ":", headers[key]))

    print("\n=== Что делало приложение")
    for t, kind, text in events:
        if kind == "features":
            continue
        line = text if len(text) <= 220 else text[:220] + "…"
        print("%7s  %-13s %s" % (clock(t), kind, line))
    if "features" in by_kind:
        t, text = by_kind["features"][-1]
        print("\nПоследние признаки движения (%s): %s" % (clock(t), text[:1500]))

    exercise = None
    for t, text in by_kind.get("exercise", []):
        exercise = kv(text)
        exercise["t"] = t
    is_clip = "teach" in os.path.basename(record)
    clip = []
    clip_rule = None

    print("\n=== Камера")
    if not frames and is_clip:
        # A clip has no frame lines of its own; its points are in the skeleton log.
        clip = clip_signals(parse_skeleton(os.path.join(record, "skeleton.txt"))) \
            if os.path.isfile(os.path.join(record, "skeleton.txt")) else []
        print("Кадров в записи клипа нет." if not clip else (
            "Клип: %d кадров с человеком за %.1f с; длина торса в метрах: медиана %.2f, от %.2f до %.2f." % (
                len(clip), (clip[-1]["t"] - clip[0]["t"]) / 1000,
                statistics.median([s["torso"] for s in clip]), min(s["torso"] for s in clip), max(s["torso"] for s in clip))))
    elif not frames:
        print("Кадров в записи нет.")
    else:
        with_pose = [f for f in frames if f["pose"]]
        dts = [f["dt"] for f in frames[1:] if f["dt"] > 0]
        stalls = [(a["t"], b["t"]) for a, b in zip(with_pose, with_pose[1:]) if b["t"] - a["t"] > 500]
        gaps, run = [], None
        for f in frames + [{"t": frames[-1]["t"] + 1, "pose": 1}]:
            if not f["pose"]:
                run = run if run is not None else f["t"]
            elif run is not None:
                if f["t"] - run > 500:
                    gaps.append((run, f["t"]))
                run = None
        sizes = sorted({text for _, text in by_kind.get("frame", [])})
        fps = [f["fps"] for f in with_pose if f["fps"] > 0]
        torsors = [f["torso"] for f in with_pose if f.get("torso")]
        reached = len(with_pose) / max(1, (frames[-1]["t"] - frames[0]["t"]) / 1000)
        print("Длина записи %s (%d кадров, размер кадра %s)." % (
            clock(frames[-1]["t"]), len(frames), ", ".join(sizes) or "—"))
        print("Человек в кадре: %s кадров." % percent(len(with_pose), len(frames)))
        print("До счёта дошло в среднем %.1f кадров в секунду; пауза между кадрами: медиана %d мс, 95%% до %d мс, максимум %d мс." % (
            reached,
            statistics.median(dts) if dts else 0,
            sorted(dts)[int(len(dts) * 0.95)] if dts else 0,
            max(dts) if dts else 0,
        ))
        if fps:
            print("Скорость распознавания по приложению: медиана %d, минимум %d, максимум %d кадров/с." % (
                statistics.median(fps), min(fps), max(fps)))
            if statistics.median(fps) > reached * 1.5:
                print("  До счёта доходит заметно меньше кадров, чем распознаёт камера: часть теряется по пути.")
        if reached < 8:
            print("  Кадров мало: быстрая фаза движения может пройти между кадрами, и порог не сработает.")
        if torsors:
            print("Длина торса в метрах: медиана %.2f, от %.2f до %.2f (меньше — человек дальше)." % (
                statistics.median(torsors), min(torsors), max(torsors)))
        for line in tracking_quality(os.path.join(record, "skeleton.txt")):
            print(line)
        for a, b in gaps[:30]:
            print("  %s–%s (%.1f с) человека в кадре не было." % (moment(a), moment(b), (b - a) / 1000))
        for a, b in stalls[:30]:
            print("  %s–%s (%.1f с) пауза между кадрами с человеком." % (moment(a), moment(b), (b - a) / 1000))

    marks = {"reps": [], "missed": [], "sets": [], "sides": []}
    rule = None
    print("\n=== Счёт")
    if exercise is None:
        if not is_clip:
            print("Упражнение не было выбрано: считать нечего.")
        elif by_kind.get("draft"):
            t, text = by_kind["draft"][-1]
            print("Черновик упражнения из клипа (%s): %s" % (clock(t), text[:700]))
            m = re.search(r"rule=RepRule\(signal=(\w+), enter=(-?[\d.]+), exit=(-?[\d.]+)\)", text)
            if m:
                clip_rule = {"signal": m.group(1), "enter": float(m.group(2)), "exit": float(m.group(3))}
        elif by_kind.get("record"):
            t, text = by_kind["record"][-1]
            print("Клип записан (%s): %s" % (clock(t), text))
    elif exercise.get("mode") != "REPS" or exercise.get("signal", "-") == "-":
        print("Упражнение «%s» идёт по времени, порогов счёта нет." % exercise.get("name", "?"))
        for t, text in by_kind.get("set", []):
            print("  %s закрыт подход: %s" % (clock(t), text))
    else:
        enter, exit_ = float(exercise["enter"]), float(exercise["exit"])
        rule = {"enter": enter, "exit": exit_}
        unilateral = exercise.get("sides") == "UNILATERAL"
        reps, sets = counted_reps(frames, exercise["t"])
        spoken = [t for t, text in by_kind.get("say", []) if text.strip().isdigit()]
        points = [(f["t"], f["smooth"]) for f in sorted(frames, key=lambda r: r["t"])
                  if f["stage"] == "R" and f["t"] >= exercise["t"] and f["smooth"] is not None]
        cyc = cycles(points, enter, exit_)
        full = [c for c in cyc if c["work_reached"] and c["back_reached"]]

        print("«%s». Пороги: вход %.2f, выход %.2f%s." % (
            exercise.get("name", "?"), enter, exit_, "; одна рука, счёт по рабочей" if unilateral else ""))
        print("Засчитано повторений: %d. Названо голосом: %d (пока упражнение ещё не названо, счёт не звучит)." % (
            len(reps), len(spoken)))
        print("Полных циклов сигнала видно: %d из %d." % (len(full), len(cyc)))
        if len(full) < len(reps):
            print("  Циклов видно меньше, чем засчитано: при редких кадрах часть циклов проходит между кадрами.")

        short_work = [c for c in cyc if not c["work_reached"]]
        short_back = [c for c in cyc if c["work_reached"] and not c["back_reached"]]
        if short_work:
            print("Циклов, где сигнал не дошёл до порога входа: %d (хуже всего %.0f%% пути): %s" % (
                len(short_work), 100 * min(c["work_part"] for c in short_work),
                ", ".join(clock(c["work"]) for c in short_work[:12])))
        if short_back:
            print("Циклов, где сигнал не вернулся к порогу выхода: %d (хуже всего %.0f%% пути): %s" % (
                len(short_back), 100 * min(c["back_part"] for c in short_back),
                ", ".join(clock(c["back"]) for c in short_back[:12])))

        uncounted = []
        for c in full:
            if not any(c["work"] - 400 <= t <= c["back"] + 400 for t in reps):
                uncounted.append(c)
                marks["missed"].append(c["back"])
        if uncounted:
            print("Полные циклы, которые не засчитаны: %s." % ", ".join(clock(c["back"]) for c in uncounted[:15]))
            print("  Так бывает, когда в этот момент терялся человек, менялась рабочая сторона или подход был закрыт.")

        for s in sets:
            print("  Подход %s%s: %d повторений, с %s до %s." % (
                s["set"], " (" + s["side"] + ")" if unilateral else "", s["reps"],
                clock(s["at"][0]) if s["at"] else "—", clock(s["at"][-1]) if s["at"] else "—"))
            marks["sets"].append((s["at"][0] if s["at"] else 0, "подход %s" % s["set"]))
        for t, text in by_kind.get("set", []):
            k = kv(text)
            length = int(k["end"]) - int(k["start"]) if "end" in k and "start" in k else None
            print("  %s закрыт подход %s: %s повторений, длился %s." % (
                clock(t), k.get("n", "?"), k.get("reps", "?"), clock(length) if length is not None else "?"))

        if len(reps) >= 2:
            gaps = sorted(b - a for a, b in zip(reps, reps[1:]))
            median = statistics.median(gaps)
            long_gaps = [(a, b) for a, b in zip(reps, reps[1:]) if b - a > max(2_000, 1.8 * median)]
            print("Между засчитанными повторениями: медиана %.1f с." % (median / 1000))
            for a, b in long_gaps[:12]:
                inside = [c for c in full if a < c["work"] < b]
                lost = any(not f["pose"] for f in frames if a <= f["t"] <= b)
                print("  %s–%s (%.1f с): полных циклов сигнала за это время без счёта: %d%s." % (
                    moment(a), moment(b), (b - a) / 1000, len(inside), ", человек пропадал из кадра" if lost else ""))

        if unilateral:
            run = None
            for f in sorted(frames, key=lambda r: r["t"]):
                if f["stage"] != "R" or not f["pose"]:
                    continue
                if run is None or f["side"] != run[2]:
                    if run is not None:
                        marks["sides"].append((run[0], f["t"], run[2]))
                    run = (f["t"], f["t"], f["side"])
            if run is not None:
                marks["sides"].append((run[0], frames[-1]["t"], run[2]))
            switches = marks["sides"][1:]
            print("Смена рабочей стороны по приложению: %d." % len(switches))
            for a, _, side in switches[:12]:
                print("  %s — сторона %s" % (
                    clock(a), {"L": "левая", "R": "правая"}.get(side, "неизвестна")))

        marks["reps"] = reps

    for t, text in by_kind.get("leave", []):
        note = kv(text).get("note", "")
        if note:
            print("\nЗаметка: %s" % note)

    print("\n=== Картинки")
    try:
        pages = draw_pages(frames, rule, marks, out_dir)
        if is_clip:
            picture = draw_clip(clip, clip_rule, out_dir)
            if picture:
                pages.append(picture)
        for p in pages:
            print(p)
        sheet = contact_sheet(os.path.join(record, "frames"), os.path.join(out_dir, "stills.png"))
        if sheet:
            print(sheet)
        if not pages and not sheet:
            print("Рисовать нечего.")
    except ImportError:
        print("Картинки не нарисованы: не установлена библиотека Pillow (pip install Pillow).")


if __name__ == "__main__":
    main()
