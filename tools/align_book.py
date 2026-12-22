#!/usr/bin/env python3
"""Aligns an audiobook (audio files in playing order) with the text of its e-book.

Writes a sync map: for each book word heard in the audio, the audio file, the time and the word's
position in the book (block index and UTF-16 offset in the block, as the app's parser sees it).

    tools/align_book.py BOOK.epub CH01.mp3 CH02.mp3 ... -o BOOK.sync.tsv
    tools/align_book.py BOOK.epub CH01.mp3 CH02.mp3 ... -o BOOK.sync.tsv --engine whisper --model ggml-small.bin

The book is read by the shared parser (`kit/tools/book_text.sh`, needs a JDK), so positions match
the app exactly. Speech is recognised with GigaAM (the `onnx-asr` package) or with
whisper.cpp (`whisper-cli`, much slower on a CPU); transcripts are cached next to the output, separately for each engine
and model, so a second run only redoes the alignment.

How: book words and recognised words are lowercased and stripped of punctuation. 4-grams that occur
once in the book anchor the alignment; the longest chain of anchors that goes forward in both
sequences is kept, and the words between two anchors are matched with difflib.
"""

import argparse
import bisect
import collections
import difflib
import hashlib
import importlib.util
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.abspath(__file__))
BOOK_TEXT = os.path.join(HERE, '..', 'kit', 'tools', 'book_text.sh')
WORD = re.compile(r"\w+(?:['’]\w+)*")
N = 4  # anchor n-gram length
GAP = 5000  # longest gap between anchors (in words) that is still matched word by word
RATE = 16000
CHUNK = 25  # seconds of audio GigaAM gets at a time: it loses words in longer pieces
# GigaAM writes titles in full and numbers in digits, novels do the opposite
SPELLING = {'mister': 'mr', 'missus': 'mrs', 'saint': 'st', 'doctor': 'dr'}
SPELLING.update((str(n), word) for n, word in enumerate(
    'one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen '
    'eighteen nineteen twenty'.split(), 1))
GIGAAM_MODELS = ('gigaam-v4-e2e-rnnt', 'gigaam-multilingual-v2-e2e-rnnt')


def norm(word):
    return word.lower().replace('’', "'")


def unescape(text):
    return re.sub(r'\\(.)', lambda m: {'t': '\t', 'n': '\n'}.get(m.group(1), m.group(1)), text)


def utf16(text, i):
    return i if text.isascii() else len(text[:i].encode('utf-16-le')) // 2


def read_book(path):
    """Returns (title, [(word, block, offset)]) using the app's parser."""
    if path.endswith('.tsv'):
        lines = open(path, encoding='utf-8').read().split('\n')
    else:
        out = subprocess.run([BOOK_TEXT, path], check=True, stdout=subprocess.PIPE)
        lines = out.stdout.decode('utf-8').split('\n')
    title = lines[0][1:].split('\t')[0]
    words = []
    for line in lines[1:]:
        if line.startswith('#sentences'):
            break
        if not line:
            continue
        block, _kind, text = line.split('\t', 2)
        text = unescape(text)
        for m in WORD.finditer(text):
            words.append((norm(m.group()), int(block), utf16(text, m.start())))
    return title, words


def audio_fingerprint(path):
    """Hash of the whole file: tells apart audio of the same name and size."""
    h = hashlib.sha1()
    with open(path, 'rb') as f:
        for chunk in iter(lambda: f.read(1 << 20), b''):
            h.update(chunk)
    return h.hexdigest()


def respell(word, counts):
    """The other spelling of the word if the book has it more often; counts: how often each word is in the book."""
    other = SPELLING.get(word, word)
    return other if counts.get(other, 0) > counts.get(word, 0) else word


def split_words(tokens):
    """[(word, ms)] from the [(text, ms)] tokens of one segment; a token with a leading space starts a word."""
    words, current, start = [], '', 0
    for text, ms in tokens:
        if text.startswith(' ') and current:
            words.extend((norm(w), start) for w in WORD.findall(current))
            current = ''
        if not current.strip():
            start = ms
        current += text
    # a segment ends a word: the next one may start without a space
    words.extend((norm(w), start) for w in WORD.findall(current))
    return words


class Whisper:
    """whisper.cpp, run as a program."""

    def __init__(self, cli, model, threads):
        self.cli, self.model, self.threads = cli, model, threads
        self.key = os.path.basename(model)

    def recognise(self, audio, stem):
        with tempfile.TemporaryDirectory() as tmp:
            wav = os.path.join(tmp, 'a.wav')
            subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-i', audio, '-ar', '16000', '-ac', '1', wav],
                           check=True)
            subprocess.run([self.cli, '-m', self.model, '-l', 'en', '-t', str(self.threads), '-ojf',
                            '-of', stem + '.part', '-f', wav],
                           check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    @staticmethod
    def words(data):
        return [word for segment in data['transcription']
                for word in split_words((t['text'], t['offsets']['from']) for t in segment['tokens']
                                        if not t['text'].startswith('[_'))]


class Gigaam:
    """GigaAM through onnx-asr, in this process."""

    def __init__(self, model, folder, threads):
        self.name, self.folder, self.threads = model, folder, threads
        self.key = f'gigaam:{model}:int8:{CHUNK}'
        self.model = None

    def load(self):
        os.environ.setdefault('ORT_DISABLE_TELEMETRY', '1')  # read when onnxruntime is imported
        import onnx_asr
        import onnxruntime
        options = onnxruntime.SessionOptions()
        options.intra_op_num_threads = self.threads
        # idle threads would otherwise spin and take cores from other programs, with no gain in speed
        options.add_session_config_entry('session.intra_op.allow_spinning', '0')
        self.model = onnx_asr.load_model(
            self.name, os.path.join(self.folder, self.name) if self.folder else None, quantization='int8',
            sess_options=options, providers=['CPUExecutionProvider']).with_timestamps()

    def recognise(self, audio, stem):
        import numpy
        if self.model is None:
            self.load()
        pcm = subprocess.run(['ffmpeg', '-loglevel', 'error', '-i', audio, '-ar', str(RATE), '-ac', '1',
                              '-f', 's16le', '-'], check=True, capture_output=True).stdout
        samples = numpy.frombuffer(pcm, numpy.int16)
        language = {'language': 'en'} if 'multilingual' in self.name else {}
        segments = []
        for start, end in chunks(samples):
            result = self.model.recognize(samples[start:end].astype(numpy.float32) / 32768, sample_rate=RATE, **language)
            segments.append([[text, round(start * 1000 / RATE + t * 1000)]
                             for text, t in zip(result.tokens, result.timestamps)])
        with open(stem + '.part.json', 'w', encoding='utf-8') as f:
            json.dump({'engine': 'gigaam', 'model': self.name, 'segments': segments}, f, ensure_ascii=False)

    @staticmethod
    def words(data):
        return [word for segment in data['segments'] for word in split_words(segment)]


def chunks(samples):
    """Yields (start, end) of pieces up to CHUNK seconds long, cut in the quietest place of their second half."""
    import numpy
    limit, step = CHUNK * RATE, RATE // 20
    window = 4  # steps: a pause of 0.2 s
    start = 0
    while len(samples) - start > limit:
        half = samples[start + limit // 2:start + limit].astype(numpy.float32)
        power = (half[:len(half) // step * step].reshape(-1, step) ** 2).mean(axis=1)
        quiet = int(numpy.convolve(power, numpy.ones(window), 'valid').argmin())
        end = start + limit // 2 + quiet * step + window * step // 2
        yield start, end
        start = end
    if start < len(samples):
        yield start, len(samples)


def transcribe(audio, cache, engine):
    """Returns [(word, ms)] for one audio file; the transcript is cached by file name, size, engine and model."""
    key = hashlib.sha1(f'{os.path.basename(audio)}:{os.path.getsize(audio)}:{engine.key}'.encode()).hexdigest()[:12]
    stem = os.path.join(cache, os.path.splitext(os.path.basename(audio))[0] + '.' + key)
    fingerprint = audio_fingerprint(audio)
    if os.path.exists(stem + '.json') and os.path.exists(stem + '.src'):
        if open(stem + '.src').read() != fingerprint:
            os.remove(stem + '.json')  # same name and size, other audio
    if not os.path.exists(stem + '.json'):
        print(f'  recognising {os.path.basename(audio)}', file=sys.stderr, flush=True)
        engine.recognise(audio, stem)
        os.replace(stem + '.part.json', stem + '.json')
    with open(stem + '.src', 'w') as f:
        f.write(fingerprint)
    words = engine.words(json.load(open(stem + '.json', encoding='utf-8', errors='replace')))
    # The last spoken segment can end before the audio does, especially with trailing silence.
    result = subprocess.run(['ffprobe', '-v', 'error', '-show_entries', 'format=duration',
                             '-of', 'default=noprint_wrappers=1:nokey=1', audio],
                            check=True, capture_output=True, text=True)
    seconds = result.stdout.strip()
    duration = 0 if seconds in ('', 'N/A') else round(float(seconds) * 1000)
    return words, duration


def anchors(heard, book):
    """Pairs (i, j): heard[i:i+N] equals book[j:j+N] and that 4-gram occurs once in the book;
    the longest chain increasing in both i and j."""
    counts, where = {}, {}
    for j in range(len(book) - N + 1):
        gram = tuple(book[j:j + N])
        counts[gram] = counts.get(gram, 0) + 1
        where[gram] = j
    pairs = []
    for i in range(len(heard) - N + 1):
        gram = tuple(heard[i:i + N])
        if counts.get(gram) == 1:
            pairs.append((i, where[gram]))
    # longest strictly increasing subsequence by j (pairs are already increasing by i)
    tails, tail_index, previous = [], [], [-1] * len(pairs)
    for k, (_, j) in enumerate(pairs):
        p = bisect.bisect_left(tails, j)
        if p == len(tails):
            tails.append(j)
            tail_index.append(k)
        else:
            tails[p] = j
            tail_index[p] = k
        previous[k] = tail_index[p - 1] if p else -1
    chain, k = [], tail_index[-1] if tail_index else -1
    while k >= 0:
        chain.append(pairs[k])
        k = previous[k]
    return chain[::-1]


def align(heard, book):
    """Returns matched pairs (i, j), increasing in both."""
    matched, last_i, last_j = [], 0, 0
    for i, j in anchors(heard, book) + [(len(heard), len(book))]:
        if i < last_i or j < last_j:
            continue  # overlaps the previous anchor's n-gram
        first, end = last_i == 0, i == len(heard)
        if first and not end:  # before the first anchor: only the book just before it
            last_j = max(last_j, j - 2 * (i - last_i) - 10)
        if end and not first:  # after the last anchor: only the book just after it
            j = min(j, last_j + 2 * (i - last_i) + 10)
        a, b = heard[last_i:i], book[last_j:j]
        if a and b and len(a) <= GAP and len(b) <= GAP:
            sm = difflib.SequenceMatcher(None, a, b, autojunk=False)
            small = len(a) <= 10 and len(b) <= 10 and not (first or end)
            for block in sm.get_matching_blocks():
                if block.size >= 2 or small:  # a lone common word in a long gap is chance
                    matched.extend((last_i + block.a + k, last_j + block.b + k) for k in range(block.size))
        if i < len(heard):
            matched.extend((i + k, j + k) for k in range(N))
        last_i, last_j = i + N, j + N
    return matched


def make_engine(args, error):
    cores = os.cpu_count() or 1
    if args.engine == 'gigaam':
        model = args.model or GIGAAM_MODELS[0]
        if model not in GIGAAM_MODELS:
            error(f'--engine gigaam knows {" and ".join(GIGAAM_MODELS)}, not {model}; a ggml model needs --engine whisper')
        if importlib.util.find_spec('onnx_asr') is None:
            error('--engine gigaam needs the onnx-asr package: pip install "onnx-asr[cpu,hub]" (or use --engine whisper)')
        return Gigaam(model, args.gigaam_dir, args.threads or max(1, cores * 3 // 8))
    model = args.model or os.environ.get('WHISPER_MODEL')
    if not model:
        error('--model or $WHISPER_MODEL is required')
    if not shutil.which(args.cli):
        error(f'{args.cli} not found; set --cli or $WHISPER_CLI')
    return Whisper(args.cli, model, args.threads or cores)


def main():
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    ap.add_argument('book', help='EPUB / FB2 / FB2.ZIP, or a TSV made by BookText')
    ap.add_argument('audio', nargs='+', help='audio files in playing order')
    ap.add_argument('-o', '--output', required=True)
    ap.add_argument('--engine', choices=('whisper', 'gigaam'), default='gigaam', help='default: gigaam')
    ap.add_argument('--model', help='whisper: ggml model file (or $WHISPER_MODEL); '
                                    f'gigaam: {" or ".join(GIGAAM_MODELS)} (default: the first)')
    ap.add_argument('--cli', default=os.environ.get('WHISPER_CLI', 'whisper-cli'), help='whisper-cli (or $WHISPER_CLI)')
    ap.add_argument('--gigaam-dir', default=os.environ.get('GIGAAM_DIR'),
                    help='folder with a subfolder per GigaAM model (or $GIGAAM_DIR; default: the Hugging Face cache)')
    ap.add_argument('--threads', type=int, help='default: every logical core for whisper, 3/8 of them for gigaam '
                                                     '(more is not faster and slows down other programs)')
    ap.add_argument('--cache', help='folder for transcripts (default: OUTPUT.cache)')
    args = ap.parse_args()
    engine = make_engine(args, ap.error)
    if hasattr(os, 'nice'):
        os.nice(10)  # a long run gives way to other programs; whisper-cli inherits it
    cache = args.cache or args.output + '.cache'
    os.makedirs(cache, exist_ok=True)

    title, book = read_book(args.book)
    print(f'{title}: {len(book)} words', file=sys.stderr)
    heard, files = [], []
    counts = collections.Counter(w for w, _, _ in book)
    for n, audio in enumerate(args.audio):
        words, duration = transcribe(audio, cache, engine)
        files.append((os.path.basename(audio), duration))
        if args.engine == 'gigaam':
            words = [(respell(w, counts), ms) for w, ms in words]
        heard.extend((w, n, ms) for w, ms in words)

    pairs = align([w for w, _, _ in heard], [w for w, _, _ in book])
    with open(args.output, 'w', encoding='utf-8', newline='\n') as out:
        out.write(f'#sync\t1\n#book\t{title}\t{len(book)}\n')
        for name, duration in files:
            out.write(f'#audio\t{name}\t{duration}\n')
        for i, j in pairs:
            _, n, ms = heard[i]
            _, block, offset = book[j]
            out.write(f'{n}\t{ms}\t{block}\t{offset}\n')

    for n, (name, _) in enumerate(files):
        total = sum(1 for _, f, _ in heard if f == n)
        mine = [j for i, j in pairs if heard[i][1] == n]
        span = f'book words {mine[0]}..{mine[-1]}' if mine else 'not found in the book'
        share = len(mine) / total if total else 0
        print(f'{name}: {len(mine)}/{total} heard words matched ({share:.0%}), {span}', file=sys.stderr)


if __name__ == '__main__':
    main()
