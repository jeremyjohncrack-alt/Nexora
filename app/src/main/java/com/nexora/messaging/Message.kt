package com.nexora.messaging

/**
 * Initial domain model only. This is not a finalized encrypted wire format.
 */
data class Message(
    val messageId: String,
    val senderId: String,
    val recipientId: String,
    val ciphertext: ByteArray,
    val createdAtMillis: Long,
    val expiresAtMillis: Long?,
    val status: MessageStatus
)

enum class MessageStatus {
    QUEUED, SENDING, HOP_ACCEPTED, DELIVERED, READ, EXPIRED, FAILED
}
