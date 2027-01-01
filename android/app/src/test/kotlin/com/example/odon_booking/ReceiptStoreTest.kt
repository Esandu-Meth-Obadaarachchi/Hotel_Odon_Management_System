package com.example.odon_booking

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ReceiptStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private fun store() = ReceiptStore(File(folder.root, "receipts.json"), null)

    @Test fun paymentFromAnotherPhoneRingsOnceUntilSilenced() {
        val store = store()
        assertTrue(store.addFromServer("a", "Guest", "photo", 1))
        assertTrue(store.shouldRing())
        store.silence()
        assertFalse(store.addFromServer("a", "Guest", "photo", 1))
        assertFalse(store.shouldRing())
        assertEquals(1, store.pendingCount())
        assertTrue(store.addFromServer("b", "Guest", "photo", 2))
        assertTrue(store.shouldRing())
    }

    @Test fun clearedElsewhereStopsRingingAndDoesNotComeBack() {
        val store = store()
        store.addFromServer("a", "Guest", "photo", 1)
        assertTrue(store.clearedOnServer("a"))
        assertFalse(store.shouldRing())
        assertFalse(store().addFromServer("a", "Guest", "photo", 1))
        assertEquals(0, store.itemsToSync().length()) // nothing to tell the server
    }

    @Test fun clearMessageArrivingFirstIsRemembered() {
        assertFalse(store().clearedOnServer("a"))
        assertFalse(store().addFromServer("a", "Guest", "photo", 1)) // after a restart too
    }

    @Test fun theFindingPhoneDoesNotAddItsOwnPaymentAgain() {
        val store = store()
        store.add("key", "Guest", "photo", 1)
        val id = store.latestPending()!!.getString("id")
        assertFalse(store.addFromServer(id, "Guest", "photo", 1))
        assertEquals(1, store.pendingCount())
    }
}
