"""Natural Malayalam voice for every audio class (Amal, 23 Dec 2026: free voice, but natural).

Each class story in data/topics.json is read by the same free Microsoft neural voice as Bus mode (edge-tts),
in parts of about 2,500 letters, and squeezed to small mono mp3 (32 kbps) so the phone downloads less.
Output: classaudio/classes.json + the mp3 files. Files already in the 'class-audio' release are not made again
(their names are a hash of voice + style + text), so a run only makes the new or changed classes.
The phone downloads only the classes of the next class days (see ClassAudio.java).
"""
import asyncio, datetime, hashlib, json, os, re, subprocess, sys

import edge_tts

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, 'classaudio')
sys.path.insert(0, os.path.join(ROOT, 'tools'))
from make_audio import ML, EN, STYLE, is_ml, clean  # same voices as Bus mode (Midhun lively, Amal's pick)

MAX = 2500       # letters per mp3 part
KEEP = 900       # GitHub allows 1000 files in a release: keep the newest classes under this


def load(name):
    with open(os.path.join(ROOT, 'data', name), encoding='utf-8') as f:
        return json.load(f)


def chunks(story):
    """Join story lines into parts of up to MAX letters; a part never mixes Malayalam and English voices."""
    out, cur, cv = [], [], None
    for line in [clean(x) for x in story.split('\n') if x.strip()]:
        v = ML if is_ml(line) else EN
        if cur and (v != cv or sum(len(x) + 1 for x in cur) + len(line) > MAX):
            out.append((cv, ' '.join(cur))); cur = []
        cur.append(line); cv = v
    if cur:
        out.append((cv, ' '.join(cur)))
    return out


def fname(voice, text):
    rate, pitch = STYLE.get(voice, ('-5%', '+0Hz'))
    return hashlib.sha1(('c32|' + voice + '|' + rate + '|' + pitch + '|' + text).encode()).hexdigest()[:16] + '.mp3'


async def speak(text, voice, path):
    rate, pitch = STYLE.get(voice, ('-5%', '+0Hz'))
    raw = path + '.raw.mp3'
    for attempt in range(4):
        try:
            await edge_tts.Communicate(text, voice, rate=rate, pitch=pitch).save(raw)
            if os.path.getsize(raw) > 500:
                subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-i', raw, '-ac', '1', '-b:a', '32k', path], check=True)
                os.remove(raw)
                return
        except Exception as e:
            print('retry', attempt, voice, e, file=sys.stderr)
        await asyncio.sleep(3 + attempt * 5)
    raise RuntimeError('could not make audio: ' + text[:60])


async def main():
    os.makedirs(OUT, exist_ok=True)
    have = set(x.strip() for x in open(sys.argv[1]).read().split()) if len(sys.argv) > 1 and os.path.exists(sys.argv[1]) else set()
    top, sched = load('topics.json'), load('schedule.json')
    order = [x['id'] for x in sched.get('lessons', [])]
    lessons = top.get('lessons', {})
    ids = [i for i in order if lessons.get(i, {}).get('story')] + [i for i in lessons if lessons[i].get('story') and i not in order]
    plan, total = {}, 0
    for i in ids:
        parts = [{'file': fname(v, t), 'voice': v, 'text': t, 'pause': 600} for v, t in chunks(lessons[i]['story'])]
        plan[i] = parts
    # newest classes first until the file limit
    keep, n = [], 0
    for i in reversed(ids):
        if n + len(plan[i]) > KEEP:
            break
        keep.append(i); n += len(plan[i])
    made = 0
    classes = {}
    for i in reversed(keep):
        for p in plan[i]:
            path = os.path.join(OUT, p['file'])
            if p['file'] not in have and not os.path.exists(path):
                await speak(p['text'], p['voice'], path)
                made += 1
        classes[i] = {'parts': [{'file': p['file'], 'pause': p['pause']} for p in plan[i]]}
    with open(os.path.join(OUT, 'classes.json'), 'w', encoding='utf-8') as f:
        json.dump({'made': datetime.datetime.utcnow().isoformat() + 'Z', 'classes': classes}, f, ensure_ascii=False)
    print(f'{len(classes)} classes, {n} files, {made} new mp3 files')


if __name__ == '__main__':
    asyncio.run(main())
