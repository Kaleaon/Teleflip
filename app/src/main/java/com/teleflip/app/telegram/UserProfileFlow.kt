package com.teleflip.app.telegram

import android.content.Context
import com.teleflip.app.model.PersonalChatOption
import com.teleflip.app.model.ProfileBirthdate
import com.teleflip.app.model.ProfileBirthdatePolicy
import com.teleflip.app.model.UserProfileModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * User profile management (load current user, edit profile,
 * set/delete profile photo, change phone number), extracted
 * verbatim from TelegramManager (CODE-01 slice 78).
 * TelegramManager keeps delegating stubs for every entry point;
 * context, the coroutine scope, TDLib client lookup, the query
 * sender, current-user access, the premium flag, and the
 * ready-state check arrive as seams so behaviour is unchanged.
 */
class UserProfileFlow(
    private val context: Context,
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val currentUser: () -> UserProfileModel?,
    private val setCurrentUser: (UserProfileModel?) -> Unit,
    private val setCurrentUserIsPremium: (Boolean) -> Unit,
    private val isReady: () -> Boolean,
) {
    // =========================================================================
    // User Profile Management (View & Edit Profile)
    // =========================================================================
    fun loadCurrentUser(onResult: ((UserProfileModel?) -> Unit)? = null) {
        val client = tdClient() ?: return
        // B12 slice 2: remember which slot asked. If the user
        // switched accounts while GetMe was in flight, this answer
        // belongs to the old account and must not label (or
        // render as) the new slot.
        val slotAtRequest = com.teleflip.app.storage.AccountSlots.activeSlot(context)
        client.send(TdApi.GetMe()) { meObj ->
            if (meObj is TdApi.User) {
                setCurrentUserIsPremium(meObj.isPremium)
                client.send(TdApi.GetUserFullInfo(meObj.id)) { infoObj ->
                    val fullInfo = infoObj as? TdApi.UserFullInfo
                    val personalChatId = fullInfo?.personalChatId ?: 0L
                    if (personalChatId != 0L) {
                        client.send(TdApi.GetChat(personalChatId)) { chatObj ->
                            val title = (chatObj as? TdApi.Chat)?.title.orEmpty()
                            val model = buildUserProfileModel(meObj, fullInfo, title)
                            publishLoadedUser(slotAtRequest, model, onResult)
                        }
                    } else {
                        val model = buildUserProfileModel(meObj, fullInfo, "")
                        publishLoadedUser(slotAtRequest, model, onResult)
                    }
                }
            } else {
                scope.launch(Dispatchers.Main) {
                    onResult?.invoke(null)
                }
            }
        }
    }

    private fun buildUserProfileModel(
        meObj: TdApi.User,
        fullInfo: TdApi.UserFullInfo?,
        personalChatTitle: String,
    ): UserProfileModel {
        val birthdate = fullInfo?.birthdate
        val validBirthdate = birthdate != null && birthdate.day in 1..31 && birthdate.month in 1..12
        return UserProfileModel(
            userId = meObj.id,
            firstName = meObj.firstName,
            lastName = meObj.lastName,
            phoneNumber = meObj.phoneNumber,
            username = meObj.usernames?.activeUsernames?.firstOrNull() ?: "",
            bio = fullInfo?.bio?.text.orEmpty(),
            profilePhotoId = meObj.profilePhoto?.id ?: 0L,
            birthdateDay = if (validBirthdate) birthdate?.day else null,
            birthdateMonth = if (validBirthdate) birthdate?.month else null,
            birthdateYear = if (validBirthdate) birthdate?.year?.takeIf { it > 0 } else null,
            personalChatId = fullInfo?.personalChatId ?: 0L,
            personalChatTitle = personalChatTitle,
        )
    }

    private fun publishLoadedUser(
        slotAtRequest: Int,
        model: UserProfileModel,
        onResult: ((UserProfileModel?) -> Unit)?,
    ) {
        if (com.teleflip.app.storage.AccountSlots.activeSlot(context) == slotAtRequest) {
            setCurrentUser(model)
            // Name the slot for the account list (name
            // or @username, never the phone number)
            // and make sure it counts as occupied.
            val label =
                "${model.firstName} ${model.lastName}".trim().ifBlank {
                    if (model.username.isNotBlank()) "@${model.username}" else ""
                }
            if (label.isNotBlank()) {
                com.teleflip.app.storage.AccountSlots.setLabel(context, slotAtRequest, label)
            }
            com.teleflip.app.storage.AccountSlots.markOccupied(context, slotAtRequest)
        }
        scope.launch(Dispatchers.Main) {
            onResult?.invoke(model)
        }
    }

    fun updateProfile(
        firstName: String,
        lastName: String,
        bio: String,
        username: String,
        birthdate: ProfileBirthdate? = null,
        personalChatId: Long = 0L,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(false, "Client not connected")
            return
        }
        val previous = currentUser()
        scope.launch {
            try {
                val changed =
                    sendChangedProfileFields(
                        previous = previous,
                        firstName = firstName,
                        lastName = lastName,
                        bio = bio,
                        username = username,
                        birthdate = birthdate,
                        personalChatId = personalChatId,
                    )
                if (changed) {
                    loadCurrentUser()
                }
                withContext(Dispatchers.Main) {
                    onResult(true, null)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message)
                }
            }
        }
    }

    private suspend fun sendChangedProfileFields(
        previous: UserProfileModel?,
        firstName: String,
        lastName: String,
        bio: String,
        username: String,
        birthdate: ProfileBirthdate?,
        personalChatId: Long,
    ): Boolean {
        var anyChanged = false
        if (previous == null || firstName != previous.firstName || lastName != previous.lastName) {
            sendQuery(
                TdApi.SetName().apply {
                    this.firstName = firstName
                    this.lastName = lastName
                },
            )
            anyChanged = true
        }
        if (previous == null || bio != previous.bio) {
            sendQuery(
                TdApi.SetBio().apply {
                    this.bio = bio
                },
            )
            anyChanged = true
        }
        val cleanUsername = username.removePrefix("@").trim()
        val previousUsername = previous?.username?.removePrefix("@")?.trim().orEmpty()
        if (cleanUsername != previousUsername) {
            sendQuery(
                TdApi.SetUsername().apply {
                    this.username = cleanUsername
                },
            )
            anyChanged = true
        }
        val previousBirthdate = ProfileBirthdatePolicy.fromProfile(previous)
        if (birthdate != previousBirthdate) {
            val tdBirthdate = birthdate?.let { TdApi.Birthdate(it.day, it.month, it.year) }
            sendQuery(TdApi.SetBirthdate(tdBirthdate))
            anyChanged = true
        }
        val previousPersonalChatId = previous?.personalChatId ?: 0L
        if (personalChatId != previousPersonalChatId) {
            sendQuery(TdApi.SetPersonalChat(personalChatId))
            anyChanged = true
        }
        return anyChanged
    }

    fun loadSuitablePersonalChats(onResult: (List<PersonalChatOption>, String?) -> Unit) {
        if (tdClient() == null) {
            onResult(emptyList(), "Client not connected")
            return
        }
        scope.launch {
            try {
                val chatsObj = sendQuery(TdApi.GetSuitablePersonalChats())
                val chatIds = (chatsObj as? TdApi.Chats)?.chatIds ?: LongArray(0)
                val options = chatIds.map { chatId -> resolvePersonalChatOption(chatId) }
                withContext(Dispatchers.Main) {
                    onResult(options, null)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(emptyList(), e.message ?: "Could not load personal channels")
                }
            }
        }
    }

    private suspend fun resolvePersonalChatOption(chatId: Long): PersonalChatOption {
        val title =
            try {
                (sendQuery(TdApi.GetChat(chatId)) as? TdApi.Chat)?.title.orEmpty()
            } catch (_: Exception) {
                ""
            }
        return PersonalChatOption(
            chatId = chatId,
            title = title.ifBlank { "Channel #$chatId" },
        )
    }

    /**
     * C12: set the account's own profile photo from a local
     * file (already copied into the cache by the picker route).
     * isPublic = false sets the main photo, so the existing
     * profile-photo privacy setting still decides who sees it.
     */
    fun setProfilePhoto(
        filePath: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val file = java.io.File(filePath)
        if (!file.isFile || file.length() == 0L) {
            onResult(false, "That photo file could not be read")
            return
        }
        scope.launch {
            try {
                sendQuery(
                    TdApi.SetProfilePhoto(
                        TdApi.InputChatPhotoStatic(TdApi.InputFileLocal(filePath)),
                        false,
                    ),
                )
                loadCurrentUser()
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not set the profile photo")
                }
            }
        }
    }

    /**
     * C12: delete the current profile photo by the id TDLib
     * last reported for the account. Refuses when no photo id
     * is known, so it can never delete the wrong thing.
     */
    fun deleteProfilePhoto(onResult: (Boolean, String?) -> Unit) {
        val photoId = currentUser()?.profilePhotoId ?: 0L
        if (photoId == 0L) {
            onResult(false, "No profile photo to remove")
            return
        }
        scope.launch {
            try {
                sendQuery(TdApi.DeleteProfilePhoto(photoId))
                loadCurrentUser()
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not remove the profile photo")
                }
            }
        }
    }

    /**
     * D1: ask Telegram to send a change-phone-number code to
     * [newNumber] (already normalized by ChangePhonePolicy).
     * TDLib core 0.1.3 has no ChangePhoneNumber call; the shape
     * is SendPhoneNumberCode with PhoneNumberCodeTypeChange.
     * Goes through sendQuery, never the shared onResult auth
     * handler (its Ok/Error branches clear the auth safeguard
     * and set login errors — the CI-730 trap). The number and
     * the code are never logged.
     */
    fun startChangePhoneNumber(
        newNumber: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (!isReady()) {
            onResult(false, "Log in first, then change the number.")
            return
        }
        val settings =
            TdApi.PhoneNumberAuthenticationSettings().apply {
                allowFlashCall = false
                allowMissedCall = false
                isCurrentPhoneNumber = true
                allowSmsRetrieverApi = false
            }
        scope.launch {
            try {
                sendQuery(
                    TdApi.SendPhoneNumberCode(
                        newNumber,
                        settings,
                        TdApi.PhoneNumberCodeTypeChange(),
                    ),
                )
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(
                        false,
                        com.teleflip.app.model.ChangePhonePolicy.plainError(e.message),
                    )
                }
            }
        }
    }

    /**
     * D1: finish the phone-number change with the code sent to
     * the new number. A wrong code is a plain-words error and
     * leaves the pending change alive so the user can retry.
     * On success the current-user profile is refreshed so the
     * Settings label shows the new masked number.
     */
    fun checkChangePhoneNumberCode(
        code: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (!isReady()) {
            onResult(false, "Log in first, then change the number.")
            return
        }
        scope.launch {
            try {
                sendQuery(TdApi.CheckPhoneNumberCode(code))
                loadCurrentUser()
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(
                        false,
                        com.teleflip.app.model.ChangePhonePolicy.plainError(e.message),
                    )
                }
            }
        }
    }

    /** D1: ask Telegram to send a fresh change code. */
    fun resendChangePhoneNumberCode(onResult: (Boolean, String?) -> Unit) {
        if (!isReady()) {
            onResult(false, "Log in first, then change the number.")
            return
        }
        scope.launch {
            try {
                sendQuery(
                    TdApi.ResendPhoneNumberCode(
                        TdApi.ResendCodeReasonUserRequest(),
                    ),
                )
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(
                        false,
                        com.teleflip.app.model.ChangePhonePolicy.plainError(e.message),
                    )
                }
            }
        }
    }
}
