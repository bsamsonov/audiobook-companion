# Translations copied in ChatGPT

`io.github.bsamsonov.listenreadai` uses Android and the Listen Read Kit. All its public calls are on the main thread.

- `CopiedAnswer.attach(WordCard card)` installs the card's AI question listener. Call it once after constructing the card,
  before the reader can tap ChatGPT. It returns void, and works before or after the view is attached. It consults the clipboard
  only on window focus after a successful tap on ChatGPT, with the setting enabled both at the tap and at focus. A newer,
  non-sensitive text clip can supply a short one-line answer. The card accepts it during the original opening, once the dictionary
  has answered and while the translation is idle. A first translation is saved on the card. If the word already has an own
  translation, the field opens with the answer for Done or Cancel.
- `AiSettings` implements the kit's `TranslationSettings`. It adds the clipboard setting to the host's Translation section.
  `new AiSettings(TranslationSettings others)` takes the preceding controls, or null. Create one instance per settings activity.
- `AiSettings.create(Activity activity, SharedPreferences settings, RowFactory rows)` is called once by the settings screen.
  Pass the preferences for `WordCard.PREFS` and the host's row factory. It returns a view containing the preceding controls,
  if any, and the clipboard setting.
- `AiSettings.refresh(String lang)` returns void. The settings screen calls it after creation, on resume and when the
  dictionary language changes. It refreshes the preceding controls and the displayed setting. Neither settings method reads the clipboard.

The boolean preference is `chatgpt_copy_to_card` in `WordCard.PREFS`. It defaults to true.

Tell readers in your privacy text that after they tap ChatGPT and return, the app may check the clipboard for a short translation.
The module uses the text locally on the original card. Android does not identify the source app of the copied text. Tell readers
where to disable clipboard access in Settings, under “Translation copied in ChatGPT”.

```java
// In the activity that creates the card.
CopiedAnswer.attach(card);

// In the kit settings activity.
@Override protected TranslationSettings translationSettings() {
    return new AiSettings(existingTranslationControls);
}
```

Tests are in `ai/test` and `app/test-screen`.
