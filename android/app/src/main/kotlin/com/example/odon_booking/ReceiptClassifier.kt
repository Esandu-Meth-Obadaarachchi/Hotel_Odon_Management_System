package com.example.odon_booking

/**
 * Decides whether a WhatsApp message looks like a picture or a document.
 *
 * PROVISIONAL: WhatsApp does not document its notification text. These rules
 * lean towards false alarms, because a missed payment costs more. Correct them
 * against what the debug screen shows for real messages.
 */
object ReceiptClassifier {
    const val PHOTO = "photo"
    const val DOCUMENT = "document"

    private val photoMarks = listOf("\uD83D\uDCF7", "\uD83D\uDDBC") // camera, framed picture
    private val documentMarks = listOf("\uD83D\uDCC4", "\uD83D\uDCC3", "\uD83D\uDCCE") // pages, paperclip
    private val photoWords = Regex("""^(\d+\s+)?(photos?|images?)$""", RegexOption.IGNORE_CASE)
    private val documentWords = Regex("""^documents?$""", RegexOption.IGNORE_CASE)
    private val fileName = Regex("""\.(pdf|docx?|xlsx?)\b""", RegexOption.IGNORE_CASE)
    private val imageName = Regex("""\.(jpe?g|png|heic)\b""", RegexOption.IGNORE_CASE)

    fun classify(text: String?, mimeType: String?): String? {
        val mime = mimeType.orEmpty().lowercase()
        if (mime.startsWith("image/")) return PHOTO
        if (mime.startsWith("application/")) return DOCUMENT

        val t = text.orEmpty().trim()
        return when {
            photoMarks.any(t::startsWith) || photoWords.matches(t) || imageName.containsMatchIn(t) -> PHOTO
            documentMarks.any(t::startsWith) || documentWords.matches(t) || fileName.containsMatchIn(t) -> DOCUMENT
            else -> null
        }
    }
}
