package com.example.jarvis

import kotlinx.coroutines.flow.MutableStateFlow

enum class Status { IDLE, LISTENING, THINKING, SPEAKING }

data class Msg(val text: String, val fromUser: Boolean)

object JarvisState {
    val status = MutableStateFlow(Status.IDLE)
    val level = MutableStateFlow(0f)
    val messages = MutableStateFlow(listOf<Msg>())
    val serviceOn = MutableStateFlow(false)
    val live = MutableStateFlow(false)

    fun add(m: Msg) { messages.value = messages.value + m }
}
