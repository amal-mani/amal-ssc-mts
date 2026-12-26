"""Natural voices for the cartoon lessons: every line of data/toons.json is read by a free Microsoft neural voice
(edge-tts; male or female, Malayalam or English) into a small mono mp3. Files already in the 'toon-audio'
release (named by a hash of voice + style + text, see tools/toon_names.py) are not made again."""
import asyncio, json, os, subprocess, sys
import edge_tts
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from toon_names import voice_of

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, 'toonaudio')
os.makedirs(OUT, exist_ok=True)
have = set(open(sys.argv[1]).read().split()) if len(sys.argv) > 1 and os.path.exists(sys.argv[1]) else set()
T = json.load(open(os.path.join(ROOT, 'data', 'toons.json'), encoding='utf-8'))['toons']
# cartoons waiting for their play test (not shown in the app yet) get their voices too
_next = os.path.join(ROOT, 'data', 'toons_next.json')
if os.path.exists(_next):
    for k, v in json.load(open(_next, encoding='utf-8'))['toons'].items():
        T.setdefault(k, v)


async def one(ln):
    f = ln['f']
    if f in have or os.path.exists(os.path.join(OUT, f)):
        return
    v, (rate, pitch) = voice_of(ln['who'], bool(ln.get('en')))
    raw = os.path.join(OUT, f + '.raw.mp3')
    for k in range(4):
        try:
            await edge_tts.Communicate(ln['t'], v, rate=rate, pitch=pitch).save(raw)
            break
        except Exception as e:
            print('retry', f, e); await asyncio.sleep(3 * (k + 1))
    else:
        raise SystemExit('voice failed for ' + f)
    subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-i', raw, '-ac', '1', '-b:a', '40k', os.path.join(OUT, f)], check=True)
    os.remove(raw)


async def main():
    lines = [l for t in T.values() for s in t['scenes'] for l in s['lines']]
    print(len(lines), 'lines,', len([l for l in lines if l['f'] not in have]), 'to make')
    for i in range(0, len(lines), 6):
        await asyncio.gather(*[one(l) for l in lines[i:i + 6]])
    need = sorted({l['f'] for l in lines})
    open(os.path.join(OUT, 'need.txt'), 'w').write('\n'.join(need))

asyncio.run(main())
