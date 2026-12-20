#!/usr/bin/env python3
"""Generează web/eibi-sites.js din README.TXT al EiBi (capitolul IV, codurile emițătoarelor).

  curl -o /tmp/README.TXT http://www.eibispace.de/dx/README.TXT
  python3 android/tools/eibi-sites.py /tmp/README.TXT > android/web/eibi-sites.js

Rezultat: EIBI_SITES = { ITU: { cod: [lat, lon], ... , '': emițătorul principal } }
"""
import json, re, sys

COORD = re.compile(r"""(\d{1,2})([NS])\s?(\d{1,2})(?:'(\d{1,2})(?:\.\d+)?"?)?\s*-\s*(\d{1,3})([EW])(\d{1,2})(?:'(\d{1,2})(?:\.\d+)?"?)?""")

def deg(d, h, m, s):
    v = int(d) + int(m) / 60 + (int(s) if s else 0) / 3600
    return round(-v if h in 'SW' else v, 2)

def main(path):
    text = open(path, encoding='windows-1252', errors='replace').read().splitlines()
    start = next(i for i, l in enumerate(text) if l.strip().startswith('IV) Transmitter site codes'))
    sites, itu = {}, None
    for line in text[start + 1:]:
        if line.startswith('US Air Force'):
            break
        m = re.match(r'^ {3}([A-Z]{1,3}):\s+(.*)$', line)
        if m:
            itu, rest = m.group(1), m.group(2)
        elif itu and re.match(r'^ {6,}\S', line):
            rest = line.strip()
        else:
            continue
        c = COORD.search(rest)
        if not c:
            continue
        ll = [deg(c[1], c[2], c[3], c[4]), deg(c[5], c[6], c[7], c[8])]
        k = re.match(r'^([A-Za-z0-9]{1,3})-', rest)
        code = k.group(1) if k else ''
        sites.setdefault(itu, {}).setdefault(code, ll)
    # o țară cu un singur emițător: acela e și cel principal
    for v in sites.values():
        if '' not in v and len(v) == 1:
            v[''] = next(iter(v.values()))
    out = json.dumps(sites, ensure_ascii=False, separators=(',', ':'), sort_keys=True)
    print('/* Emițătoarele EiBi (README.TXT, cap. IV): ITU → cod → [lat, lon]; „” = emițătorul principal.\n'
          '   Generat de android/tools/eibi-sites.py – nu se editează de mână. */')
    print('window.EIBI_SITES = ' + out + ';')

main(sys.argv[1])
