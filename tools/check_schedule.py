#!/usr/bin/env python3
"""Timetable check for the MTS Study app. Run: python3 tools/check_schedule.py  (prints SCHEDULE OK or the problems, exit 1 on problems)

Checks data/schedule.json against the timetable built into the app (index.html):
- every class in the app is in schedule.json with the same title, ids are unique
- classes added later by the daily gap check use ids Extra24, Extra25 ... (the app picks them up from schedule.json)
- from Mon 14 Dec 2026: no topic twice, no class on Sunday, Thursday = mock only, 4-5 classes on every class day,
  no class after Sat 20 Feb 2027 (mocks only), nothing in the 9-13 Dec leave
- the tested subjects keep their order by date (a lesson unlocks after the one before it)
- every Thursday from 17 Dec to 18 Feb has a mock
"""
import json, re, sys, datetime, collections, os
R = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..')
L = json.load(open(os.path.join(R, 'data/schedule.json'), encoding='utf-8'))['lessons']
h = open(os.path.join(R, 'android/app/src/main/assets/www/index.html'), encoding='utf-8').read()
i = h.index('const RAW={')
raw = h[i:h.index('};', i)]
tracks = {}
for m in re.finditer(r"(\w+):'((?:[^'\\]|\\.)*)'", raw):
    tracks[m.group(1)] = [(f'{m.group(1)}{n}', x.split(' ', 1)[1].replace("\\'", "'")) for n, x in enumerate(m.group(2).split(';'))]
app = {k: t for v in tracks.values() for k, t in v}
E = []
ids = [l['id'] for l in L]
dup = [k for k, c in collections.Counter(ids).items() if c > 1]
if dup: E.append(f'id used twice: {dup}')
missing = set(app) - set(ids)
if missing: E.append(f'classes in the app but not in schedule.json: {sorted(missing)}')
for k in sorted(set(ids) - set(app)):
    if not re.fullmatch(r'Extra\d+', k) or int(k[5:]) < len(tracks.get('Extra', [])):
        E.append(f'{k}: not in the app. Classes added to schedule.json must use the next free id Extra{len(tracks.get("Extra", []))}, Extra{len(tracks.get("Extra", []))+1} ...')
for l in L:
    for f in ('date', 'id', 'subject', 'title'):
        if not l.get(f): E.append(f'{l.get("id")}: missing {f}')
    if l['id'] in app and app[l['id']] != l['title']: E.append(f'{l["id"]}: title differs from the app')
    if re.fullmatch(r'Extra\d+', l['id']) and l.get('subject') != 'Extra': E.append(f'{l["id"]}: subject must be Extra')
new = [l for l in L if l['date'] >= '2026-12-14']
low = collections.Counter(re.sub(r'\W+', ' ', l['title'].lower()).strip() for l in new)
rep = [t for t, c in low.items() if c > 1]
if rep: E.append(f'topic twice: {rep}')
cnt = collections.Counter()
for l in new:
    wd = datetime.date.fromisoformat(l['date']).weekday()
    if wd == 6: E.append('class on Sunday ' + l['id'])
    if l['subject'] == 'Mock' and wd != 3: E.append('mock not on Thursday ' + l['id'])
    if wd == 3 and l['subject'] != 'Mock': E.append('class on Thursday (mock day) ' + l['id'])
    if l['subject'] != 'Mock' and l['date'] > '2027-02-20': E.append('class after 20 Feb ' + l['id'])
    cnt[l['date']] += 1
for l in L:
    if '2026-12-09' <= l['date'] <= '2026-12-13': E.append('class in the 9-13 Dec leave ' + l['id'])
bad = sorted(d for d, c in cnt.items() if datetime.date.fromisoformat(d).weekday() != 3 and not 4 <= c <= 5)
if bad: E.append(f'days without 4-5 classes: {bad}')
d = datetime.date(2026, 12, 14)
while d <= datetime.date(2027, 2, 20):
    if d.weekday() not in (3, 6) and d.isoformat() not in cnt: E.append(f'no classes on {d}')
    if d.weekday() == 3 and d.isoformat() <= '2027-02-18' and not any(l['date'] == d.isoformat() and l['subject'] == 'Mock' for l in L):
        E.append(f'no mock on Thursday {d}')
    d += datetime.timedelta(days=1)
date = {l['id']: l['date'] for l in L}
for t in ('Quant', 'Reasoning', 'English', 'GA', 'CA', 'Mock'):
    ds = [date[k] for k, _ in tracks.get(t, []) if k in date]
    if ds != sorted(ds): E.append('lesson order by date broken in ' + t)
print(f'{len(L)} classes, {len(new)} from 14 Dec, last class {max(l["date"] for l in new if l["subject"] != "Mock")}, {len(set(ids)-set(app))} added after the app build')
if E:
    print('SCHEDULE PROBLEMS:', *E[:40], sep='\n  '); sys.exit(1)
print('SCHEDULE OK')
