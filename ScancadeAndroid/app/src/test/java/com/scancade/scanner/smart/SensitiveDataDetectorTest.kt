package com.scancade.scanner.smart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitiveDataDetectorTest {

    private fun types(text: String) = SensitiveDataDetector.find(text).map { it.type }

    @Test
    fun findsValidCardNumberOnly() {
        assertEquals(listOf(SensitiveType.CARD), types("Card: 4111 1111 1111 1111"))
        // Fails the Luhn check, so it is not treated as a card.
        assertFalse(SensitiveType.CARD in types("Ref 4111 1111 1111 1112"))
    }

    @Test
    fun findsEmailAndPhone() {
        val found = types("Contact juan.dela.cruz@example.com or 0917 123 4567")
        assertTrue(SensitiveType.EMAIL in found)
        assertTrue(SensitiveType.PHONE in found)
    }

    @Test
    fun findsInternationalPhone() {
        assertEquals(listOf(SensitiveType.PHONE), types("Tel +63 917 123 4567"))
    }

    @Test
    fun findsIdNumbers() {
        assertEquals(listOf(SensitiveType.ID_NUMBER), types("SSN 123-45-6789"))
        assertEquals(listOf(SensitiveType.ID_NUMBER), types("TIN 123-456-789-000"))
    }

    @Test
    fun findsValidIban() {
        assertEquals(listOf(SensitiveType.IBAN), types("IBAN DE89 3704 0044 0532 0130 00"))
    }

    @Test
    fun ignoresAmountsAndDates() {
        assertTrue(types("TOTAL 1,234.50  Date 2026-12-19  Qty 3").isEmpty())
    }

    @Test
    fun respectsRequestedTypes() {
        val onlyEmail = SensitiveDataDetector.find("a@b.co 0917 123 4567", setOf(SensitiveType.EMAIL))
        assertEquals(listOf(SensitiveType.EMAIL), onlyEmail.map { it.type })
    }

    @Test
    fun luhn() {
        assertTrue(SensitiveDataDetector.luhn("4111111111111111"))
        assertTrue(SensitiveDataDetector.luhn("5555555555554444"))
        assertFalse(SensitiveDataDetector.luhn("1234567812345678"))
    }

    @Test
    fun findsACardFollowedByItsExpiryAndCode() {
        val text = "4111 1111 1111 1111 12/28 123"
        val card = SensitiveDataDetector.find(text).first { it.type == SensitiveType.CARD }
        assertTrue(card.value, card.value.startsWith("4111 1111 1111 1111"))
    }

    @Test
    fun findsPhilippineIds() {
        for (id in listOf("SSS 34-1234567-8", "PhilHealth 12-345678901-2", "CRN 0111-1234567-8", "License N01-23-456789", "Passport P1234567A", "EC1234567")) {
            assertEquals(id, listOf(SensitiveType.ID_NUMBER), types(id))
        }
        assertEquals(listOf(SensitiveType.ID_NUMBER), types("P<PHLDELA<CRUZ<<JUAN<<<<<<<<<<<<<<<<<<<<<<<<"))
    }

    @Test
    fun doesNotTakeAnIdForAPhone() {
        for (id in listOf("CRN 0111-1234567-8", "VAT REG TIN 000-111-222-000")) {
            assertEquals(id, listOf(SensitiveType.ID_NUMBER), types(id))
            assertTrue(id, SensitiveDataDetector.find(id, setOf(SensitiveType.PHONE)).isEmpty())
        }
    }

    @Test
    fun findsTwoPhonesSideBySide() {
        val found = SensitiveDataDetector.find("0917 123 4567 0918 765 4321", setOf(SensitiveType.PHONE))
        assertEquals(listOf("0917 123 4567", "0918 765 4321"), found.map { it.value })
    }

    @Test
    fun leavesNoDigitsOfOverlappingFinds() {
        // Part of this looks like a phone number; all of it has to go.
        val text = "Account 0917 1234 5678 9012"
        val hidden = SensitiveDataDetector.find(text).flatMap { it.range }.toSet()
        assertTrue(text.indices.filter { text[it].isDigit() }.all { it in hidden })
    }
}
