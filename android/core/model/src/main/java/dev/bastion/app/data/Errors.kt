package dev.bastion.app.data

/** A failure with a message that can be shown to the person as it is. */
open class RepositoryException(message: String) : Exception(message)

class SignedOutException(message: String) : RepositoryException(message)

/** No answer, or the server cannot serve just now: worth trying again later. */
class UnreachableException(message: String) : RepositoryException(message)

/** The server refused a change because it clashes with what it holds (HTTP 409). */
class ConflictException(message: String) : RepositoryException(message)
