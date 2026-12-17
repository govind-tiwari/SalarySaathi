package com.example.auth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleAuthHelperTest {
  @Test
  fun `detects credential lookup failures for status 16 and 10`() {
    assertTrue(GoogleAuthHelper.isCredentialLookupFailure("[16] Cannot find a matching credential."))
    assertTrue(GoogleAuthHelper.isCredentialLookupFailure("16: Caller has not been verified"))
    assertTrue(GoogleAuthHelper.isCredentialLookupFailure("[10] Developer console is not set up correctly."))
    assertTrue(GoogleAuthHelper.isCredentialLookupFailure("Account reauth failed"))
  }

  @Test
  fun `does not treat normal user cancel or unrelated numbers as lookup failure`() {
    assertFalse(GoogleAuthHelper.isCredentialLookupFailure(null))
    assertFalse(GoogleAuthHelper.isCredentialLookupFailure(""))
    assertFalse(GoogleAuthHelper.isCredentialLookupFailure("User cancelled the selector"))
    assertFalse(GoogleAuthHelper.isCredentialLookupFailure("Cancelled in 2016 flow"))
  }
}
