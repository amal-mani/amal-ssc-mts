"""Makes 4 voice samples (same lines) in samples/: Midhun and Sobhana, each normal and lively (faster, higher)."""
import asyncio, os, edge_tts
TEXT = ("ഹായ് അമൽ! ഇന്ന് നമ്മുടെ കഥ ശതമാനത്തെക്കുറിച്ചാണ്. "
        "ഒരു കടയിൽ ഒരു ഷർട്ടിന് അഞ്ഞൂറ് രൂപ. കടക്കാരൻ പറയുന്നു, ഇരുപത് ശതമാനം ഡിസ്കൗണ്ട്! "
        "അപ്പോൾ നമ്മൾ എത്ര കൊടുക്കണം? അഞ്ഞൂറിന്റെ പത്ത് ശതമാനം അമ്പത്. ഇരുപത് ശതമാനം നൂറ്. "
        "അപ്പോൾ നാനൂറ് രൂപ മാത്രം! കടക്കാരന്റെ മുഖം കണ്ടോ? ചിരിക്കുന്നുണ്ട്, പക്ഷേ ഉള്ളിൽ കരയുന്നുണ്ട്!")
V = [('1-Midhun-normal', 'ml-IN-MidhunNeural', '+0%', '+0Hz'),
     ('2-Midhun-lively', 'ml-IN-MidhunNeural', '+15%', '+12Hz'),
     ('3-Sobhana-normal', 'ml-IN-SobhanaNeural', '+0%', '+0Hz'),
     ('4-Sobhana-lively', 'ml-IN-SobhanaNeural', '+15%', '+12Hz')]
async def main():
    os.makedirs('samples', exist_ok=True)
    for name, voice, rate, pitch in V:
        await edge_tts.Communicate(TEXT, voice, rate=rate, pitch=pitch).save(f'samples/{name}.mp3')
        print(name, os.path.getsize(f'samples/{name}.mp3'))
asyncio.run(main())
