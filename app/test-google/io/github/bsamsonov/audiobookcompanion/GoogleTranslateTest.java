package io.github.bsamsonov.audiobookcompanion;

import io.github.bsamsonov.listenreadkit.core.WordDict;

import java.util.List;

import static io.github.bsamsonov.listenreadkit.core.Assertions.eq;

public final class GoogleTranslateTest {
    private static final String FANCY =
            "[[[\"\\u0438\\u0437\\u044b\\u0441\\u043a\\u0430\\u043d\\u043d\\u044b\\u0439\",\"fancy\",null,null,10]],"
            + "[[\"noun\",[\"\u0432\u043e\u043e\u0431\u0440\u0430\u0436\u0435\u043d\u0438\u0435\",\"\u0444\u0430\u043d\u0442\u0430\u0437\u0438\u044f\",\"\u043f\u0440\u0438\u0445\u043e\u0442\u044c\",\"\u043a\u0430\u043f\u0440\u0438\u0437\",\"\u0432\u043a\u0443\u0441\",\"\u043f\u0440\u0438\u0447\u0443\u0434\u0430\",\"\u043b\u044e\u0431\u0438\u0442\u0435\u043b\u0438\",\"\u043f\u0440\u0438\u0441\u0442\u0440\u0430\u0441\u0442\u0438\u0435\",\"\u0441\u043a\u043b\u043e\u043d\u043d\u043e\u0441\u0442\u044c\",\"\u044d\u043d\u0442\u0443\u0437\u0438\u0430\u0441\u0442\u044b\",\"\u043c\u044b\u0441\u043b\u0435\u043d\u043d\u044b\u0439 \u043e\u0431\u0440\u0430\u0437\",\"\u043a\u043e\u043d\u0435\u043a\",\"\u0431\u043e\u043b\u0435\u043b\u044c\u0449\u0438\u043a\u0438\"],"
            + "[[\"\u0432\u043e\u043e\u0431\u0440\u0430\u0436\u0435\u043d\u0438\u0435\",[\"imagination\",\"fancy\",\"fantasy\",\"phantasy\",\"idea\",\"make-believe\"],null,0.14633234],"
            + "[\"\u0444\u0430\u043d\u0442\u0430\u0437\u0438\u044f\",[\"fantasy\",\"imagination\",\"fancy\",\"phantasy\",\"fantasia\",\"idea\"],null,0.031646587],"
            + "[\"\u043f\u0440\u0438\u0445\u043e\u0442\u044c\",[\"whim\",\"fad\",\"whimsy\",\"fancy\",\"whimsey\",\"megrim\"],null,0.0020873186],"
            + "[\"\u043a\u0430\u043f\u0440\u0438\u0437\",[\"caprice\",\"whim\",\"freak\",\"fancy\",\"whimsy\",\"vagary\"],null,0.0013267804],"
            + "[\"\u0432\u043a\u0443\u0441\",[\"taste\",\"flavor\",\"liking\",\"palate\",\"style\",\"fancy\"],null,0.0011172611],"
            + "[\"\u043f\u0440\u0438\u0447\u0443\u0434\u0430\",[\"fad\",\"whim\",\"quirk\",\"freak\",\"crotchet\",\"fancy\"],null,0.0010332976],"
            + "[\"\u043b\u044e\u0431\u0438\u0442\u0435\u043b\u0438\",[\"fancy\"],null,5.445096E-4],"
            + "[\"\u043f\u0440\u0438\u0441\u0442\u0440\u0430\u0441\u0442\u0438\u0435\",[\"partiality\",\"predilection\",\"bias\",\"taste\",\"propensity\",\"fancy\"],null,1.6349142E-4],"
            + "[\"\u0441\u043a\u043b\u043e\u043d\u043d\u043e\u0441\u0442\u044c\",[\"tendency\",\"propensity\",\"inclination\",\"penchant\",\"addiction\",\"fancy\"],null,1.6349142E-4],"
            + "[\"\u044d\u043d\u0442\u0443\u0437\u0438\u0430\u0441\u0442\u044b\",[\"fancy\"],null,1.6349142E-4],"
            + "[\"\u043c\u044b\u0441\u043b\u0435\u043d\u043d\u044b\u0439 \u043e\u0431\u0440\u0430\u0437\",[\"picture\",\"fancy\"],null,5.4762768E-5],"
            + "[\"\u043a\u043e\u043d\u0435\u043a\",[\"skate\",\"fad\",\"ridge\",\"pipit\",\"hobby\",\"fancy\"],null,5.4762768E-5],"
            + "[\"\u0431\u043e\u043b\u0435\u043b\u044c\u0449\u0438\u043a\u0438\",[\"fancy\"],null,5.4762768E-5]],\"fancy\",1],"
            + "[\"adjective\",[\"\u043f\u0440\u0438\u0447\u0443\u0434\u043b\u0438\u0432\u044b\u0439\",\"\u043c\u043e\u0434\u043d\u044b\u0439\",\"\u043c\u0430\u0441\u043a\u0430\u0440\u0430\u0434\u043d\u044b\u0439\",\"\u0444\u0430\u043d\u0442\u0430\u0441\u0442\u0438\u0447\u0435\u0441\u043a\u0438\u0439\",\"\u043e\u0440\u043d\u0430\u043c\u0435\u043d\u0442\u0430\u043b\u044c\u043d\u044b\u0439\",\"\u0440\u0430\u0437\u0443\u043a\u0440\u0430\u0448\u0435\u043d\u043d\u044b\u0439\",\"\u043c\u043d\u043e\u0433\u043e\u0446\u0432\u0435\u0442\u043d\u044b\u0439\",\"\u043f\u0440\u0438\u0445\u043e\u0442\u043b\u0438\u0432\u044b\u0439\",\"\u0432\u044b\u0441\u0448\u0435\u0433\u043e \u043a\u0430\u0447\u0435\u0441\u0442\u0432\u0430\",\"\u0444\u0430\u0441\u043e\u043d\u043d\u044b\u0439\",\"\u0440\u0430\u0441\u0448\u0438\u0442\u044b\u0439\"],"
            + "[[\"\u043f\u0440\u0438\u0447\u0443\u0434\u043b\u0438\u0432\u044b\u0439\",[\"bizarre\",\"quaint\",\"fancy\",\"whimsical\",\"fanciful\",\"freakish\"],null,0.04063502],"
            + "[\"\u043c\u043e\u0434\u043d\u044b\u0439\",[\"fashionable\",\"trendy\",\"stylish\",\"fancy\",\"hip\",\"modish\"],null,0.020115795],"
            + "[\"\u043c\u0430\u0441\u043a\u0430\u0440\u0430\u0434\u043d\u044b\u0439\",[\"fancy\",\"costume\"],null,0.002292471],"
            + "[\"\u0444\u0430\u043d\u0442\u0430\u0441\u0442\u0438\u0447\u0435\u0441\u043a\u0438\u0439\",[\"fantastic\",\"fantastical\",\"fancy\",\"fanciful\",\"visionary\",\"mythical\"],null,0.0014345917],"
            + "[\"\u043e\u0440\u043d\u0430\u043c\u0435\u043d\u0442\u0430\u043b\u044c\u043d\u044b\u0439\",[\"ornamental\",\"fancy\"],null,2.737966E-4],"
            + "[\"\u0440\u0430\u0437\u0443\u043a\u0440\u0430\u0448\u0435\u043d\u043d\u044b\u0439\",[\"painted\",\"fancy\",\"frilly\"],null,2.1659095E-4],"
            + "[\"\u043c\u043d\u043e\u0433\u043e\u0446\u0432\u0435\u0442\u043d\u044b\u0439\",[\"multicolor\",\"multicolored\",\"multicolour\",\"polychrome\",\"polychromatic\",\"fancy\"],null,2.1659095E-4],"
            + "[\"\u043f\u0440\u0438\u0445\u043e\u0442\u043b\u0438\u0432\u044b\u0439\",[\"capricious\",\"whimsical\",\"fanciful\",\"fancy\",\"whimsy\",\"arabesque\"],null,1.9114085E-4],"
            + "[\"\u0432\u044b\u0441\u0448\u0435\u0433\u043e \u043a\u0430\u0447\u0435\u0441\u0442\u0432\u0430\",[\"premium\",\"superior\",\"extra\",\"fancy\",\"orient\"],null,1.6349142E-4],"
            + "[\"\u0444\u0430\u0441\u043e\u043d\u043d\u044b\u0439\",[\"fancy\",\"profiled\",\"shape\"],null,1.0890877E-4],"
            + "[\"\u0440\u0430\u0441\u0448\u0438\u0442\u044b\u0439\",[\"fancy\"],null,5.4762768E-5]],\"fancy\",3],"
            + "[\"verb\",[\"\u0432\u043e\u043e\u0431\u0440\u0430\u0437\u0438\u0442\u044c\",\"\u0432\u043e\u043e\u0431\u0440\u0430\u0436\u0430\u0442\u044c\",\"\u043f\u043e\u043b\u0430\u0433\u0430\u0442\u044c\",\"\u043f\u0440\u0435\u0434\u0441\u0442\u0430\u0432\u043b\u044f\u0442\u044c \u0441\u0435\u0431\u0435\",\"\u043d\u0440\u0430\u0432\u0438\u0442\u044c\u0441\u044f\",\"\u043f\u0440\u0435\u0434\u043f\u043e\u043b\u0430\u0433\u0430\u0442\u044c\",\"\u043b\u044e\u0431\u0438\u0442\u044c\",\"\u0431\u044b\u0442\u044c \u043e \u0441\u0435\u0431\u0435 \u0432\u044b\u0441\u043e\u043a\u043e\u0433\u043e \u043c\u043d\u0435\u043d\u0438\u044f\"],"
            + "[[\"\u0432\u043e\u043e\u0431\u0440\u0430\u0437\u0438\u0442\u044c\",[\"imagine\",\"fancy\",\"see\"],null,0.0015034392],"
            + "[\"\u0432\u043e\u043e\u0431\u0440\u0430\u0436\u0430\u0442\u044c\",[\"imagine\",\"fancy\",\"envision\",\"dream\",\"represent\",\"depicture\"],null,0.0010015065],"
            + "[\"\u043f\u043e\u043b\u0430\u0433\u0430\u0442\u044c\",[\"believe\",\"think\",\"suppose\",\"guess\",\"consider\",\"fancy\"],null,7.101744E-4],"
            + "[\"\u043f\u0440\u0435\u0434\u0441\u0442\u0430\u0432\u043b\u044f\u0442\u044c \u0441\u0435\u0431\u0435\",[\"imagine\",\"fancy\",\"envision\",\"think\",\"conceive\",\"picture\"],null,5.980268E-4],"
            + "[\"\u043d\u0440\u0430\u0432\u0438\u0442\u044c\u0441\u044f\",[\"like\",\"please\",\"appeal\",\"fancy\",\"fetch\",\"take\"],null,1.9114085E-4],"
            + "[\"\u043f\u0440\u0435\u0434\u043f\u043e\u043b\u0430\u0433\u0430\u0442\u044c\",[\"assume\",\"guess\",\"suppose\",\"expect\",\"suspect\",\"fancy\"],null,1.6349142E-4],"
            + "[\"\u043b\u044e\u0431\u0438\u0442\u044c\",[\"love\",\"like\",\"be fond of\",\"care for\",\"fancy\",\"affect\"],null,5.4762768E-5],"
            + "[\"\u0431\u044b\u0442\u044c \u043e \u0441\u0435\u0431\u0435 \u0432\u044b\u0441\u043e\u043a\u043e\u0433\u043e \u043c\u043d\u0435\u043d\u0438\u044f\",[\"fancy\"],null,2.7109536E-5]],\"fancy\",2]],"
            + "\"en\",null,null,null,null,[]]";

    private static final String WAYLAID =
            "[[[\"\u043f\u043e\u0434\u0441\u0442\u0435\u0440\u0435\u0433\u0430\u044e\u0449\u0438\u0439\",\"waylaid\",null,null,3,null,null,[[]],[[[\"8e6adaf1f9ae06bcb9663531e5521abb\",\"en_ru_2023q1.md\"]]]]],"
            + "[[\"verb\",[\"\u043f\u043e\u0434\u0441\u0442\u0435\u0440\u0435\u0433\u0430\u0442\u044c\",\"\u0443\u0441\u0442\u0440\u0430\u0438\u0432\u0430\u0442\u044c \u0437\u0430\u0441\u0430\u0434\u0443\",\"\u043f\u0435\u0440\u0435\u0445\u0432\u0430\u0442\u0438\u0442\u044c \u043d\u0430 \u043f\u0443\u0442\u0438\",\"\u043f\u0435\u0440\u0435\u0445\u0432\u0430\u0442\u0438\u0442\u044c \u043f\u043e \u043f\u0443\u0442\u0438\"],"
            + "[[\"\u043f\u043e\u0434\u0441\u0442\u0435\u0440\u0435\u0433\u0430\u0442\u044c\",[\"waylay\"],null,0.0691225],"
            + "[\"\u0443\u0441\u0442\u0440\u0430\u0438\u0432\u0430\u0442\u044c \u0437\u0430\u0441\u0430\u0434\u0443\",[\"ambush\",\"lay an ambush\",\"make an ambush\",\"waylay\"],null,0.0066334847],"
            + "[\"\u043f\u0435\u0440\u0435\u0445\u0432\u0430\u0442\u0438\u0442\u044c \u043d\u0430 \u043f\u0443\u0442\u0438\",[\"waylay\"],null,0.0066334847],"
            + "[\"\u043f\u0435\u0440\u0435\u0445\u0432\u0430\u0442\u0438\u0442\u044c \u043f\u043e \u043f\u0443\u0442\u0438\",[\"waylay\"],null,0.0066334847]],\"waylay\",2]],"
            + "\"en\",null,null,null,null,[]]";

    private static final String GASOGENE =
            "[[[\"\u0433\u0430\u0437\u043e\u0433\u0435\u043d\",\"gasogene\",null,null,3,null,null,[[]],[[[\"8e6adaf1f9ae06bcb9663531e5521abb\",\"en_ru_2023q1.md\"]]]]],"
            + "null,\"en\",null,null,null,null,[]]";

    private static final String UNKNOWN =
            "[[[\"zqxjkvp\",\"zqxjkvp\",null,null,3,null,null,[[]],[[[\"8e6adaf1f9ae06bcb9663531e5521abb\",\"en_ru_2023q1.md\"]]]]],"
            + "null,\"en\",null,null,null,null,[]]";

    // Live responses (December 2026): a plain phrase, and one Google also has as a dictionary entry.
    private static final String TOOK_HIS_LEAVE =
            "[[[\"\u0443\u0448\u0435\u043b\",\"took his leave\",null,null,3,null,null,[[]],"
            + "[[[\"8e6adaf1f9ae06bcb9663531e5521abb\",\"en_ru_2023q1.md\"]]]]],null,\"en\",null,null,null,null,[]]";
    private static final String AT_ALL_EVENTS =
            "[[[\"\u043d\u0430 \u0432\u0441\u0435\u0445 \u043c\u0435\u0440\u043e\u043f\u0440\u0438\u044f\u0442\u0438\u044f\u0445\",\"at all events\",null,null,3]],"
            + "[[\"conjunction\",[\"\u0432\u043e \u0432\u0441\u044f\u043a\u043e\u043c \u0441\u043b\u0443\u0447\u0430\u0435\"],"
            + "[[\"\u0432\u043e \u0432\u0441\u044f\u043a\u043e\u043c \u0441\u043b\u0443\u0447\u0430\u0435\",[\"at all events\"],null,0.20636167]],\"at all events\",7]],"
            + "\"en\",null,null,null,null,[]]";

    public static void main(String[] args) {
        eq("A. B.", GoogleTranslate.translation("[[[\"A. \",\"a. \"],[\"B.\",\"b.\"]],null,\"en\"]", "x. y."));
        eq(null, GoogleTranslate.translation("[[[\"same\",\"same\"]]]", "Same"));
        eq(null, GoogleTranslate.translation("[]", "a"));
        eq(null, GoogleTranslate.translation("<html>", "a"));
        eq(null, GoogleTranslate.translation(null, "a"));

        testUrl();
        testFancy();
        testWaylaid();
        testGasogene();
        testPhrase();
        testUnknownWord();
        testMultipleChunksAndEscapes();
        testDifferentBaseFormsAndPosNormalization();
        testMalformedAndEdgeCases();
        System.out.println("GoogleTranslateTest: OK");
    }

    private static void testUrl() {
        eq("https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=ru&dt=t&dt=bd&q=waylaid",
                GoogleTranslate.url("waylaid"));
        eq("https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=ru&dt=t&dt=bd&q=caf%C3%A9",
                GoogleTranslate.url("caf\u00e9"));
        eq("https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=ru&dt=t&dt=bd&q=don%27t",
                GoogleTranslate.url("don't"));
        eq("https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=ru&dt=t&dt=bd&q=give%20up",
                GoogleTranslate.url("give up"));
        eq("https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=ru&dt=t&dt=bd&q=Took%20his%20%20Leave",
                GoogleTranslate.url("Took his  Leave"));
        eq("https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=uk&dt=t&dt=bd&q=give%20up",
                GoogleTranslate.url("give up", "uk"));
        eq("https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=de&dt=t&dt=bd&q=caf%C3%A9",
                GoogleTranslate.url("café", "de"));
        eq(GoogleTranslate.url("give up"), GoogleTranslate.url("give up", "ru"));
    }

    private static void testFancy() {
        WordDict.Entry entry = GoogleTranslate.parse(FANCY, "fancy");
        eq("fancy", entry.headword);
        eq(List.of("noun", "adjective", "verb"), entry.senses.stream().map(s -> s.pos).toList());
        eq(List.of("", "", ""), entry.senses.stream().map(s -> s.gloss).toList());
        eq(List.of(
                "\u0432\u043e\u043e\u0431\u0440\u0430\u0436\u0435\u043d\u0438\u0435, \u0444\u0430\u043d\u0442\u0430\u0437\u0438\u044f, \u043f\u0440\u0438\u0445\u043e\u0442\u044c, \u043a\u0430\u043f\u0440\u0438\u0437",
                "\u043f\u0440\u0438\u0447\u0443\u0434\u043b\u0438\u0432\u044b\u0439, \u043c\u043e\u0434\u043d\u044b\u0439, \u043c\u0430\u0441\u043a\u0430\u0440\u0430\u0434\u043d\u044b\u0439, \u0444\u0430\u043d\u0442\u0430\u0441\u0442\u0438\u0447\u0435\u0441\u043a\u0438\u0439",
                "\u0432\u043e\u043e\u0431\u0440\u0430\u0437\u0438\u0442\u044c, \u0432\u043e\u043e\u0431\u0440\u0430\u0436\u0430\u0442\u044c, \u043f\u043e\u043b\u0430\u0433\u0430\u0442\u044c, \u043f\u0440\u0435\u0434\u0441\u0442\u0430\u0432\u043b\u044f\u0442\u044c \u0441\u0435\u0431\u0435"),
                entry.senses.stream().map(s -> s.translations).toList());
    }

    private static void testWaylaid() {
        WordDict.Entry entry = GoogleTranslate.parse(WAYLAID, "waylaid");
        eq("waylay", entry.headword);
        eq(1, entry.senses.size());
        eq("verb", entry.senses.get(0).pos);
        eq("", entry.senses.get(0).gloss);
        eq("\u043f\u043e\u0434\u0441\u0442\u0435\u0440\u0435\u0433\u0430\u0442\u044c, \u0443\u0441\u0442\u0440\u0430\u0438\u0432\u0430\u0442\u044c \u0437\u0430\u0441\u0430\u0434\u0443, \u043f\u0435\u0440\u0435\u0445\u0432\u0430\u0442\u0438\u0442\u044c \u043d\u0430 \u043f\u0443\u0442\u0438, \u043f\u0435\u0440\u0435\u0445\u0432\u0430\u0442\u0438\u0442\u044c \u043f\u043e \u043f\u0443\u0442\u0438",
                entry.senses.get(0).translations);
    }

    private static void testGasogene() {
        WordDict.Entry entry = GoogleTranslate.parse(GASOGENE, "gasogene");
        eq("gasogene", entry.headword);
        eq(1, entry.senses.size());
        eq("", entry.senses.get(0).pos);
        eq("", entry.senses.get(0).gloss);
        eq("\u0433\u0430\u0437\u043e\u0433\u0435\u043d", entry.senses.get(0).translations);
    }

    private static void testUnknownWord() {
        eq(null, GoogleTranslate.parse(UNKNOWN, "zqxjkvp"));
        eq(null, GoogleTranslate.parse(UNKNOWN, "ZQXJKVP"));
    }

    private static void testPhrase() {
        WordDict.Entry entry = GoogleTranslate.parse(TOOK_HIS_LEAVE, "  took his leave  ");
        eq("took his leave", entry.headword);
        eq(1, entry.senses.size());
        eq("", entry.senses.get(0).pos);
        eq("", entry.senses.get(0).gloss);
        eq("\u0443\u0448\u0435\u043b", entry.senses.get(0).translations);

        entry = GoogleTranslate.parse(AT_ALL_EVENTS, "at all events");
        eq("at all events", entry.headword);
        eq(1, entry.senses.size());
        eq("\u0432\u043e \u0432\u0441\u044f\u043a\u043e\u043c \u0441\u043b\u0443\u0447\u0430\u0435", entry.senses.get(0).translations);

        String withDictionary = "[[[\"\u043f\u043e\u043f\u0440\u043e\u0449\u0430\u043b\u0441\u044f\",\"Took his Leave\"]],"
                + "[[\"verb\",[\"\u043f\u043e\u043f\u0440\u043e\u0449\u0430\u0442\u044c\u0441\u044f\"],[],\"take one's leave\",2]]]";
        entry = GoogleTranslate.parse(withDictionary, "  Took his Leave  ");
        eq("Took his Leave", entry.headword);
        eq(1, entry.senses.size());
        eq("verb", entry.senses.get(0).pos);
        eq("\u043f\u043e\u043f\u0440\u043e\u0449\u0430\u0442\u044c\u0441\u044f", entry.senses.get(0).translations);

        eq(null, GoogleTranslate.parse("[[[\"at all events\",\"at all events\"]],null,\"en\"]", "  At all events  "));
        eq(null, GoogleTranslate.parse("[[[\"\",\"at all events\"]],null,\"en\"]", "at all events"));
    }

    private static void testMultipleChunksAndEscapes() {
        String escaped = "[[[\"\\u043f\\u0440\\u0438\\u0432\\u0435\\u0442, \",\"hello\"],"
                + "[\"\\\"\\u043c\\u0438\\u0440\\\"\\/\\\\\\t\",\"world\"]],"
                + "null,true,false,{\"meta\":[1,-2.5e+3]}]";
        WordDict.Entry entry = GoogleTranslate.parse(escaped, "greeting");
        eq("greeting", entry.headword);
        eq(1, entry.senses.size());
        eq("", entry.senses.get(0).pos);
        eq("\u043f\u0440\u0438\u0432\u0435\u0442, \"\u043c\u0438\u0440\"/\\", entry.senses.get(0).translations);
    }

    private static void testDifferentBaseFormsAndPosNormalization() {
        String mixed = "[[[\"\u043f\u0438\u043b\u0430\",\"saw\"]],"
                + "[[\"noun\",[\"\u043f\u0438\u043b\u0430\"],[],\"saw\",1],"
                + "[\"auxiliary verb\",[\"\u0432\u0438\u0434\u0435\u0442\u044c\"],[],\"see\",2]]]";
        WordDict.Entry entry = GoogleTranslate.parse(mixed, "saw");
        eq("saw", entry.headword);
        eq(List.of("noun", "auxiliary_verb"), entry.senses.stream().map(s -> s.pos).toList());
        eq(List.of("\u043f\u0438\u043b\u0430", "\u0432\u0438\u0434\u0435\u0442\u044c"),
                entry.senses.stream().map(s -> s.translations).toList());
    }

    private static void testMalformedAndEdgeCases() {
        eq(null, GoogleTranslate.parse(null, "word"));
        eq(null, GoogleTranslate.parse(GASOGENE, null));
        eq(null, GoogleTranslate.parse(GASOGENE, "  "));
        for (String bad : List.of(
                "",
                "   ",
                "[]",
                "[null]",
                "[[]]",
                "[[[]]]",
                "{}",
                "\"string\"",
                "<html>429 Too Many Requests</html>",
                "[[[\"\\u0433\\u0430\\u0437",
                "[[[\"\\u043z\"]]]",
                "[[[\"\\x\"]]]",
                "[[[\"a\"]]] trailing",
                "[[[123, \"word\"]]]",
                "[".repeat(100) + "]".repeat(100))) {
            eq(null, GoogleTranslate.parse(bad, "word"));
        }
    }
}
