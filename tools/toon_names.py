"""Voices and file names for the cartoon lessons (Amal, 26 Dec 2026). Shared by tools/build_toons.py
(which writes data/toons.json) and tools/make_toon_audio.py (which makes the mp3 files in the 'toon-audio' release)."""
import hashlib, re

FEMALE = {'chinnu', 'leela', 'shantha', 'annie'}
VOICE = {('ml', 'm'): 'ml-IN-MidhunNeural', ('ml', 'f'): 'ml-IN-SobhanaNeural',
         ('en', 'm'): 'en-IN-PrabhatNeural', ('en', 'f'): 'en-IN-NeerjaNeural'}
STYLE = {'ml': ('+10%', '+0Hz'), 'en': ('-5%', '+0Hz')}


def voice_of(who, en):
    lang = 'en' if en else 'ml'
    return VOICE[(lang, 'f' if who in FEMALE else 'm')], STYLE[lang]


def clean(t):
    return re.sub(r'\s+', ' ', str(t)).strip()


def fname(who, en, text):
    v, (rate, pitch) = voice_of(who, en)
    h = hashlib.sha1('|'.join([v, rate, pitch, clean(text)]).encode('utf-8')).hexdigest()[:16]
    return 't-' + h + '.mp3'
