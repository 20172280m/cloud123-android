package com.cloud123.app.core

/** 带业务码的接口异常，UI 只展示 message。 */
class ApiException(message: String, val code: Int = 0) : Exception(message)

/** 登录失效：清 token 并回登录页。 */
class AuthExpiredException(message: String = "登录已失效，请重新登录") : Exception(message)
