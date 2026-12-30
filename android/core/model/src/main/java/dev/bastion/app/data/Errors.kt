package dev.bastion.app.data

/** A failure with a message that can be shown to the person as it is. */
open class RepositoryException(message: String) : Exception(message)

class SignedOutException(message: String) : RepositoryException(message)
