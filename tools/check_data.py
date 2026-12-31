"""Check the app's data files before publishing. Usage: python3 tools/check_data.py <folder with the json files>
Prints OK or a list of problems and exits 1."""
import json, os, sys
D = sys.argv[1] if len(sys.argv) > 1 else 'data'
E = []
def load(n):
    p = os.path.join(D, n)
    if not os.path.exists(p): return None
    try: return json.load(open(p, encoding='utf-8'))
    except Exception as x: E.append(f'{n}: not valid JSON ({x})'); return None
def chk(q, where, need_s=False, need_tml=False):
    o = q.get('o')
    if not (isinstance(o, list) and len(o) == 4 and len({str(x).strip().lower() for x in o}) == 4): E.append(f'{where}: needs 4 different options: {str(q.get("q"))[:60]}')
    if not (isinstance(q.get('a'), int) and 0 <= q['a'] < 4): E.append(f'{where}: answer index must be 0-3: {str(q.get("q"))[:60]}')
    if not str(q.get('q', '')).strip() or not str(q.get('e', '')).strip(): E.append(f'{where}: empty question or explanation')
    if need_s and q.get('s') not in ('Quant', 'Reasoning', 'English', 'GA'): E.append(f'{where}: bad subject {q.get("s")}')
    if need_tml and (not q.get('t') or not q.get('ml')): E.append(f'{where}: missing t or ml: {str(q.get("q"))[:60]}')

b = load('bank.json')
if b:
    seen = set()
    for i, q in enumerate(b.get('q', [])):
        chk(q, f'bank.q[{i}]', True)
        k = str(q.get('q')).strip().lower()
        if k in seen: E.append(f'bank.q[{i}]: duplicate question: {k[:60]}')
        seen.add(k)
    for c in b.get('cloze', []):
        if not c.get('p') or len(c.get('b', [])) < 1: E.append(f'cloze {c.get("id")}: needs p and b')
        for j, x in enumerate(c.get('b', [])):
            chk({'q': c.get('p'), **x}, f'cloze {c.get("id")} blank {j+1}')
            if f'({j+1})' not in c.get('p', ''): E.append(f'cloze {c.get("id")}: passage has no blank ({j+1})')
    for c in b.get('rc', []):
        if not c.get('p') or len(c.get('qs', [])) < 3: E.append(f'rc {c.get("id")}: needs p and 3+ qs')
        for j, x in enumerate(c.get('qs', [])): chk(x, f'rc {c.get("id")} q{j+1}')
    for v in b.get('vocab', []):
        if not all(v.get(k) for k in ('w', 'm', 'syn', 'ant', 'ex')) or v['w'].lower() not in v['ex'].lower(): E.append(f'vocab {v.get("w")}: bad item')

p = load('pattern.json')
if p:
    for k, n in (('Quant', 20), ('Reasoning', 20), ('GA', 25), ('English', 25)):
        a = p.get(k)
        if not (isinstance(a, list) and all(isinstance(x, list) and len(x) == 2 and isinstance(x[0], str) and isinstance(x[1], int) and x[1] > 0 for x in a)): E.append(f'pattern.{k}: must be [["Topic", count], ...]'); continue
        if sum(x[1] for x in a) != n: E.append(f'pattern.{k}: counts add to {sum(x[1] for x in a)}, must be {n}')
    if not isinstance(p.get('log', []), list) or not isinstance(p.get('notes', []), list): E.append('pattern: log and notes must be lists')

c = load('ca.json')
if c:
    for d in c.get('days', []):
        for i, q in enumerate(d.get('quiz', [])): chk(q, f'ca {d.get("date")} quiz {i}')
m = load('monthly.json')
if m:
    for mo in m.get('months', []):
        for i, q in enumerate(mo.get('quiz', [])): chk(q, f'monthly {mo.get("month")} quiz {i}')
        for v in mo.get('videos', []):
            if not str(v.get('url', '')).startswith('https://www.youtube.com/results?search_query='): E.append(f'monthly {mo.get("month")}: video links must be YouTube search links')
pr = load('practice.json')
if pr:
    for d in pr.get('days', []):
        for i, q in enumerate(d.get('q', [])): chk(q, f'practice {d.get("date")} q{i}', True)
lq = load('lessonquiz.json')
if lq:
    for k, v in lq.get('quizzes', {}).items():
        for i, q in enumerate(v): chk(q, f'lessonquiz {k} q{i}')
for n in ('topics.json', 'updates.json', 'schedule.json', 'mocks.json'): load(n)
kq = load('kpsc_pyq.json')
if kq:
    KP = kq.get('papers') or {}
    for k, v in KP.items():
        if not (v.get('date') and v.get('code') and str(v.get('qp', '')).startswith('https://') and str(v.get('key', '')).startswith('https://')): E.append(f'kpsc paper {k}: needs date, code, paper and key links')
    seenk = set()
    for q in kq.get('qs') or []:
        w = f'kpsc {q.get("p")} {q.get("n")}'
        if q.get('p') not in KP: E.append(w + ': unknown paper')
        if (q.get('p'), q.get('n')) in seenk: E.append(w + ': repeated')
        seenk.add((q.get('p'), q.get('n')))
        o = q.get('o')
        if not (isinstance(o, list) and len(o) == 4 and len(set(o)) == 4 and all(str(x).strip() for x in o)): E.append(w + ': needs 4 different options')
        if q.get('a') not in (0, 1, 2, 3): E.append(w + ': bad answer index')
        if not str(q.get('q', '')).strip(): E.append(w + ': empty question')
pq = load('pyq.json')
if pq:
    papers = pq.get('papers', {}); seenq = set()
    sch = load('schedule.json') or {}; lids = {l.get('id') for l in sch.get('lessons', [])}
    for i, q in enumerate(pq.get('qs', [])):
        w = f'pyq {q.get("p")} {q.get("n")}'; chk(q, w, True)
        if q.get('p') not in papers: E.append(f'{w}: paper not listed')
        if not q.get('l') or any(x not in lids for x in q.get('l', [])): E.append(f'{w}: class id not in schedule: {q.get("l")}')
        k = (q.get('p'), q.get('n'))
        if k in seenq: E.append(f'{w}: duplicate')
        seenq.add(k)
    for k, v in papers.items():
        if not (v.get('date') and v.get('slot') and (str(v.get('src', '')).startswith('https://') or v.get('own'))): E.append(f'pyq paper {k}: needs date, slot and source link')
cq = load('chsl_pyq.json')
if cq:
    papers = cq.get('papers', {}); seenq = set()
    sch = load('schedule.json') or {}; lids = {l.get('id') for l in sch.get('lessons', [])}
    for q in cq.get('qs', []):
        w = f'chsl {q.get("p")} {q.get("n")}'; chk(q, w, True)
        if q.get('p') not in papers: E.append(f'{w}: paper not listed')
        if any(x not in lids for x in q.get('l', [])): E.append(f'{w}: class id not in schedule: {q.get("l")}')
        k = (q.get('p'), q.get('n'))
        if k in seenq: E.append(f'{w}: duplicate')
        seenq.add(k)
    for k, v in papers.items():
        if not (v.get('date') and str(v.get('src', '')).startswith('https://')): E.append(f'chsl paper {k}: needs date and source link')
im = load('indiamap.json')
if im:
    S = im.get('states', {}); cells = set()
    for c, v in S.items():
        if (v.get('x'), v.get('y')) in cells: E.append(f'indiamap {c}: two states on one square')
        cells.add((v.get('x'), v.get('y')))
    names = set()
    for p_ in im.get('places', []):
        if p_.get('st') not in S: E.append(f'indiamap {p_.get("n")}: unknown state {p_.get("st")}')
        if p_.get('k') not in ('park', 'dam', 'river', 'lake', 'capital'): E.append(f'indiamap {p_.get("n")}: bad kind')
        if (p_.get('n'), p_.get('k')) in names: E.append(f'indiamap {p_.get("n")}: duplicate')
        names.add((p_.get('n'), p_.get('k')))

import datetime, re
ex = load('exams.json')
if ex:
    ids = set()
    for x in ex.get('items', []):
        w = f"exams {x.get('id')}"
        for k in ('id', 'body', 'name', 'status', 'text', 'apply'):
            if not x.get(k): E.append(f'{w}: missing {k}')
        if x.get('id') in ids: E.append(f'{w}: duplicate id')
        ids.add(x.get('id'))
        if x.get('status') not in ('open', 'soon', 'closed'): E.append(f'{w}: bad status')
        for k in ('start', 'end'):
            if x.get(k):
                try: datetime.date.fromisoformat(x[k])
                except Exception: E.append(f'{w}: bad date {k}')
        if x.get('status') == 'open' and not x.get('end'): E.append(f'{w}: open but no last date')
        for k in ('apply', 'notice', 'src'):
            if x.get(k) and not re.match(r'https://', x[k]): E.append(f'{w}: {k} not https')
        for pp in x.get('posts', []):
            if len(pp) not in (4, 5, 6) or (len(pp) >= 5 and pp[4] not in ('em', 'en', 'chk')): E.append(f'{w}: post needs [cat,name,dept,tag,lang em|en|chk,need?]')
            if len(pp) == 6:
                nd = pp[5]
                if not isinstance(nd, dict): E.append(f'{w} {pp[0]}: need must be an object'); continue
                if nd.get('edu') not in ('10', '12', 'iti', 'dip', 'deg', 'pg'): E.append(f'{w} {pp[0]}: need.edu must be 10|12|iti|dip|deg|pg')
                for a in nd.get('also', []):
                    if not (isinstance(a, dict) and re.match(r'^[a-z0-9-]+$', a.get('k', '')) and a.get('t')): E.append(f'{w} {pp[0]}: need.also items need k (a-z0-9-) and t')
                b = nd.get('born')
                if b is not None:
                    try: assert len(b) == 2 and datetime.date.fromisoformat(b[0]) < datetime.date.fromisoformat(b[1])
                    except Exception: E.append(f'{w} {pp[0]}: need.born must be [from,to] dates')
                for k in nd.get('pwd', []):
                    if k not in ('b', 'd', 'l', 'm', 'a', 'sld', 'id', 'mi'): E.append(f'{w} {pp[0]}: bad need.pwd code {k}')
                if not str(nd.get('src', '')).startswith('https://'): E.append(f'{w} {pp[0]}: need.src must be the https page it came from')

en = load('english.json')
if en:
    ids = set()
    for q in en.get('qs', []):
        chk(q, 'english.json', need_tml=True)
        if q.get('lv') not in ('text', 'ssc', 'series'): E.append(f'english.json: level must be text, ssc or series: {q.get("id")}')
        if q.get('id') in ids: E.append(f'english.json: repeated id {q.get("id")}')
        ids.add(q.get('id'))
    for c in en.get('cards', []):
        if not (c.get('id') and c.get('w') and c.get('m') and c.get('kind') in ('word', 'idiom', 'ows', 'spell') and c.get('lv') in ('text', 'ssc', 'series')): E.append(f'english.json: bad card {c.get("id")}')
        if c.get('id') in ids: E.append(f'english.json: repeated id {c.get("id")}')
        ids.add(c.get('id'))

if E:
    print('PROBLEMS:', len(E)); [print(' -', e) for e in E[:60]]; sys.exit(1)
print('OK')
