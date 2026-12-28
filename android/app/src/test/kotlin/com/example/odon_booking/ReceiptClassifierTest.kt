package com.example.odon_booking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReceiptClassifierTest {
    private fun of(text: String?, mime: String? = null) = ReceiptClassifier.classify(text, mime)

    @Test fun photos() {
        assertEquals("photo", of("\uD83D\uDCF7 Photo"))
        assertEquals("photo", of("\uD83D\uDCF7 advance paid"))
        assertEquals("photo", of("2 photos"))
        assertEquals("photo", of("anything", "image/jpeg"))
    }

    @Test fun documents() {
        assertEquals("document", of("\uD83D\uDCC4 slip.pdf (1 page)"))
        assertEquals("document", of("Receipt.PDF"))
        assertEquals("document", of(null, "application/pdf"))
    }

    @Test fun ordinaryChatIsIgnored() {
        assertNull(of("Can you send photos of the room?"))
        assertNull(of("I will pay tomorrow"))
        assertNull(of("\uD83C\uDFA4 Voice message (0:12)", "audio/ogg"))
        assertNull(of(null))
    }
}
