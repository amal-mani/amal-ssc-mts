"""Collect the cartoon lesson scripts into data/toons.json and give every spoken line its mp3 file name.
Usage: python3 tools/build_toons.py <folder with toon_*.json> [slug ...]   (only the slugs given, or all)"""
import glob, json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from toon_names import fname, clean

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
IDS = {'unni', 'chinnu', 'kuttan', 'leela', 'mathai', 'kunjappan', 'babu', 'shantha', 'annie', 'joji'}
BGS = {'teashop', 'readingroom', 'junction', 'estate', 'verandah', 'market'}
src, want = sys.argv[1], set(sys.argv[2:])
out_p = os.path.join(ROOT, 'data', 'toons.json')
out = json.load(open(out_p, encoding='utf-8')) if os.path.exists(out_p) else {'updated': '', 'toons': {}}
for p in sorted(glob.glob(os.path.join(src, 'toon_*.json'))):
    slug = os.path.basename(p)[5:-5]
    if want and slug not in want:
        continue
    d = json.load(open(p, encoding='utf-8'))
    for sc in d['scenes']:
        assert sc['bg'] in BGS and set(sc['cast']) <= IDS and len(sc['cast']) <= 3, (slug, sc['bg'], sc['cast'])
        for ln in sc['lines']:
            assert ln['who'] in sc['cast'], (slug, ln)
            ln['t'] = clean(ln['t'])
            ln['f'] = fname(ln['who'], bool(ln.get('en')), ln['t'])
    topics = d['topic'] if isinstance(d['topic'], list) else [d['topic']]
    out['toons'][slug] = {'topics': topics, 'title': d['title'], 'scenes': d['scenes'],
                          'chars': sum(len(l['t']) for s in d['scenes'] for l in s['lines'])}
    print(slug, topics, len(d['scenes']), 'scenes', sum(len(s['lines']) for s in d['scenes']), 'lines')
import datetime
out['updated'] = datetime.date.today().isoformat()
json.dump(out, open(out_p, 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
