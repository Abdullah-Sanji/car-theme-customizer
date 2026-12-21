package app.songhome.launcher.quotes

import java.time.LocalDate

/** One saying. [arabic] is set for the Arabic items (then [text] is their English meaning). */
data class Quote(val text: String, val by: String, val arabic: String = "", val sura: Int = 0, val ayah: Int = 0) {
    /** A Quran verse: [arabic] is the Tanzil text, [text] is empty (Arabic only) and [by] is the sura name. */
    val isQuran: Boolean get() = sura > 0
}

/** The built-in quotes of the day: a constant list (no file reads). One is chosen per date, the same all day. */
object Quotes {
    val ALL: List<Quote> = listOf(
        Quote("A journey of a thousand miles begins with a single step.", "Lao Tzu"),
        Quote("Well done is better than well said.", "Benjamin Franklin"),
        Quote("Better late than never.", "Proverb"),
        Quote("Slow and steady wins the race.", "Proverb"),
        Quote("Actions speak louder than words.", "Proverb"),
        Quote("Where there's a will, there's a way.", "Proverb"),
        Quote("Every cloud has a silver lining.", "Proverb"),
        Quote("Patience is a virtue.", "Proverb"),
        Quote("The early bird catches the worm.", "Proverb"),
        Quote("Kind words cost nothing.", "Proverb"),
        Quote("A friend in need is a friend indeed.", "Proverb"),
        Quote("Little by little, one travels far.", "Proverb"),
        Quote("After rain comes sunshine.", "Proverb"),
        Quote("Knowledge is power.", "Proverb"),
        Quote("Good things come to those who wait.", "Proverb"),
        Quote("Home is where the heart is.", "Proverb"),
        Quote("Honesty is the best policy.", "Proverb"),
        Quote("It is never too late to learn.", "Proverb"),
        Quote("Practice makes perfect.", "Proverb"),
        Quote("The best things in life are free.", "Proverb"),
        Quote("Tomorrow is a new day.", "Proverb"),
        Quote("Haste makes waste.", "Proverb"),
        Quote("Two heads are better than one.", "Proverb"),
        Quote("A smooth sea never made a skilled sailor.", "Proverb"),
        Quote("Many hands make light work.", "Proverb"),
        Quote("Look before you leap.", "Proverb"),
        Quote("Laughter is the best medicine.", "Proverb"),
        Quote("Fortune favours the brave.", "Proverb"),
        Quote("Every day is a fresh start.", "Proverb"),
        Quote("Great oaks from little acorns grow.", "Proverb"),
        Quote("Count your blessings.", "Proverb"),
        Quote("Measure twice, cut once.", "Proverb"),
        Quote("Rome wasn't built in a day.", "Proverb"),
        Quote("Still waters run deep.", "Proverb"),
        Quote("One kind word can warm three winter months.", "Japanese proverb"),
        Quote("Fall seven times, stand up eight.", "Japanese proverb"),
        Quote("The best time to plant a tree was twenty years ago. The second best time is now.", "Chinese proverb"),
        Quote("When you drink water, remember the spring.", "Chinese proverb"),
        Quote("Make haste slowly.", "Latin proverb"),
        Quote("A good neighbour is better than a distant relative.", "Proverb"),

        Quote("Patience is the key to relief.", "Arabic proverb", "الصبر مفتاح الفرج"),
        Quote("Whoever strives, succeeds.", "Arabic proverb", "من جد وجد"),
        Quote("In care there is safety; in haste, regret.", "Arabic proverb", "في التأني السلامة وفي العجلة الندامة"),
        Quote("Time is like a sword: if you don't cut it, it cuts you.", "Arabic proverb", "الوقت كالسيف إن لم تقطعه قطعك"),
        Quote("The best words are few and clear.", "Arabic proverb", "خير الكلام ما قل ودل"),
        Quote("Choose the neighbour before the house.", "Arabic proverb", "الجار قبل الدار"),
        Quote("Many a brother was not born of your mother.", "Arabic proverb", "رب أخ لك لم تلده أمك"),
        Quote("An ounce of prevention is worth a pound of cure.", "Arabic proverb", "درهم وقاية خير من قنطار علاج"),
        Quote("Everyone who works hard gets their share.", "Arabic proverb", "لكل مجتهد نصيب"),
        Quote("A true friend shows in hard times.", "Arabic proverb", "الصديق وقت الضيق"),
        Quote("You reap what you sow.", "Arabic proverb", "من زرع حصد"),
        Quote("A sound mind in a sound body.", "Arabic proverb", "العقل السليم في الجسم السليم"),
        Quote("One hand cannot clap.", "Arabic proverb", "اليد الواحدة لا تصفق"),
        Quote("If speech is silver, silence is gold.", "Arabic proverb", "إذا كان الكلام من فضة فالسكوت من ذهب"),
        Quote("Learning when young is like carving in stone.", "Arabic proverb", "العلم في الصغر كالنقش على الحجر"),
        Quote("Every delay holds some good.", "Arabic proverb", "كل تأخيرة فيها خيرة"),
        Quote("No right is lost while someone pursues it.", "Arabic proverb", "ما ضاع حق وراءه مطالب"),
        Quote("Repetition teaches the clever.", "Arabic proverb", "التكرار يعلم الشطار"),
        Quote("Resolve comes in the measure of the resolute.", "Al-Mutanabbi", "على قدر أهل العزم تأتي العزائم"),
        Quote("Not everything a person wishes for is attained.", "Al-Mutanabbi", "ما كل ما يتمنى المرء يدركه"),
    )

    /** The Quran verses (from [QuranVerses]), in display order. */
    val QURAN: List<Quote> = QuranVerses.ALL.map { Quote("", it.suraName, it.text, it.sura, it.ayah) }

    /** Everything the "all" set draws from: the proverbs, then the verses. */
    val EVERYTHING: List<Quote> = ALL + QURAN

    private val ENGLISH = ALL.filter { it.arabic.isEmpty() }
    private val ARABIC = ALL.filter { it.arabic.isNotEmpty() }

    /** The items of [set]: "en" (no Arabic items), "ar" (Arabic proverbs), "quran" (verses); anything else means all. */
    fun pool(set: String): List<Quote> = when (set) {
        "en" -> ENGLISH
        "ar" -> ARABIC
        "quran" -> QURAN
        else -> EVERYTHING
    }

    fun forDate(date: LocalDate, set: String): Quote = pick(pool(set), date)

    /** The deterministic pick of [date] from [list]: the same item all day. */
    fun pick(list: List<Quote>, date: LocalDate): Quote =
        list[Math.floorMod(date.toEpochDay(), list.size.toLong()).toInt()]
}
