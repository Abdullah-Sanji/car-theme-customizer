package app.songhome.launcher.layout

import kotlinx.serialization.Serializable

@Serializable
enum class CallApp { PHONE, WHATSAPP }

/** A favourite person on a CONTACTS card. [photo] is `<8 a-z0-9>.jpg` in `files/people/`, or "" for none. */
@Serializable
data class Contact(
    val name: String,
    val number: String,
    val photo: String = "",
    val app: CallApp = CallApp.PHONE,
) {
    companion object {
        const val MAX = 6
        const val MAX_NAME = 24
        const val MAX_NUMBER = 24
        val PHOTO_NAME = Regex("^[a-z0-9]{8}\\.jpg$")
    }
}
