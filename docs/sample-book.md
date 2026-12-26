# The sample book

`app/demo/` holds the beginning of *A Scandal in Bohemia* by Arthur Conan Doyle (1859–1930), first published in 1891.

| File | Source |
|---|---|
| `A Scandal in Bohemia.mp3` | [The Adventures of Sherlock Holmes (Version 2)](https://archive.org/details/adventures_sherlock_holmes_rg_librivox), a LibriVox recording by Ruth Golding, 2010, public domain. Section 1 from 22.4 s to 304.9 s, louder by 5 dB, 64 kbit/s. |
| `A Scandal in Bohemia.epub` | The first three paragraphs of the story, public domain. A new EPUB with nothing but this text and a closing note. The text was checked against [this edition](https://www.gutenberg.org/ebooks/1661). |
| `readalong.map.tsv` | Made by the app itself on an Android 16 emulator, with the [LibriHeavy model](https://huggingface.co/csukuangfj/sherpa-onnx-zipformer-en-libriheavy-20230830-large-punct-case) it downloads: 618 of the 643 words of the text have a time; the closing note is not read aloud. |

The three files belong together. After a change of the audio or the text, make the map again: put the audio and the text into a folder of their own,
open it in the app, play it until the whole recording is recognized, and take `readalong.map.tsv` from the folder.
