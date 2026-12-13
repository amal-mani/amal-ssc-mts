"""Check that every rewritten class story teaches everything on its checklist.
data/coverage.json lists, for each class id, the points a ~30-minute video class on that part
must teach, each with a phrase that must appear in the story (data/topics.json lessons[id].story).
Classes listed under "pending" are still waiting to be rewritten; they are shown, not failed.
Usage: python3 tools/check_coverage.py [--report]   (exits 1 if any point is missing)"""
import json, sys
cov = json.load(open('data/coverage.json', encoding='utf-8'))
les = json.load(open('data/topics.json', encoding='utf-8'))['lessons']
sched = {l['id']: l for l in json.load(open('data/schedule.json', encoding='utf-8'))['lessons']}
RATE = 13.5  # characters spoken per second in the lively Malayalam voice
bad, tot, ok = [], 0, 0
for cid, pts in cov['classes'].items():
    st = les.get(cid, {}).get('story', '')
    if not st: bad.append(f'{cid}: no story'); continue
    miss = [p[0] for p in pts if p[1] not in st]
    tot += len(pts); ok += len(pts) - len(miss)
    if miss: bad.append(f'{cid}: story misses {", ".join(miss)}')
    if '--report' in sys.argv:
        print(f'{cid:12} {sched.get(cid, {}).get("date", ""):10} {len(pts)-len(miss):3}/{len(pts):<3} points  {len(st)/RATE/60:5.1f} min  {sched.get(cid, {}).get("title", "")}')
for cid in cov.get('pending', []):
    if cid in cov['classes']: bad.append(f'{cid}: listed as pending but already has a checklist')
    else: print(f'pending rewrite: {cid}')
for cid in cov['classes']:
    if cid not in sched: bad.append(f'{cid}: not in schedule.json')
print(f'{ok}/{tot} checklist points covered in {len(cov["classes"])} classes')
if bad:
    print('\n'.join('MISSING ' + b for b in bad)); sys.exit(1)
print('COVERAGE OK')
