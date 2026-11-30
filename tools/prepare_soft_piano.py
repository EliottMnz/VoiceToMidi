"""Prépare la sélection douce Salamander (Python 3 + ffmpeg, aucun module externe)."""
import argparse
import array
import concurrent.futures
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import urllib.parse
import urllib.request
import wave

REVISION = "3382bf9496bba2486f5ab0de55a264d1dfc38404"
BASE = f"https://raw.githubusercontent.com/sfzinstruments/SalamanderGrandPiano/{REVISION}/"

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--ffmpeg", required=True)
    parser.add_argument("--cache", type=Path, required=True)
    args = parser.parse_args()
    args.cache.mkdir(parents=True, exist_ok=True)
    target = Path(__file__).resolve().parents[1] / "app/src/main/resources/piano"
    target.mkdir(parents=True, exist_ok=True)
    def fetch(name):
        path = args.cache / name.replace("/", "_")
        if not path.exists():
            path.write_bytes(urllib.request.urlopen(BASE + urllib.parse.quote(name), timeout=90).read())
        return path
    offsets = [int(x) for x in re.findall(r"\$OFF\d+ (\d+)", fetch("Data/vel_04.txt").read_text())]
    tuning = [int(x) for x in re.findall(r"\$TUNE\d+ (-?\d+)", fetch("Data/tune_ret.txt").read_text())]
    def convert(item):
        i, midi = item
        name = {9: "A", 0: "C", 3: "D#", 6: "F#"}[midi % 12] + str(midi // 12 - 1) + "v4.flac"
        source = fetch("Samples/" + name)
        rate = 48000 * 2 ** (tuning[i] / 1200)
        filters = f"atrim=start_sample={offsets[i]},asetpts=PTS-STARTPTS,asetrate={rate:.8f},aresample=44100,lowpass=f=6500"
        pcm = subprocess.check_output([args.ffmpeg, "-v", "error", "-i", str(source), "-af", filters,
            "-t", "8", "-ac", "1", "-ar", "44100", "-f", "s16le", "-"])
        samples = array.array("h", pcm)
        if sys.byteorder != "little": samples.byteswap()
        # Sortie douce du sample et suppression de l'offset DC, sans normaliser chaque touche.
        dc = sum(samples) / len(samples)
        fade = min(17640, len(samples))
        for n in range(len(samples)):
            gain = min(1.0, n / 88, (len(samples) - 1 - n) / fade)
            samples[n] = round((samples[n] - dc) * gain)
        peak = max(abs(x) for x in samples)
        if sys.byteorder != "little": samples.byteswap()
        output = target / f"{midi}.wav"
        with wave.open(str(output), "wb") as wav:
            wav.setnchannels(1); wav.setsampwidth(2); wav.setframerate(44100); wav.writeframes(samples.tobytes())
        return dict(midi=midi, source="Samples/" + name, offset=offsets[i], tuningCents=tuning[i],
            sourceSha256=hashlib.sha256(source.read_bytes()).hexdigest(),
            sha256=hashlib.sha256(output.read_bytes()).hexdigest(), peak=peak)
    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
        manifest = list(pool.map(convert, enumerate(range(21, 109, 3))))
    (target / "sources.json").write_text(json.dumps(dict(author="Alexander Holm", license="CC-BY-3.0",
        repository="https://github.com/sfzinstruments/SalamanderGrandPiano", revision=REVISION,
        modifications="Couche v4, offsets et accordage retuned du SFZ, mono PCM16 44100 Hz, filtre 6500 Hz, 8 s maximum et fondus.",
        samples=manifest), indent=2, ensure_ascii=False), encoding="utf-8")
    (target / "LICENSE.txt").write_bytes(fetch("LICENSE").read_bytes())
    (target / "NOTICE.txt").write_text("Salamander Grand Piano V3 — Alexander Holm\n"
        "Source : https://github.com/sfzinstruments/SalamanderGrandPiano/tree/" + REVISION + "\n"
        "Remappage SFZ et accordage retuned : kinwie.\n"
        "Licence : Creative Commons Attribution 3.0 Unported — https://creativecommons.org/licenses/by/3.0/\n"
        "Adaptation VoiceToMidi : couche douce v4, sélection tous les 3 demi-tons, offsets et accordage retuned du SFZ, "
        "mono PCM16 à 44,1 kHz, filtrage 6,5 kHz, durée maximale de 8 s, retrait DC et fondus. "
        "Aucune affiliation ni approbation par l'auteur. Ces sons ne viennent pas de LABS.\n", encoding="utf-8")
    print("Prepared", len(manifest), "samples; peaks", min(x["peak"] for x in manifest), max(x["peak"] for x in manifest))

if __name__ == "__main__": main()
