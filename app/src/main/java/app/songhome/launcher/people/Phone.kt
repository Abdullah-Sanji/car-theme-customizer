package app.songhome.launcher.people

/** Phone number helpers for the favourite-people card. Pure string work, safe anywhere. */
object Phone {
    private const val MIN_DIGITS = 8
    private const val MAX_DIGITS = 15 // E.164

    /** What to hand to the dialer: a leading `+`, digits, `*` and `#`; everything else is dropped. */
    fun dialable(raw: String): String {
        val t = app.songhome.launcher.util.Lang.asciiDigits(raw).trim()
        val sb = StringBuilder()
        for ((i, ch) in t.withIndex()) {
            when {
                ch in '0'..'9' || ch == '*' || ch == '#' -> sb.append(ch)
                ch == '+' && i == 0 -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun digitCount(raw: String): Int = app.songhome.launcher.util.Lang.asciiDigits(raw).count { it in '0'..'9' }

    /**
     * The digits wa.me wants (country code first, no plus), or null when the number cannot be used. `+` and `00`
     * prefixes are stripped; a Jordanian local number (07 and eight more digits) gets 962. Any other number
     * without a country code is refused rather than guessed.
     */
    fun whatsappDigits(raw: String): String? {
        val t = app.songhome.launcher.util.Lang.asciiDigits(raw).trim()
        val digits = t.filter { it in '0'..'9' }
        val full = when {
            t.startsWith("+") -> digits
            digits.startsWith("00") -> digits.drop(2)
            digits.length == 10 && digits.startsWith("07") -> "962" + digits.drop(1)
            else -> return null
        }
        if (full.startsWith("0") || full.length < MIN_DIGITS || full.length > MAX_DIGITS) return null
        return full
    }
}
