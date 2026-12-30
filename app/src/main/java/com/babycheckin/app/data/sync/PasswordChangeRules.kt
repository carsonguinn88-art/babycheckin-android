package com.babycheckin.app.data.sync

/** 修改密码表单的前端校验，和之后端一致：新密码至少 8 位。 */
object PasswordChangeRules {
    const val MIN_LENGTH = 8

    /** 返回 null 表示可以提交，否则返回给用户看的错误文案。 */
    fun validate(
        currentPassword: String,
        newPassword: String,
        confirmPassword: String,
    ): String? = when {
        currentPassword.isEmpty() -> "请输入当前密码"
        newPassword.length < MIN_LENGTH -> "新密码至少 $MIN_LENGTH 位"
        newPassword != confirmPassword -> "两次输入的新密码不一致"
        newPassword == currentPassword -> "新密码不能与当前密码相同"
        else -> null
    }
}
