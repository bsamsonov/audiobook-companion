# Offline English dictionaries

Audiobook Companion looks up tapped words and selected phrases in offline dictionaries. The Russian dictionary is shipped with the APK.
A tap on a word in the text of the book opens the translation card in the
lower half of the screen. The card shows translations in the selected language, English glosses and part-of-speech labels when available.
Selected senses can be saved to a TSV file and AnkiDroid with the matched headword and the sentence from the book.

## Source and build

The dictionary comes from WikDict en–ru, derived from Wiktionary via DBnary.
The data is licensed under Creative Commons Attribution–ShareAlike 4.0 (CC BY-SA 4.0).
The APK includes an attribution notice that identifies the TSV conversion as a modification. [Dictionary notice](https://github.com/bsamsonov/listen-read-kit/blob/main/notices/NOTICE.txt)

The dictionary is not in the repositories: `kit/dict/` and `kit/assets/dict.tsv` are ignored by git.
`kit/` is the [Listen Read Kit](https://github.com/bsamsonov/listen-read-kit), a submodule of this repository.

1. The download script defaults to WikDict's `2_2026-06` SQLite release. Set `DICT_URL` to use a different URL.
   The script downloads to `kit/dict/en-ru.sqlite3.part`, checks that `translation` and `simple_translation`
   both contain rows, and then renames the validated file to `kit/dict/en-ru.sqlite3`. [get_dict.sh](https://github.com/bsamsonov/listen-read-kit/blob/main/tools/get_dict.sh)
2. The APK build generates `kit/assets/dict.tsv` if it is missing or if the database or converter is newer.
   It invokes the download script only if regeneration is needed and the SQLite file is missing.
   `aapt2 link` packages the dictionary and notice through `-A ../kit/assets -A ../kit/notices`. [build.sh](../app/build.sh)

## Other languages

Russian is in the APK. The dictionaries of the other languages are listed in [dicts.tsv](https://github.com/bsamsonov/listen-read-kit/blob/main/dicts/dicts.tsv), which is in the APK
too, with the size and the SHA-256 of every file. The files are in the
[`dicts` release of the kit](https://github.com/bsamsonov/listen-read-kit/releases/tag/dicts); they are built by Reader Companion.
A downloaded file is checked before it takes the place of the old one. It has the same TSV format and stays in the private storage of the app.
Every language has its own Anki deck and note type. In `words.tsv` the rows of these languages have an eighth column with the code of the language. The app exports a copy to Downloads when possible as `audiobook_companion_words.tsv`.

## TSV format

The converter opens SQLite read-only. It takes detailed senses from `translation` and uses
`simple_translation` for spellings absent from the detailed table. The SQL ranks rows by
`ORDER BY score DESC, importance DESC, source, seq`. [build_dict.py](https://github.com/bsamsonov/listen-read-kit/blob/main/tools/build_dict.py)

Each UTF-8 line contains five tab-separated fields, with no header.

```text
lookup_key<TAB>display_headword<TAB>part_of_speech<TAB>gloss<TAB>translations
```

- The key lowercases the headword and maps four apostrophe variants to ASCII `'`.
  The display headword keeps its capitalization and apostrophe spelling.
- The converter groups rows by display headword, part of speech, and sense identity.
  It deduplicates translations within a sense and joins them with `, `. It replaces embedded
  line breaks and tabs with spaces, unwraps Wiktionary links in translations, and removes combining acute accents from them.
- The output is sorted by the UTF-8 bytes of the lookup key. Equal keys are contiguous and can
  contain distinct display headwords. Part-of-speech and sense groups retain their insertion order
  from the ranked input. The converter writes a `.part` file before replacing the TSV. [build_dict.py](https://github.com/bsamsonov/listen-read-kit/blob/main/tools/build_dict.py)

## From tap to card

The app copies the APK asset into its private no-backup directory when the copy is missing or the package
update timestamp changes. The copy starts when an activity opens, ahead of the first tap. The card reuses one `WordDict`
instance and runs lookups on a background worker. [WordCard.java](https://github.com/bsamsonov/listen-read-kit/blob/main/ui/src/io/github/bsamsonov/listenreadkit/ui/WordCard.java)

`WordDict` maps the file with `FileChannel.MapMode.READ_ONLY`. For each candidate key, `lowerBound(wanted)`
binary-searches line starts using unsigned UTF-8 bytes. The reader scans and decodes the matching rows,
then groups their senses by display headword. [WordDict.java](https://github.com/bsamsonov/listen-read-kit/blob/main/core/src/io/github/bsamsonov/listenreadkit/core/WordDict.java)

A tap on a word in the text checks nearby three- and two-word expressions (up to two words before and two after the tapped one)
before looking up the word itself. A selection supplies the whole phrase. Both paths also try base forms of the first word,
so `gave up` can match `give up`. The sentence saved with the card is the one around the word in the text of the book. [Words.java](https://github.com/bsamsonov/listen-read-kit/blob/main/core/src/io/github/bsamsonov/listenreadkit/core/Words.java)

The card keeps the first result for each display headword, preselects the first sense, and lets
the reader choose multiple senses of one headword before saving. The tapped word stays marked in the text above the card.
[WordCard.java](https://github.com/bsamsonov/listen-read-kit/blob/main/ui/src/io/github/bsamsonov/listenreadkit/ui/WordCard.java)

## Lemmatization and sense ordering

`Lemmatizer.normalize` lowercases with `Locale.ROOT`, standardizes apostrophes, and strips surrounding
punctuation while retaining an unquoted plural possessive apostrophe. Candidate generation starts
with `Kind.EXACT` and then adds ordered, unique alternatives. [Lemmatizer.java](https://github.com/bsamsonov/listen-read-kit/blob/main/core/src/io/github/bsamsonov/listenreadkit/core/Lemmatizer.java)

- Possessives and clitics can expose a base, as in `dogs'` → `dogs` → `dog` or `didn't` → `did` → `do`.
- Regular rules cover plurals, past and `-ing` forms, comparatives, superlatives, and adverbs.
  They can restore a silent `e`, undo consonant doubling, or change `i` back to `y`.
- A built-in irregular table covers verbs, nouns, and other forms. It maps `flew` to `fly` and
  `feet` to `foot`, and preserves multiple possible bases such as `good` and `well` for `better`.
- Additional rules cover short past forms such as `owed` → `owe`, compound plurals such as
  `gentlemen` → `gentleman`, adverbs such as `tolerably` → `tolerable`, and spelling variants
  such as `organised` → `organize` and `parlour` → `parlor`. [Lemmatizer.java](https://github.com/bsamsonov/listen-read-kit/blob/main/core/src/io/github/bsamsonov/listenreadkit/core/Lemmatizer.java)

The strict lookup pass filters derived senses by candidate type where a specific rule applies.
For example, `case PLURAL` allows nouns, verbs, and numerals, `-ed` and `-ing` candidates allow verbs
and adjectives, and comparative and superlative candidates allow adjectives and adverbs.
Exact and ordinary clitic matches bypass these checks. The reader also corrects a few known
source tags, such as noun-tagged verb senses of `lead`. [WordDict.java](https://github.com/bsamsonov/listen-read-kit/blob/main/core/src/io/github/bsamsonov/listenreadkit/core/WordDict.java)

An empty strict result triggers a strict `un-` lookup for eligible single words, followed by a
relaxed lookup and then a relaxed `un-` lookup if still empty. The relaxed pass can return a noun
such as `seat` for `seated`. A final unrestricted pass can recover an untagged acronym such as
`UFO` for `ufos`. A generated `un-` entry keeps the queried headword and marks the gloss and translations
as negative: the gloss starts with `not:` and the translations with the target language’s negation prefix. [WordDict.java](https://github.com/bsamsonov/listen-read-kit/blob/main/core/src/io/github/bsamsonov/listenreadkit/core/WordDict.java)

Past and participial matches can move verb senses to the top of a headword's results.
The `BASE_FIRST` list also promotes the derived headword for selected spellings, so `found`
can show `find` before `found` and `saw` can show `see` before `saw`. [WordDict.java](https://github.com/bsamsonov/listen-read-kit/blob/main/core/src/io/github/bsamsonov/listenreadkit/core/WordDict.java)

## Coverage and limits

The generated snapshot has 126,267 sense rows, 96,101 display headwords, and 95,219 distinct
lookup keys, including 27,924 multiword keys. It occupies about 10 MB.

The tests cover explicit base forms and sample dictionary rows for forms such as `owed`, `gentlemen`, `tolerably` and
`organised`, UTF-8 lookup, result ordering, part-of-speech filtering, and fallback behavior.
[LemmatizerTest.java](https://github.com/bsamsonov/listen-read-kit/blob/main/core/test/io/github/bsamsonov/listenreadkit/core/LemmatizerTest.java), [WordDictTest.java](https://github.com/bsamsonov/listen-read-kit/blob/main/core/test/io/github/bsamsonov/listenreadkit/core/WordDictTest.java), [WordsTest.java](https://github.com/bsamsonov/listen-read-kit/blob/main/core/test/io/github/bsamsonov/listenreadkit/core/WordsTest.java)

- The dictionaries translate from English into the selected language. For a book in another language a tap on a word does nothing, and the text is shown without translation.
  The language is the one the book file declares. If it declares none, words with Latin letters are looked up.
- Coverage depends on the bundled entries and the forms the rules can generate. A fallback may return
  a related sense with a different part of speech, and the card leaves sense selection to the reader.
- A word or a selected phrase which is not found is looked up in the online service MyMemory, if the reader has not turned that off;
  without an answer a word is split into parts it is made of. [MyMemorySource](https://github.com/bsamsonov/listen-read-kit/blob/main/docs/api/ui.md#mymemorysource)
- Phrase lookup depends on stored expressions. The translation buttons open Google Translate with the word, phrase or sentence. The ChatGPT button opens ChatGPT with the selected text and its sentence.
  Both use the external app or browser and require a tap. [WordCard.java](https://github.com/bsamsonov/listen-read-kit/blob/main/ui/src/io/github/bsamsonov/listenreadkit/ui/WordCard.java)

