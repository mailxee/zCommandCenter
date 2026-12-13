// System.currentTimeMillis() for the shared entity files, which use it as a default.
@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.example.xcommandcenter.data.entity

@JsFun("() => Date.now()")
private external fun dateNow(): Double

internal object System {
    fun currentTimeMillis(): Long = dateNow().toLong()
}
