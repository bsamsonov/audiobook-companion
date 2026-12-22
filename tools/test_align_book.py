import json
import os
import tempfile
import unittest
from unittest import mock

import align_book

try:
    import numpy
except ImportError:  # only the gigaam engine needs it
    numpy = None


class WordsTest(unittest.TestCase):
    def test_whisper_words_start_at_a_space_or_a_segment(self):
        def token(text, ms):
            return {'text': text, 'offsets': {'from': ms}}
        data = {'transcription': [
            {'tokens': [token('[_BEG_]', 0), token(' Wind', 100), token('ibank', 200), token(',', 300), token(' said', 400)]},
            {'tokens': [token('He', 900), token("'s", 950), token(' in', 1000)]}]}
        self.assertEqual([('windibank', 100), ('said', 400), ("he's", 900), ('in', 1000)], align_book.Whisper.words(data))

    def test_gigaam_words(self):
        data = {'segments': [[[' My', 40], [' de', 200], ['ar', 280], [',', 300]], [], [['Fellow', 25000]]]}
        self.assertEqual([('my', 40), ('dear', 200), ('fellow', 25000)], align_book.Gigaam.words(data))

    def test_respell_follows_the_book(self):
        book = {'mr': 900, 'mister': 2, 'two': 5, 'doctor': 7, 'dr': 7, '10': 3, 'ten': 1}
        heard = ['mister', '2', 'doctor', '10', 'missus', 'fellow']
        self.assertEqual(['mr', 'two', 'doctor', '10', 'missus', 'fellow'], [align_book.respell(w, book) for w in heard])


class EngineChoiceTest(unittest.TestCase):
    def choose(self, *options, environ=None):
        with mock.patch('importlib.util.find_spec', return_value=True), mock.patch('shutil.which', return_value='cli'), \
                mock.patch.dict(os.environ, environ or {}), mock.patch('sys.argv', ['align_book', 'b', 'a', '-o', 'o', *options]), \
                mock.patch('os.nice', create=True), mock.patch('os.makedirs'), \
                mock.patch('align_book.make_engine', side_effect=lambda args, error: self.stop(align_book_make(args, error))):
            with self.assertRaises(Chosen) as chosen:
                align_book.main()
        return chosen.exception.args[0]

    @staticmethod
    def stop(engine):
        raise Chosen(engine)

    def test_gigaam_is_the_default_even_with_a_whisper_model_set(self):
        engine = self.choose(environ={'WHISPER_MODEL': '/models/ggml-small.bin'})
        self.assertEqual(align_book.GIGAAM_MODELS[0], engine.name)

    def test_whisper_on_request(self):
        engine = self.choose('--engine', 'whisper', environ={'WHISPER_MODEL': '/models/ggml-small.bin'})
        self.assertEqual('ggml-small.bin', engine.key)


class Chosen(Exception):
    pass


align_book_make = align_book.make_engine


class Engine:
    """Writes what it is told to and counts the runs."""
    words = staticmethod(lambda data: [tuple(w) for w in data])

    def __init__(self, key, heard):
        self.key, self.heard, self.runs = key, heard, 0

    def recognise(self, audio, stem):
        self.runs += 1
        with open(stem + '.part.json', 'w') as f:
            json.dump([[self.heard, 0]], f)


class CacheTest(unittest.TestCase):
    def test_transcripts_of_engines_and_models_are_kept_apart(self):
        engines = [Engine('ggml-small.bin', 'whisper'),
                   Engine(align_book.Gigaam(align_book.GIGAAM_MODELS[0], None, 1).key, 'v4'),
                   Engine(align_book.Gigaam(align_book.GIGAAM_MODELS[1], None, 1).key, 'multilingual')]
        probe = mock.Mock(stdout='1.5\n')
        with tempfile.TemporaryDirectory() as folder, mock.patch('subprocess.run', return_value=probe):
            audio = os.path.join(folder, 'ch01.mp3')
            with open(audio, 'wb') as f:
                f.write(b'one')
            for _ in range(2):
                for e in engines:
                    self.assertEqual(([(e.heard, 0)], 1500), align_book.transcribe(audio, folder, e))
            self.assertEqual([1, 1, 1], [e.runs for e in engines])
            with open(audio, 'wb') as f:
                f.write(b'two')  # same name and size, other audio
            align_book.transcribe(audio, folder, engines[1])
            self.assertEqual([1, 2, 1], [e.runs for e in engines])

    def test_whisper_key_is_the_model_file_as_before(self):
        self.assertEqual('ggml-small.bin', align_book.Whisper('whisper-cli', '/models/ggml-small.bin', 1).key)


@unittest.skipIf(numpy is None, 'needs numpy')
class ChunksTest(unittest.TestCase):
    def test_cuts_in_the_pause_and_loses_nothing(self):
        rate = align_book.RATE
        samples = numpy.full(60 * rate, 8000, numpy.int16)
        samples[20 * rate:20 * rate + rate // 2] = 0
        pieces = list(align_book.chunks(samples))
        self.assertTrue(20 * rate < pieces[0][1] < 20.5 * rate, pieces[0])
        self.assertEqual([0] + [end for _, end in pieces[:-1]], [start for start, _ in pieces])
        self.assertEqual(len(samples), pieces[-1][1])
        self.assertLessEqual(max(end - start for start, end in pieces), align_book.CHUNK * rate)

    def test_short_and_empty_audio(self):
        self.assertEqual([(0, 10)], list(align_book.chunks(numpy.zeros(10, numpy.int16))))
        self.assertEqual([], list(align_book.chunks(numpy.zeros(0, numpy.int16))))


if __name__ == '__main__':
    unittest.main()
