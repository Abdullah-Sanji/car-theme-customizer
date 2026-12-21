package app.songhome.launcher.photos

import android.content.Context
import app.songhome.launcher.layout.Card
import app.songhome.launcher.settings.Slideshow
import java.io.File
import java.util.Random

/** The files of photo frame cards: `files/frames/<8 a-z0-9>/slide-NN.jpg` (up to [MAX], longest side [MAX_SIDE]). */
object PhotoFrames {
    const val MAX_SIDE = 1280
    const val MAX = 30
    const val DIR = "frames"
    const val TMP_SUFFIX = ".tmpdir"
    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"
    private val random = Random()

    fun root(ctx: Context): File = File(ctx.filesDir, DIR)

    fun dir(ctx: Context, id: String): File = File(root(ctx), id)

    /**
     * Like [dir] but built from the app's data directory path, with no disk call (`Context.getFilesDir` checks the
     * directory every time): for the main thread when a card is created. Same folder as [dir].
     */
    fun dirNoIo(ctx: Context, id: String): File = File(File(File(ctx.applicationInfo.dataDir, "files"), DIR), id)

    fun tmpDir(ctx: Context, id: String): File = File(root(ctx), id + TMP_SUFFIX)

    /** A fresh random id (`^[a-z0-9]{8}$`). */
    fun newId(): String = buildString { repeat(8) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }

    /** The stored slides of frame [id] in order (disk read: off main); empty for an invalid id. */
    fun slides(ctx: Context, id: String): List<File> =
        if (Card.FRAME_NAME.matches(id)) Slideshow.slides(dir(ctx, id)) else emptyList()
}
