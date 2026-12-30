package dev.bastion.app.domain.works

import dev.bastion.app.data.RepositoryException

/*
 * Failures the screens word themselves, in the language of the device. The message is
 * only a fallback.
 */

class RoomInUseException(val expenses: Int) : RepositoryException("The room is in use.")

class DuplicateRoomException : RepositoryException("A room with this name already exists.")

/** The expense is stored, but some of its file changes are not. */
class FilesNotSavedException(val reason: String) :
    RepositoryException("The expense was saved without all its files. $reason")

class BadFileException(val fileName: String) :
    RepositoryException("$fileName cannot be uploaded.")
