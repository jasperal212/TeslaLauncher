"""Turns Overpass JSON files (or zips of them) into the app's map files in app/src/main/assets.
Usage: python3 -I tools/pack_map.py roads file...   |   python3 -I tools/pack_map.py streets file..."""
import json, math, os, re, struct, sys, zipfile

def mercator(lat):
    return math.degrees(math.log(math.tan(math.pi / 4 + math.radians(lat) / 2)))

def speed(s):
    m = re.match(r'\s*(\d{1,3})\s*(mph)?', s or '')
    if not m:
        return 0
    v = int(m.group(1))
    if m.group(2):
        v = int(v * 1.609 + 0.5)
    return v if v <= 200 else 0

def kind(h):
    if not h:
        return 4
    if h.startswith(('motorway', 'trunk')):
        return 0
    if h.startswith('primary'):
        return 1
    return 2 if h in ('secondary', 'tertiary') else 3

def documents(path):
    if zipfile.is_zipfile(path):
        with zipfile.ZipFile(path) as z:
            for n in z.namelist():
                if not n.endswith('/'):
                    yield json.loads(z.read(n))
    else:
        with open(path, 'rb') as f:
            yield json.load(f)

def main(name, paths):
    out_dir = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app', 'src', 'main', 'assets')
    os.makedirs(out_dir, exist_ok=True)
    count = limits = 0
    with open(os.path.join(out_dir, name + '2.bin'), 'wb') as out:
        for p in paths:
            for doc in documents(p):
                if 'remark' in doc:
                    sys.exit('The server did not finish: ' + doc['remark'])
                for e in doc['elements']:
                    g = e.get('geometry') or []
                    if len(g) < 2:
                        continue
                    t = e.get('tags', {})
                    v = speed(t.get('maxspeed'))
                    out.write(struct.pack('>BBi', kind(t.get('highway')), v, len(g)))
                    for pt in g:
                        out.write(struct.pack('>ff', pt['lon'], mercator(pt['lat'])))
                    count += 1
                    limits += v > 0
    print(name, 'ways:', count, 'with speed limit:', limits)

if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2:])
