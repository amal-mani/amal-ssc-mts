"""Make the daily Bus mode audio pack with natural Microsoft neural voices (free, via edge-tts).

Malayalam text is read by ml-IN-MidhunNeural, English by en-IN-PrabhatNeural.
Output: audio/pack.json plus mp3 files in audio/. The workflow uploads them to the
'audio-latest' release, and the phone app downloads them so they play offline.
"""
import asyncio, datetime, hashlib, json, os, random, re, sys

import edge_tts

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, 'audio')
ML, EN = 'ml-IN-MidhunNeural', 'en-IN-PrabhatNeural'
ABCD = 'ABCD'


def load(name):
    with open(os.path.join(ROOT, 'data', name), encoding='utf-8') as f:
        return json.load(f)


def is_ml(t):
    return bool(re.search('[ഀ-ൿ]', t or ''))


def clean(t):
    return re.sub(r'\s+', ' ', str(t or '')).strip()


def part(text, pause=600):
    text = clean(text)
    return {'text': text, 'voice': ML if is_ml(text) else EN, 'pause': pause} if text else None


def build():
    ca, bank = load('ca.json'), load('bank.json')
    day = ca['days'][0]
    items = []

    def add(kind, title, *parts):
        ps = [p for p in parts if p]
        if ps:
            items.append({'kind': kind, 'title': clean(title)[:200], 'parts': ps})

    add('intro', 'Bus mode', part('ബസ് മോഡ് തുടങ്ങുന്നു. ആദ്യം ഇന്നത്തെ വാർത്തകൾ, പിന്നെ ക്വിസ്, പിന്നെ ഇന്നത്തെ വാക്കുകൾ. ഹെഡ്സെറ്റ് ബട്ടൺ ഒരു തവണ അമർത്തിയാൽ നിർത്താം.', 800))
    for x in day['items']:
        add('news', x['title'], part(x['title'] + '.', 400), part(x.get('ml') or x['text'], 400),
            part('Remember: ' + x['gk']) if x.get('gk') else None)
    for i, x in enumerate(day['items'][:10]):
        add('newsquiz', 'News quiz ' + str(i + 1),
            part('News quiz. ' + x['title'] + '. What do you remember about this?', 6000),
            part(x.get('ml') or x['text']))
    # 15 GK and English questions, the same set for everyone today
    rnd = random.Random(day['date'])
    pool = [q for q in bank.get('q', []) if q.get('s') in ('GA', 'English') and len(q.get('o', [])) == 4
            and len(str(q.get('q', ''))) < 260 and '\n' not in str(q.get('q', ''))]
    rnd.shuffle(pool)
    for i, q in enumerate(pool[:15]):
        qt = re.sub(r'[\s:.?]+$', '', re.sub(r'_+', ' blank ', str(q['q'])))
        opts = '. '.join('Option ' + ABCD[k] + ': ' + str(o) for k, o in enumerate(q['o']))
        a = int(q['a'])
        add('quiz', 'Question ' + str(i + 1), part('Question ' + str(i + 1) + '. ' + qt + '? ' + opts + '. Think now.', 7000),
            part('The answer is ' + ABCD[a] + ': ' + str(q['o'][a]) + '.', 400), part(q.get('ml') or q.get('e')))
    voc = bank.get('vocab', [])
    if voc:
        s = (datetime.date.fromisoformat(day['date']).toordinal() * 5) % len(voc)
        for k in range(5):
            v = voc[(s + k) % len(voc)]
            add('word', 'Word: ' + v['w'], part(f"{v['w']}. Meaning: {v['m']}. Same as {v['syn']}. Opposite of {v['ant']}. Example: {v['ex']}", 400),
                part(v.get('ml')))
    return day['date'], items


async def speak(text, voice, path):
    for attempt in range(4):
        try:
            await edge_tts.Communicate(text, voice, rate='-5%').save(path)
            if os.path.getsize(path) > 500:
                return
        except Exception as e:
            print('retry', attempt, voice, e, file=sys.stderr)
        await asyncio.sleep(3 + attempt * 5)
    raise RuntimeError('could not make audio: ' + text[:60])


async def main():
    os.makedirs(OUT, exist_ok=True)
    date, items = build()
    n = 0
    for it in items:
        for p in it['parts']:
            name = hashlib.sha1((p['voice'] + '|' + p['text']).encode()).hexdigest()[:16] + '.mp3'
            path = os.path.join(OUT, name)
            if not os.path.exists(path):
                await speak(p['text'], p['voice'], path)
                n += 1
            p['file'] = name
    with open(os.path.join(OUT, 'pack.json'), 'w', encoding='utf-8') as f:
        json.dump({'date': date, 'made': datetime.datetime.utcnow().isoformat() + 'Z', 'items': items}, f, ensure_ascii=False)
    print(f'{len(items)} items, {n} new mp3 files, for {date}')


if __name__ == '__main__':
    asyncio.run(main())
