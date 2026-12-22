package com.mobilervc.shizuku

/**
 * A failure whose text is written for the user: the app shows the message as it is instead of
 * wrapping it in "the shell service failed: <exception class>: ...". Used for the Android version
 * that cannot host the virtual microphone at all.
 */
class UserMessage(message: String) : IllegalStateException(message)
