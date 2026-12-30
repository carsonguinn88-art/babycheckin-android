package com.babycheckin.app.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PasswordChangeRulesTest {
    @Test
    fun validInput_passes() {
        assertNull(PasswordChangeRules.validate("old-pass-1", "new-pass-2", "new-pass-2"))
    }

    @Test
    fun emptyCurrentPassword_isRejected() {
        assertEquals(
            "请输入当前密码",
            PasswordChangeRules.validate("", "new-pass-2", "new-pass-2"),
        )
    }

    @Test
    fun shortNewPassword_isRejected() {
        assertEquals(
            "新密码至少 8 位",
            PasswordChangeRules.validate("old-pass-1", "short", "short"),
        )
    }

    @Test
    fun mismatchConfirmation_isRejected() {
        assertEquals(
            "两次输入的新密码不一致",
            PasswordChangeRules.validate("old-pass-1", "new-pass-2", "new-pass-3"),
        )
    }

    @Test
    fun sameAsCurrent_isRejected() {
        assertEquals(
            "新密码不能与当前密码相同",
            PasswordChangeRules.validate("same-pass-1", "same-pass-1", "same-pass-1"),
        )
    }
}
