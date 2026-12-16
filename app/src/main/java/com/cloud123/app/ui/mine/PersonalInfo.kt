package com.cloud123.app.ui.mine

/** 个人信息展示 / 表单校验，逐条对应鸿蒙 common/PersonalInfo.ets。 */

fun nicknameError(nickname: String): String {
    val text = nickname.trim()
    return when {
        text.isEmpty() -> "请输入新昵称"
        text.length !in 3..11 -> "新昵称在3-11位之间"
        else -> ""
    }
}

fun newPasswordError(password: String): String =
    if (password.length in 6..16) "" else "密码为6到16位任意字符"

fun smsCodeError(code: String): String =
    if (Regex("^(?=.*\\d).{1,6}$").matches(code)) "" else "请输入正确的短信验证码"

fun realNameError(name: String): String =
    if (Regex("^[\\u4E00-\\u9FA5·]{2,}$").matches(name.trim())) "" else "请输入正确的姓名"

fun idCardError(idCard: String): String =
    if (Regex("^[0-9X]{18}$", RegexOption.IGNORE_CASE).matches(idCard.trim())) "" else "请输入正确的身份证号"

fun mobilePhoneError(phone: String): String =
    if (Regex("^1\\d{10}$").matches(phone.replace(" ", ""))) "" else "请输入正确的手机号"

fun emailError(mail: String): String =
    if (Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(mail.trim())) "" else "请输入正确的邮箱"

/** 已实名账号的姓名只读展示：保留末字，其余逐位掩码。 */
fun maskRealName(name: String): String {
    val text = name.trim()
    return if (text.length <= 1 || text.contains('*')) text
    else "*".repeat(text.length - 1) + text.last()
}

/** 已实名账号的身份证只读展示：保留首尾，中间逐位掩码。 */
fun maskIdCard(idCard: String): String {
    val text = idCard.trim()
    return if (text.length <= 2 || text.contains('*')) text
    else text.first() + "*".repeat(text.length - 2) + text.last()
}
