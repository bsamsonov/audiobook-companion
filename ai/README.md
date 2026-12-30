# Translations copied in ChatGPT

The reader taps **ChatGPT** on the word card, copies a short translation there and comes back: the translation is on the card. This module
watches the clipboard for that and has the setting that turns it off. It knows Android and the word card of the Listen Read Kit, and
nothing of the app. `app/build.sh test` compiles it with just these, so a wrong import is an error of the build.

Its package is `io.github.bsamsonov.listenreadai`. The two classes below are all an app can use; the rest is not `public`.
Call everything on the main thread. Nothing here sends the text anywhere or writes it to the log.

## `CopiedAnswer`

| Call | What it does |
|---|---|
| `static void attach(WordCard card)` | Connects the card to the clipboard. Call it once for each card, right after `new WordCard(...)`; the card may be not on the screen yet. It takes the card's `setOnAiQuestion`, so do not set another listener. There is nothing to detach: it goes with the card |

When the clipboard is looked at. All of this must be true at the moment the window of the card gets the focus:

- the reader has tapped ChatGPT on this card, and ChatGPT or a browser has opened;
- the card has not been closed or opened with another word since;
- the card has not taken an answer since: one tap, one translation;
- the setting was on at the tap and is on now.

First only the description of the clip is read: it must be text, copied after the tap and not marked as sensitive. Only then the text
itself is read, once for each copied text.

What is taken: one line of up to 80 characters with a letter in it, which is not an address, the word itself or its sentence.
Anything else is ignored without a message. Android does not tell which app the text comes from.

What the card does with it: the text becomes the reader's own translation, first and chosen. If the word has an own translation already,
the field opens with the new text, and the earlier one stays until the reader taps Done or changes the text. See `AiQuestion` in the kit.

## `AiSettings`

The row "Translation copied in ChatGPT" for the Translation section of the kit's settings screen. Implements `TranslationSettings`,
whose methods the settings screen of the kit calls itself.

| Call | What it does |
|---|---|
| `AiSettings(TranslationSettings others)` | `others` are the controls the app already has in that section, shown above the row; `null` if there are none. Make a new one for each settings screen |
| `View create(Activity, SharedPreferences, RowFactory)` | The controls of `others` and the row. Called once, before `refresh` |
| `void refresh(String lang)` | Refreshes `others` and shows the present value |

The value is the boolean `chatgpt_copy_to_card` in the preferences `WordCard.PREFS`, `true` if it has never been set.

## Example

```java
// The activity with the card
card = new WordCard(this, this::cardClosed, CONFIG, source);
CopiedAnswer.attach(card);

// The settings activity
@Override protected TranslationSettings translationSettings() { return new AiSettings(null); }
```

## What the app has to tell its readers

In its privacy text: that after a tap on ChatGPT the app looks at the clipboard when the reader comes back to the same card, that the text
goes nowhere else, and that Settings, "Translation copied in ChatGPT", turns this off.

Tests: `ai/test` for the choice of the text, `CopiedAnswerTest`, `AiSettingsTest` and `AiAnswerTest` in `app/test-screen` for the rest.
