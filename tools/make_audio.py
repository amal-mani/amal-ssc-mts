"""Make the daily Bus mode audio pack with natural Microsoft neural voices (free, via edge-tts).

Malayalam text is read by ml-IN-MidhunNeural (lively: faster and higher, see ML_STYLE), English by en-IN-PrabhatNeural.
Output: audio/pack.json plus mp3 files in audio/. The workflow uploads them to the
'audio-latest' release, and the phone app downloads them so they play offline.
"""
import asyncio, datetime, hashlib, json, os, random, re, sys

import edge_tts

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, 'audio')
ML, EN = 'ml-IN-MidhunNeural', 'en-IN-PrabhatNeural'
# How each voice speaks. Malayalam = "Midhun lively" (voice sample 2, Amal's pick on 13 Dec 2026).
# To go back to the old Midhun voice, set ML_STYLE to ('-5%', '+0Hz').
ML_STYLE = ('+15%', '+12Hz')   # (rate, pitch)
EN_STYLE = ('-5%', '+0Hz')
STYLE = {ML: ML_STYLE, EN: EN_STYLE}
ABCD = 'ABCD'


def load(name):
    with open(os.path.join(ROOT, 'data', name), encoding='utf-8') as f:
        return json.load(f)


def is_ml(t):
    return bool(re.search('[ഀ-ൿ]', t or ''))


def clean(t):
    return re.sub(r'\s+', ' ', str(t or '')).strip()


def part(text, pause=350):
    text = clean(text)
    return {'text': text, 'voice': ML if is_ml(text) else EN, 'pause': pause} if text else None


def say(t, maths=False):
    """Make notes speakable: arrows and maths signs as words, so the voice reads them properly."""
    t = clean(t).replace('→', ', gives, ').replace('|', ',').replace('…', ' and so on')
    if maths:
        for a, b in (('×', ' times '), ('÷', ' divided by '), ('−', ' minus '), ('²', ' squared'), ('³', ' cubed'),
                     ('√', ' square root of '), ('%', ' percent'), ('=', ' equals '), ('+', ' plus ')):
            t = t.replace(a, b)
        t = t.replace('⅓', ' and one third').replace('⅔', ' and two thirds').replace('½', ' and a half')
        t = re.sub(r'(\d)\s*/\s*(\d)', r'\1 by \2', t).replace('/', ' divided by ')
    return re.sub(r'\s+([,.])', r'\1', clean(t))


def build():
    ca, bank = load('ca.json'), load('bank.json')
    day = ca['days'][0]
    items = []

    def add(kind, title, *parts):
        ps = [p for p in parts if p]
        if ps:
            items.append({'kind': kind, 'title': clean(title)[:200], 'parts': ps})

    add('intro', 'Bus mode', part('ബസ് മോഡ് തുടങ്ങുന്നു. ആദ്യം ഷോർട്ട്കട്ടുകൾ, പിന്നെ വാർത്തകൾ, ക്വിസ്, ഇന്നത്തെ വാക്കുകൾ. ഹെഡ്സെറ്റ് ബട്ടൺ ഒരു തവണ അമർത്തിയാൽ നിർത്താം.', 500))
    # teaching first: the class notes of today's and the last class day's lessons, then today's shortcuts
    try:
        top, sched = load('topics.json'), load('schedule.json')
        notes = top.get('lessons', {})
        # the class day is today in India (the news in the pack is usually from yesterday)
        today = max(day['date'], (datetime.datetime.utcnow() + datetime.timedelta(hours=5, minutes=30)).date().isoformat())
        days = sorted({x['date'] for x in sched.get('lessons', []) if x['date'] <= today and x['id'] in notes}, reverse=True)[:2]
        # no revision of a class day from before a break (more than three days back), so a restart plays only the new classes
        days = [d for d in days if (datetime.date.fromisoformat(today) - datetime.date.fromisoformat(d)).days <= 3]
        for d in reversed(days):
            # the class notes are no longer read here (error test, 24 Dec 2026): every audio class has its own natural voice
            # in the 'class-audio' release, and these old video-schedule classes cost about 85 MB of mobile data a day
            for x in []:
                n, maths = notes[x['id']], x['subject'] in ('Quant', 'Reasoning')
                head = ('Today\'s class. ' if d == today else 'Revision of the last class. ') + x['subject'] + ': ' + re.sub(r'\s*\+.*$', '', x['title']) + '.'
                if n.get('story'):
                    # the class told as the next part of one continuing Malayalam story (it carries the notes' facts)
                    add('lesson', x['subject'] + ': ' + x['title'], part(head, 500),
                        *[part(t, 600) for t in n['story'].split('\n') if t.strip()])
                    continue
                add('lesson', x['subject'] + ': ' + x['title'], part(head, 500),
                    *[part(say(t, maths), 700) for t in n.get('points', [])],
                    part('Memory tricks.', 300) if n.get('tricks') else None,
                    *[part(say(t, maths), 900) for t in n.get('tricks', [])])
        daily = (top.get('daily') or [{}])[0]
        if daily.get('date', '') >= day['date']:
            for x in daily.get('items', []):
                add('trick', x['s'] + ' shortcut: ' + x['title'],
                    part(x['s'] + ' shortcut. ' + x['title'] + '. ' + say(x['text'], x['s'] in ('Quant', 'Reasoning')), 600))
    except Exception as e:
        print('class notes skipped:', e, file=sys.stderr)
    # current affairs: only the newest day's news (yesterday's or today's in India), never an older day again.
    # When the daily update wrote 'story' (one simple Malayalam story per news item, one per line), today's
    # current affairs is told as those stories, right after the class; otherwise as the plain news items.
    india = (datetime.datetime.utcnow() + datetime.timedelta(hours=5, minutes=30)).date()
    fresh = day['date'] >= (india - datetime.timedelta(days=1)).isoformat()
    news = day['items'] if fresh else []
    # 'episode' = the day's news told as the next part of the class serial (Amal, 15 Dec 2026); else the older 'story'
    stories = [t for t in (day.get('episode') or day.get('story') or []) if str(t).strip()] if fresh else []
    if stories:
        add('castory', "Today's current affairs", part("Today's current affairs.", 500), *[part(t, 600) for t in stories])
    else:
        for x in news:
            add('news', x['title'], part(x['title'] + '.', 250), part(x.get('ml') or x['text'], 300),
                part('Remember: ' + x['gk']) if x.get('gk') else None)
    # weekly Kerala episode (Amal, 1 Jan 2027): the week's Kerala news as a serial part, for Kerala PSC and SSC state GK
    ker = day.get('kerala') if fresh else None
    if ker and ker.get('episode'):
        add('castory', 'This week in Kerala (' + str(ker.get('week', '')) + ')', part('This week in Kerala.', 500),
            *[part(t, 600) for t in ker['episode'] if str(t).strip()])
    for i, x in enumerate(news[:10]):
        add('newsquiz', 'News quiz ' + str(i + 1),
            part('News quiz. ' + x['title'] + '. What do you remember about this?', 2500),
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
        add('quiz', 'Question ' + str(i + 1), part('Question ' + str(i + 1) + '. ' + qt + '? ' + opts + '. Think now.', 3500),
            part('The answer is ' + ABCD[a] + ': ' + str(q['o'][a]) + '.', 250), part(q.get('ml') or q.get('e')))
    voc = bank.get('vocab', [])
    if voc:
        s = (datetime.date.fromisoformat(day['date']).toordinal() * 5) % len(voc)
        for k in range(5):
            v = voc[(s + k) % len(voc)]
            add('word', 'Word: ' + v['w'], part(f"{v['w']}. Meaning: {v['m']}. Same as {v['syn']}. Opposite of {v['ant']}. Example: {v['ex']}", 300),
                part(v.get('ml')))
    return day['date'], items


async def speak(text, voice, path):
    for attempt in range(4):
        try:
            rate, pitch = STYLE.get(voice, ('-5%', '+0Hz'))
            await edge_tts.Communicate(text, voice, rate=rate, pitch=pitch).save(path)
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
            name = hashlib.sha1((p['voice'] + '|' + '|'.join(STYLE.get(p['voice'], ('-5%', '+0Hz'))) + '|' + p['text']).encode()).hexdigest()[:16] + '.mp3'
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
