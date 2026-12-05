#!/usr/bin/env python3
"""Builds a compact Flashpoint game index for the app (id, title, alternate titles, platform, source).

Pages through Flashpoint's public FPFSS game list and writes a gzipped TSV plus the time it was made,
so the app can look games up offline and later fetch only newer changes.
Usage: fp_index.py <out_dir>
"""
import gzip, json, os, re, sys, time, urllib.request
from urllib.parse import urlparse, unquote

BASE = "https://fpfss.flashpointarchive.org"

def get(url, tries=4):
    for i in range(tries):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "FMHYPocket-index", "Accept-Encoding": "gzip"})
            with urllib.request.urlopen(req, timeout=120) as r:
                data = r.read()
                if r.headers.get("Content-Encoding") == "gzip":
                    data = gzip.decompress(data)
                return json.loads(data)
        except Exception as e:
            if i == tries - 1:
                raise
            time.sleep(3 * (i + 1))

def key(u):
    """Short form of an address, matching the app's Flashpoint.keyOf: site name + last path part."""
    u = (u or "").strip()
    if not u:
        return ""
    try:
        p = urlparse(u if re.match(r"^[a-z]+://", u, re.I) else "https://" + u)
        host = (p.hostname or "").lower()
        if host.startswith("www."):
            host = host[4:]
        core = host.rsplit(".", 1)[0] if "." in host else host
        core = core.rsplit(".", 1)[-1]
        segs = [x for x in p.path.split("/") if x]
        last = unquote(segs[-1]).lower() if segs else ""
        last = re.sub(r"\.(swf|html?|php)$", "", last)
        return core + "/" + last
    except Exception:
        return ""

def keys(source):
    return " ".join(sorted({k for k in (key(x) for x in re.split(r"[\s;,]+", source or "")) if len(k) > 3}))

def clean(s):
    return (s or "").replace("\t", " ").replace("\r", " ").replace("\n", " ").strip()

def main():
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    before = time.strftime("%Y-%m-%dT%H:%M:%S.000Z", time.gmtime())
    games = {}
    after_id = ""
    pages = 0
    while True:
        res = get(f"{BASE}/api/games?after=1970-01-01&before={before}&afterId={after_id}")
        page = res.get("games") or []
        if not page:
            break
        for g in page:
            if g.get("Deleted"):
                games.pop(g["id"], None)
                continue
            games[g["id"]] = "\t".join(clean(x) for x in (g["id"], g.get("title"), g.get("alternate_titles"), g.get("platform_name"), keys(g.get("source"))))
        after_id = page[-1]["id"]
        pages += 1
        print(f"page {pages}: {len(games)} games", flush=True)
    with gzip.open(os.path.join(out, "index.tsv.gz"), "wt", encoding="utf-8", compresslevel=9) as f:
        for line in games.values():
            f.write(line + "\n")
    with open(os.path.join(out, "index_date.txt"), "w") as f:
        f.write(before)
    print(f"wrote {len(games)} games")

if __name__ == "__main__":
    main()
