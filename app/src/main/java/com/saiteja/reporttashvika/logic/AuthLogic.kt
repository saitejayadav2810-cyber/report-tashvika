package com.saiteja.reporttashvika.logic

/**
 * Pure signup/login validation for Report Tashvika. Kept free of
 * Android imports so the rules are unit-tested with the rest of
 * the logic layer. The Apps Script backend repeats every check —
 * the app copy only gives fast, friendly feedback.
 */
object AuthLogic {

    const val ROLE_EMPLOYEE = "EMPLOYEE"
    const val ROLE_ADMIN = "ADMIN"

    const val DEFAULT_KEY_MIN_LENGTH = 8

    /** Employee IDs are case-insensitive keys: trim + uppercase. */
    fun normalizeEmployeeId(raw: String): String = raw.trim().uppercase()

    /** Mobiles keep digits only (a leading +91 style prefix folds away). */
    fun normalizeMobile(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return if (digits.length > 10 && digits.startsWith("91")) digits.drop(2) else digits
    }

    fun nameError(name: String): String? =
        if (name.trim().length < 2) "Enter your full name." else null

    fun employeeIdError(raw: String): String? {
        val id = normalizeEmployeeId(raw)
        return when {
            id.isEmpty() -> "Enter your employee ID."
            id.length < 3 -> "Employee ID needs at least 3 characters."
            id.length > 30 -> "Employee ID is too long."
            !id.all { it.isLetterOrDigit() || it == '-' || it == '_' } ->
                "Employee ID can use letters, numbers, - and _ only."
            else -> null
        }
    }

    fun designationError(raw: String): String? = when {
        raw.trim().isEmpty() -> "Enter your clear designation."
        raw.trim().length < 2 -> "Enter your clear designation."
        raw.trim().length > 80 -> "Designation is too long."
        else -> null
    }

    fun mobileError(raw: String): String? {
        val mobile = normalizeMobile(raw)
        return when {
            mobile.isEmpty() -> "Enter your mobile number."
            mobile.length !in 10..15 -> "Enter a valid mobile number."
            else -> null
        }
    }

    fun keyError(key: String, minLength: Int = DEFAULT_KEY_MIN_LENGTH): String? = when {
        key.isEmpty() -> "Create your key."
        key.length < minLength -> "Key needs at least $minLength characters."
        key.length > 128 -> "Key is too long."
        else -> null
    }

    fun signupError(
        name: String,
        employeeId: String,
        mobile: String,
        designation: String = "",
        key: String,
        confirmKey: String,
        minLength: Int = DEFAULT_KEY_MIN_LENGTH,
    ): String? =
        nameError(name)
            ?: employeeIdError(employeeId)
            ?: mobileError(mobile)
            ?: designationError(designation)
            ?: keyError(key, minLength)
            ?: if (key != confirmKey) "Keys do not match." else null

    fun loginError(employeeId: String, key: String): String? =
        employeeIdError(employeeId)
            ?: if (key.isEmpty()) "Enter your key." else null

    fun changeKeyError(
        currentKey: String,
        newKey: String,
        confirmKey: String,
        minLength: Int = DEFAULT_KEY_MIN_LENGTH,
    ): String? = when {
        currentKey.isEmpty() -> "Enter your current key."
        newKey == currentKey -> "New key must be different."
        else -> keyError(newKey, minLength)
            ?: if (newKey != confirmKey) "Keys do not match." else null
    }
}
