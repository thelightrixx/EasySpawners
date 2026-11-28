#!/usr/bin/env python3
"""Build the self-contained handbook; --check never writes files."""
from __future__ import annotations
import argparse
import html
import re
import sys
import xml.etree.ElementTree as ET
from html.parser import HTMLParser
from pathlib import Path

class HandbookCheck(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.pages = set()
        self.ids = set()
        self.links = []
        self.errors = []
    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if "id" in attrs:
            if attrs["id"] in self.ids:
                self.errors.append("Duplicate HTML id: " + attrs["id"])
            self.ids.add(attrs["id"])
        if tag == "section" and "page" in attrs.get("class", "").split():
            page = attrs.get("data-id", "")
            if not re.fullmatch(r"[a-z0-9-]+", page) or page in self.pages:
                self.errors.append("Invalid or duplicate page: " + page)
            self.pages.add(page)
        if tag == "a" and attrs.get("href", "").startswith("#/"):
            self.links.append(attrs["href"].split("/")[1])

def render(root):
    ns = {"m": "http://maven.apache.org/POM/4.0.0"}
    version = ET.parse(root / "pom.xml").findtext("m:version", namespaces=ns)
    docs = root / "docs"
    pages = "\n\n".join(p.read_text(encoding="utf-8") for p in sorted((docs / "pages").glob("*.html")))
    for config in ("general", "spawners", "messages", "gui", "commands"):
        source = root / "paper/src/main/resources/config" / (config + ".yml")
        pages = pages.replace("@YAML:" + config + "@", html.escape(source.read_text(encoding="utf-8").rstrip()))
    licenses = "\n".join('<h3>' + name + '</h3><pre class="license-text">' + html.escape((docs / "licenses" / filename).read_text(encoding="utf-8")) + '</pre>'
        for name, filename in (("Poppins", "Poppins-OFL.txt"), ("JetBrains Mono", "JetBrainsMono-OFL.txt")))
    values = {
        "@VERSION@": html.escape(version),
        "@STYLE@": (docs / "assets/handbook.css").read_text(encoding="utf-8"),
        "@SCRIPT@": (docs / "assets/handbook.js").read_text(encoding="utf-8"),
        "@PAGES@": pages,
        "@LICENSES@": licenses,
    }
    result = (docs / "template.html").read_text(encoding="utf-8")
    for key in ("@PAGES@", "@LICENSES@", "@VERSION@", "@STYLE@", "@SCRIPT@"):
        result = result.replace(key, values[key])
    if re.search(r"@(VERSION|STYLE|SCRIPT|PAGES|LICENSES|YAML:[a-z]+)@", result):
        raise ValueError("Unexpanded template marker")
    check = HandbookCheck()
    check.feed(result)
    check.errors += ["Broken handbook page link: " + page for page in check.links if page not in check.pages]
    if check.errors:
        raise ValueError("\n".join(check.errors))
    if len(check.pages) < 15:
        raise ValueError("Incomplete handbook")
    return result.replace("\r\n", "\n").rstrip() + "\n", len(check.pages), version

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parent.parent)
    args = parser.parse_args()
    root = args.root.resolve()
    content, count, version = render(root)
    destination = root / "docs/index.html"
    if args.check:
        if not destination.exists() or destination.read_text(encoding="utf-8") != content:
            print("Handbook is stale. Run: python scripts/render-docs.py", file=sys.stderr)
            return 1
    else:
        destination.write_text(content, encoding="utf-8", newline="\n")
    print(f"Handbook {'verified' if args.check else 'rendered'}: {version}, {count} pages, offline assets")
    return 0

if __name__ == "__main__":
    try:
        sys.exit(main())
    except (ValueError, OSError, ET.ParseError) as failure:
        print(failure, file=sys.stderr)
        sys.exit(1)
