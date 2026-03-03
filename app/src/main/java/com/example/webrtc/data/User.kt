package com.example.webrtc.data

data class User(
    var id: String = "",
    var name: String = "",
    var phone: String = "",
    var isStreaming: Boolean = false,
    var streamId: String = "",
    var incomingCall: IncomingCall? = null
)

data class IncomingCall(
    var from: String = "",
    var accepted: Boolean = false
)