package com.saiteja.reporttashvika.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AuthLogicTest {

    @Test
    fun employeeIdNormalizesCaseAndSpace() {
        assertEquals("EMP-101", AuthLogic.normalizeEmployeeId(" emp-101 "))
        assertNull(AuthLogic.employeeIdError("emp-101"))
        assertNotNull(AuthLogic.employeeIdError("ab"))
        assertNotNull(AuthLogic.employeeIdError("emp 101"))
    }

    @Test
    fun mobileKeepsTenDigits() {
        assertEquals("9876543210", AuthLogic.normalizeMobile("+91 98765 43210"))
        assertNull(AuthLogic.mobileError("9876543210"))
        assertNotNull(AuthLogic.mobileError("12345"))
    }

    @Test
    fun signupNeedsMatchingStrongKey() {
        assertNull(
            AuthLogic.signupError("Asha Rao", "EMP101", "9876543210", "Executive", "secret123", "secret123"),
        )
        assertNotNull(
            AuthLogic.signupError("Asha Rao", "EMP101", "9876543210", "Executive", "short", "short"),
        )
        assertNotNull(
            AuthLogic.signupError("Asha Rao", "EMP101", "9876543210", "Executive", "secret123", "secret124"),
        )
    }

    @Test
    fun changeKeyRejectsSameKey() {
        assertNotNull(AuthLogic.changeKeyError("secret123", "secret123", "secret123"))
        assertNull(AuthLogic.changeKeyError("temp1234", "secret123", "secret123"))
    }
}
