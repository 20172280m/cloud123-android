package com.cloud123.app.core

/** 不跨登录会话复用进程内验证状态；身份变化后原值自动不可见。 */
internal class SessionBoundValue<T>(private val session: () -> String) {
    private var owner: String? = null
    private var value: T? = null
    @Synchronized fun get(): T? {
        if (owner != session()) { owner = null; value = null }
        return value
    }
    @Synchronized fun set(next: T) { owner = session(); value = next }
    @Synchronized fun clear() { owner = null; value = null }
}
