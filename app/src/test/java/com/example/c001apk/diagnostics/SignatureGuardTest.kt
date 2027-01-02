package com.example.c001apk.util

import com.example.c001apk.BuildConfig
import com.example.c001apk.util.SignatureGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SignatureGuardTest {
    @Test fun diagnosticsCertificateIsAcceptedOnlyForItsIsolatedApplicationId() {
        val diagnostics = "com.example.c001apk.diagnostics"
        val signer = "d7af5683d2df5e189b4ff81f13e2a8aeb0886cfb324170b8bc6550dfe19be770"
        val official = "9e7692d0d3f996476c81be80841fc638530eeb1285c8ba325b65ca47af190ec8"

        if (BuildConfig.UI_DIAGNOSTICS) {
            assertTrue(SignatureGuard.matchesSigner(diagnostics, signer))
            assertFalse(SignatureGuard.matchesSigner("com.example.c001apk", signer))
            assertFalse(SignatureGuard.matchesSigner(diagnostics, official))
        } else {
            assertFalse(SignatureGuard.matchesSigner(diagnostics, signer))
            assertTrue(SignatureGuard.matchesSigner("com.example.c001apk", official))
        }
        assertFalse(SignatureGuard.matchesSigner("com.example.c001apk.perf", signer))
        assertEquals(64, signer.length)
    }
}
