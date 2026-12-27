#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Takes the drawings for typical school apps from Lawnicons, for "Icons in der Farbe".

    git clone --depth 1 https://github.com/LawnchairLauncher/lawnicons
    scripts/app-drawings.py lawnicons

Writes app_drawing_*.xml, AppDrawings.kt and the credits. Lawnicons is under the Apache License 2.0. It has more than
11,000 drawings; only those of the apps in PACKAGES are taken. An app Lawnicons does not know is reported.
"""

import argparse
import pathlib
import re
import subprocess
import xml.etree.ElementTree as ET

PACKAGES = """
org.localsend.localsend_app
org.geogebra.android org.geogebra.android.calculator.suite org.geogebra.android.geometry org.geogebra.android.g3d
com.collabora.libreoffice org.documentfoundation.libreoffice com.microsoft.office.word com.microsoft.office.excel
com.microsoft.office.powerpoint com.microsoft.office.officehubrow com.microsoft.office.onenote com.microsoft.teams
com.google.android.apps.docs com.google.android.apps.docs.editors.docs com.google.android.apps.docs.editors.sheets
com.google.android.apps.docs.editors.slides com.google.android.apps.classroom
org.mozilla.firefox org.mozilla.focus org.mozilla.fennec_fdroid com.android.chrome org.chromium.chrome com.microsoft.emmx com.brave.browser
de.rwth_aachen.phyphox com.ichi2.anki org.kiwix.kiwixmobile org.wikipedia
com.nextcloud.client com.nextcloud.talk2 org.videolan.vlc org.jitsi.meet com.moodle.moodlemobile
org.catrobat.paintroid com.duolingo com.quizlet.quizletandroid
com.google.android.apps.maps app.organicmaps net.osmand net.osmand.plus com.google.earth com.noctuasoftware.stellarium_free
com.adobe.reader com.artifex.mupdf.viewer.app com.foobnix.pro.pdf.reader org.grapheneos.pdfviewer com.android.camera2 com.google.android.GoogleCamera com.sec.android.app.camera net.sourceforge.opencamera com.android.calculator2
com.google.android.calculator com.sec.android.app.popupcalculator com.android.calendar com.google.android.calendar com.samsung.android.calendar
com.android.deskclock com.google.android.deskclock com.sec.android.app.clockpackage com.android.gallery3d com.sec.android.gallery3d com.google.android.apps.photos
com.android.documentsui com.google.android.documentsui com.google.android.apps.nbu.files com.sec.android.app.myfiles
com.samsung.android.app.notes com.google.android.keep com.google.android.youtube com.android.contacts com.google.android.contacts
de.danoeh.antennapod com.simplemobiletools.gallery.pro org.fossify.gallery org.fossify.calculator org.fossify.notes org.fossify.voicerecorder org.fossify.calendar org.fossify.paint
com.android.soundrecorder com.google.android.apps.recorder com.sec.android.app.voicenote com.google.android.apps.translate
md.obsidian net.cozic.joplin
org.schabi.newpipe com.canva.editor com.xodo.pdf.reader
us.zoom.videomeetings com.simpleclub.android de.ard.audiothek de.swr.avp.ard
org.telegram.messenger org.thoughtcrime.securesms im.vector.app
""".split()

# Websites, for bookmarks: the domain and the name of the drawing in Lawnicons.
SITES = {"geogebra.org": "geogebra", "lernsax.de": "lernsax", "wikipedia.org": "wikipedia"}

NS = "{http://www.w3.org/2000/svg}"
APP = pathlib.Path(__file__).resolve().parent.parent / "android/app/src/main"
KNOWN = {"fill", "stroke", "stroke-width", "stroke-linecap", "stroke-linejoin", "stroke-miterlimit", "fill-rule", "transform", "d", "cx", "cy",
         "r", "rx", "ry", "x", "y", "width", "height", "x1", "x2", "y1", "y2", "points", "opacity", "fill-opacity", "stroke-opacity", "style"}


def outline(tag, a):
    def n(name, default=0.0):
        return float(a.get(name, default))
    if tag == "path":
        return a["d"]
    if tag in ("circle", "ellipse"):
        rx, ry = (n("r"), n("r")) if tag == "circle" else (n("rx"), n("ry"))
        return f"M{n('cx') - rx:g} {n('cy'):g}a{rx:g} {ry:g} 0 1 0 {2 * rx:g} 0a{rx:g} {ry:g} 0 1 0 {-2 * rx:g} 0z"
    if tag == "rect":
        x, y, w, h = n("x"), n("y"), n("width"), n("height")
        rx = min(float(a.get("rx", a.get("ry", 0))), w / 2)
        ry = min(float(a.get("ry", a.get("rx", 0))), h / 2)
        arc = f"a{rx:g} {ry:g} 0 0 1 " if rx else None
        if not arc:
            return f"M{x:g} {y:g}h{w:g}v{h:g}h{-w:g}z"
        return (f"M{x + rx:g} {y:g}h{w - 2 * rx:g}{arc}{rx:g} {ry:g}v{h - 2 * ry:g}{arc}{-rx:g} {ry:g}h{2 * rx - w:g}{arc}{-rx:g} {-ry:g}"
                f"v{2 * ry - h:g}{arc}{rx:g} {-ry:g}z")
    if tag == "line":
        return f"M{n('x1'):g} {n('y1'):g}L{n('x2'):g} {n('y2'):g}"
    if tag in ("polyline", "polygon"):
        return "M" + a["points"].strip() + ("z" if tag == "polygon" else "")
    raise ValueError(f"<{tag}>")


def group(transform):
    """Attributes of a <group>, one after the other as nested groups."""
    for name, values in re.findall(r"(\w+)\(([^)]*)\)", transform):
        v = [float(x) for x in re.split(r"[\s,]+", values.strip())]
        if name == "translate":
            yield {"translateX": v[0], "translateY": v[1] if len(v) > 1 else 0}
        elif name == "rotate":
            yield {"rotation": v[0], "pivotX": v[1] if len(v) > 1 else 0, "pivotY": v[2] if len(v) > 1 else 0}
        elif name == "scale":
            yield {"scaleX": v[0], "scaleY": v[-1]}
        else:
            raise ValueError(f"transform {name}")


def draw(element, inherited, lines, depth):
    tag = element.tag.removeprefix(NS)
    if tag in ("title", "desc", "defs", "metadata"):
        return
    own = dict(element.attrib)
    for part in own.pop("style", "").split(";"):
        if ":" in part:
            key, value = part.split(":", 1)
            own[key.strip()] = value.strip()
    own.pop("id", None)
    strange = {k for k in own if "}" not in k} - KNOWN - {"viewBox"}
    if strange:
        raise ValueError(f"attribute {sorted(strange)}")
    transforms = list(group(own.pop("transform", "")))
    a = {**{k: v for k, v in inherited.items()}, **own}
    for t in transforms:
        lines.append("    " * depth + "<group " + " ".join(f'android:{k}="{v:g}"' for k, v in t.items()) + ">")
        depth += 1
    if tag in ("svg", "g"):
        keep = {k: v for k, v in a.items() if k not in ("width", "height", "viewBox", "x", "y")}
        for child in element:
            draw(child, keep, lines, depth)
    else:
        attributes = [f'android:pathData="{outline(tag, a)}"']
        alpha = float(a.get("opacity", 1))
        if a.get("fill", "#000") != "none":
            attributes.append('android:fillColor="#000"')
            if alpha * float(a.get("fill-opacity", 1)) < 1:
                attributes.append(f'android:fillAlpha="{alpha * float(a.get("fill-opacity", 1)):g}"')
            if a.get("fill-rule") == "evenodd":
                attributes.append('android:fillType="evenOdd"')
        if a.get("stroke", "none") != "none":
            attributes += ['android:strokeColor="#000"', f'android:strokeWidth="{a.get("stroke-width", "1").removesuffix("px")}"']
            if alpha * float(a.get("stroke-opacity", 1)) < 1:
                attributes.append(f'android:strokeAlpha="{alpha * float(a.get("stroke-opacity", 1)):g}"')
            for svg, android in (("stroke-linecap", "strokeLineCap"), ("stroke-linejoin", "strokeLineJoin"), ("stroke-miterlimit", "strokeMiterLimit")):
                if svg in a:
                    attributes.append(f'android:{android}="{a[svg]}"')
        lines.append("    " * depth + "<path " + " ".join(attributes) + " />")
    for _ in transforms:
        depth -= 1
        lines.append("    " * depth + "</group>")


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("lawnicons", type=pathlib.Path)
    source = parser.parse_args().lawnicons
    commit = subprocess.run(["git", "-C", source, "rev-parse", "HEAD"], capture_output=True, text=True, check=True).stdout.strip()
    names = {}
    for package, drawable in re.findall(r'component="ComponentInfo\{([^/}]+)/[^}]*\}"\s+drawable="([^"]+)"', (source / "app/assets/appfilter.xml").read_text()):
        names.setdefault(package, drawable)
    found, drawings = {}, {}
    for package in PACKAGES + sorted(SITES):
        name = SITES.get(package) or names.get(package)
        if not name:
            print(f"not in Lawnicons: {package}")
            continue
        if name not in drawings:
            root = ET.parse(source / "svgs" / f"{name}.svg").getroot()
            box = root.get("viewBox", f"0 0 {root.get('width')} {root.get('height')}").split()
            lines = []
            try:
                assert box[:2] == ["0", "0"], "viewBox"
                draw(root, {}, lines, 1)
            except (ValueError, AssertionError) as problem:
                print(f"not converted: {name}: {problem}")
                continue
            drawings[name] = (f'<!-- From Lawnicons, Apache License 2.0. See AppDrawings.kt. -->\n<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
                              f'    android:width="72dp"\n    android:height="72dp"\n    android:viewportWidth="{box[2]}"\n    android:viewportHeight="{box[3]}">\n'
                              + "\n".join(lines) + "\n</vector>\n")
        found[package] = name
    for old in (APP / "res/drawable").glob("app_drawing_*.xml"):
        old.unlink()
    for name, text in drawings.items():
        (APP / f"res/drawable/app_drawing_{name}.xml").write_text(text)
    entries = "\n".join(f'        "{p}" to R.drawable.app_drawing_{n},' for p, n in sorted(found.items()) if p not in SITES)
    sites = "\n".join(f'        "{p}" to R.drawable.app_drawing_{n},' for p, n in sorted(found.items()) if p in SITES)
    (APP / "java/io/github/wi_wissen/goldfish/look/AppDrawings.kt").write_text(f"""package io.github.wi_wissen.goldfish.look

import io.github.wi_wissen.goldfish.R

/**
 * Line drawings of typical school apps, for "Icons in der Farbe" when an app brings none of its own. They come from
 * Lawnicons (https://github.com/LawnchairLauncher/lawnicons, commit {commit}),
 * Apache License 2.0, turned into vector drawables by scripts/app-drawings.py. Do not edit this file by hand.
 */
object AppDrawings {{
    val OF: Map<String, Int> = mapOf(
{entries}
    )

    private val SITES: Map<String, Int> = mapOf(
{sites}
    )

    /** [name]: the package of an app, or the host of a website, which also counts for every name below it. */
    fun find(name: String): Int? = OF[name] ?: SITES.entries.firstOrNull {{ name == it.key || name.endsWith("." + it.key) }}?.value
}}
""")
    print(f"{len(found)} apps and websites, {len(drawings)} drawings, {sum(map(len, drawings.values())) // 1024} KiB")


if __name__ == "__main__":
    main()
