package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.ContactsImportPolicy
import com.teleflip.app.model.ListLoadErrorReason
import com.teleflip.app.model.ListLoadOutcome
import com.teleflip.app.model.TdlibErrorPolicy
import com.teleflip.app.model.itemsOrEmpty
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Contact management (load, deferred automatic phonebook sync,
 * explicit sync, add), extracted verbatim from TelegramManager
 * (CODE-01 slice 77). TelegramManager keeps delegating stubs for
 * every entry point; context, prefs, the coroutine scope, TDLib
 * client lookup, the chat list, contacts publishing, presence
 * application, the sync-enabled setting, and the log tag arrive
 * as seams so behaviour is unchanged. The once-per-process
 * automatic-sync flag moved here with the cluster.
 */
@Suppress("LongParameterList")
class ContactManagementFlow(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val chats: () -> List<ChatModel>,
    private val setContacts: (List<ContactModel>) -> Unit,
    private val applyUserStatus: (Long, TdApi.UserStatus?) -> Unit = { _, _ -> },
    private val syncContactsEnabled: () -> Boolean,
    private val tag: String,
    private val userCache: BoundedCache<Long, TdApi.User> = BoundedCache(TelegramManager.USER_CACHE_LIMIT),
    private val applyUserStatuses: (Map<Long, TdApi.UserStatus>) -> Unit = { statuses ->
        statuses.forEach { (userId, status) -> applyUserStatus(userId, status) }
    },
    private val maxConcurrentUserFetches: Int = UserHydration.DEFAULT_MAX_CONCURRENCY,
    private val currentContacts: () -> List<ContactModel> = { emptyList() },
) {
    private val loadContactsLock = Any()
    private var contactsLoadInFlight = false
    private var lastLoadedContacts: List<ContactModel> = emptyList()
    private val pendingContactCallbacks = mutableListOf<(ListLoadOutcome<List<ContactModel>>) -> Unit>()

    // =========================================================================
    // Contact Management
    // =========================================================================
    fun loadContacts(onResult: ((List<ContactModel>) -> Unit)? = null) {
        loadContactsOutcome(
            onResult?.let { callback ->
                { outcome -> callback(outcome.itemsOrEmpty()) }
            },
        )
    }

    fun loadContactsOutcome(onResult: ((ListLoadOutcome<List<ContactModel>>) -> Unit)? = null) {
        val client = tdClient()
        if (client == null) {
            val cached = cachedContactsSnapshot()
            val outcome =
                if (cached.isNotEmpty()) {
                    ListLoadOutcome.StaleWithError(cached, ListLoadErrorReason.NOT_CONNECTED)
                } else {
                    val fallbackContacts =
                        chats().filter { it.chatType == ChatType.DIRECT }.map {
                            ContactModel(
                                userId = it.id,
                                firstName = it.title,
                                lastName = "",
                                phoneNumber = "",
                                username = "",
                                isOnline = false,
                            )
                        }
                    if (fallbackContacts.isNotEmpty()) {
                        setContacts(fallbackContacts)
                        ListLoadOutcome.StaleWithError(fallbackContacts, ListLoadErrorReason.NOT_CONNECTED)
                    } else {
                        ListLoadOutcome.Failure(ListLoadErrorReason.NOT_CONNECTED)
                    }
                }
            onResult?.invoke(outcome)
            return
        }

        val shouldStart =
            synchronized(loadContactsLock) {
                if (onResult != null) {
                    pendingContactCallbacks.add(onResult)
                }
                if (contactsLoadInFlight) {
                    false
                } else {
                    contactsLoadInFlight = true
                    true
                }
            }
        if (!shouldStart) return

        try {
            client.send(TdApi.GetContacts()) { obj ->
                when (obj) {
                    is TdApi.Users -> {
                        val userIds = obj.userIds
                        if (userIds.isEmpty()) {
                            lastLoadedContacts = emptyList()
                            setContacts(emptyList())
                            finishContactsLoad(ListLoadOutcome.Success(emptyList()))
                        } else {
                            hydrateAndPublishContacts(client, userIds)
                        }
                    }
                    is TdApi.Error -> {
                        finishContactsError(ListLoadErrorReason.fromTdError(obj.code, obj.message))
                    }
                    else -> {
                        finishContactsError(ListLoadErrorReason.SERVER_ERROR)
                    }
                }
            }
        } catch (e: Exception) {
            finishContactsError(ListLoadErrorReason.fromException(e))
        }
    }

    private fun cachedContactsSnapshot(): List<ContactModel> {
        val external = currentContacts()
        return if (external.isNotEmpty()) external else lastLoadedContacts
    }

    private fun finishContactsError(reason: ListLoadErrorReason) {
        val cached = cachedContactsSnapshot()
        val outcome =
            if (cached.isNotEmpty()) {
                ListLoadOutcome.StaleWithError(cached, reason)
            } else {
                ListLoadOutcome.Failure(reason)
            }
        finishContactsLoad(outcome)
    }

    private fun hydrateAndPublishContacts(
        client: Client,
        userIds: LongArray,
    ) {
        scope.launch {
            var delivered = false
            try {
                val users =
                    UserHydration.hydrateUsers(
                        userIds = userIds.toList(),
                        userCache = userCache,
                        maxConcurrency = maxConcurrentUserFetches,
                    ) { uid ->
                        UserHydration.fetchUser(client, uid)
                    }
                val statusBatch = LinkedHashMap<Long, TdApi.UserStatus>(users.size)
                val contacts = ArrayList<ContactModel>(users.size)
                for (uObj in users) {
                    uObj.status?.let { statusBatch[uObj.id] = it }
                    contacts.add(
                        ContactModel(
                            userId = uObj.id,
                            firstName = uObj.firstName,
                            lastName = uObj.lastName,
                            phoneNumber = uObj.phoneNumber,
                            username = uObj.usernames?.activeUsernames?.firstOrNull() ?: "",
                            isOnline = isUserOnline(uObj.status),
                            lastSeenMillis = lastSeenMillis(uObj.status),
                        ),
                    )
                }
                if (statusBatch.isNotEmpty()) {
                    applyUserStatuses(statusBatch)
                }
                val sorted = contacts.sortedBy { "${it.firstName} ${it.lastName}".trim().lowercase() }
                lastLoadedContacts = sorted
                setContacts(sorted)
                delivered = true
                finishContactsLoad(ListLoadOutcome.Success(sorted))
            } catch (e: Exception) {
                delivered = true
                finishContactsError(ListLoadErrorReason.fromException(e))
            } finally {
                if (!delivered) {
                    finishContactsError(ListLoadErrorReason.SERVER_ERROR)
                }
            }
        }
    }

    private fun finishContactsLoad(result: ListLoadOutcome<List<ContactModel>>) {
        val callbacks =
            synchronized(loadContactsLock) {
                contactsLoadInFlight = false
                val snapshot = pendingContactCallbacks.toList()
                pendingContactCallbacks.clear()
                snapshot
            }
        if (callbacks.isEmpty()) return
        scope.launch(Dispatchers.Main) {
            for (callback in callbacks) {
                callback(result)
            }
        }
    }

    @Volatile
    private var autoContactSyncDone = false

    /**
     * Automatic contact sync, deferred off the startup path
     * (Joe-reported 1.1.6 startup, Dec 12 2026): Ready used to
     * read the whole phonebook and ImportContacts (~395 entries
     * on Joe's Schok) in the same breath as initial chat sync,
     * on every reconnect. Contacts do not need to land in the
     * first seconds; explicit Settings/permission syncs still
     * run immediately via force.
     */
    fun scheduleAutoContactSync() {
        if (autoContactSyncDone) return
        scope.launch {
            delay(TelegramManager.AUTO_CONTACT_SYNC_DELAY_MS)
            syncContacts()
        }
    }

    /**
     * Heap slice 2 (Dec 12 OOM family): contact sync runs on every
     * authorization Ready and used to re-send the whole phonebook
     * (395 contacts on Joe's Schok) through ImportContacts in the
     * same connect window where 1.1.6 kept dying. An unchanged
     * phonebook is already imported server-side — skip the send,
     * still load the contacts list, and report completion. The
     * fingerprint is per account slot: another account has never
     * imported this phonebook, whatever another slot stored.
     *
     * Returns the pref key + fingerprint to store after a successful
     * import, or null when the import was skipped (completion
     * already reported through [onComplete]).
     */
    private suspend fun skipUnchangedPhonebook(
        importedList: List<TdApi.ImportedContact>,
        force: Boolean,
        onComplete: ((Boolean, Int) -> Unit)?,
    ): Pair<String, String>? {
        val slot = com.teleflip.app.storage.AccountSlots.activeSlot(context)
        val fingerprintKey = "pref_contacts_import_fingerprint_$slot"
        val fingerprint =
            ContactsImportPolicy.fingerprint(
                importedList.map {
                    ContactsImportPolicy.Entry(it.phoneNumber, it.firstName, it.lastName)
                },
            )
        if (ContactsImportPolicy.shouldImport(prefs.getString(fingerprintKey, null), fingerprint, force)) {
            return fingerprintKey to fingerprint
        }
        com.teleflip.app.report.AdbReporter.reportInfo(
            tag,
            "Phonebook unchanged (${importedList.size} contacts); skipping re-import",
        )
        withContext(Dispatchers.Main) {
            loadContacts { onComplete?.invoke(true, importedList.size) }
        }
        return null
    }

    // Slice 1020: a server error answer (FLOOD_WAIT and the like) is
    // not an unexpected object. Expected answers log a warning only;
    // only unexpected ones file a bug report, matching the generic
    // TdApi.Error branch.
    private fun reportImportContactsError(obj: TdApi.Error) {
        val kind = TdlibErrorPolicy.classify(obj.code, obj.message)
        if (TdlibErrorPolicy.shouldReport(kind)) {
            com.teleflip.app.report.AdbReporter.reportError(
                tag,
                "ImportContacts failed [Code: ${obj.code}]: ${obj.message}",
            )
        } else {
            com.teleflip.app.report.AdbReporter.reportWarning(
                tag,
                "ImportContacts failed [Code: ${obj.code}]: ${obj.message}",
            )
        }
    }

    private fun handleImportContactsResult(
        obj: TdApi.Object,
        fingerprintKey: String,
        fingerprint: String,
        importedCount: Int,
        onComplete: ((Boolean, Int) -> Unit)?,
    ) {
        scope.launch(Dispatchers.Main) {
            if (obj is TdApi.ImportedContacts) {
                prefs.edit().putString(fingerprintKey, fingerprint).apply()
                com.teleflip.app.report.AdbReporter.reportInfo(
                    tag,
                    "Successfully imported $importedCount contacts to Telegram",
                )
                loadContacts { onComplete?.invoke(true, importedCount) }
            } else if (obj is TdApi.Error) {
                reportImportContactsError(obj)
                onComplete?.invoke(false, 0)
            } else {
                com.teleflip.app.report.AdbReporter.reportError(
                    tag,
                    "ImportContacts returned unexpected object: $obj",
                )
                onComplete?.invoke(false, 0)
            }
        }
    }

    fun syncContacts(
        force: Boolean = false,
        onComplete: ((Boolean, Int) -> Unit)? = null,
    ) {
        if (!syncContactsEnabled()) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "Contact sync disabled in settings")
            onComplete?.invoke(false, 0)
            return
        }
        if (androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.READ_CONTACTS,
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "READ_CONTACTS permission not granted; skipping contact sync")
            onComplete?.invoke(false, 0)
            return
        }
        if (!force && autoContactSyncDone) {
            onComplete?.invoke(false, 0)
            return
        }
        autoContactSyncDone = true
        scope.launch(Dispatchers.IO) {
            try {
                val contentResolver = context.contentResolver
                val projection =
                    arrayOf(
                        android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER,
                        android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    )
                val cursor =
                    contentResolver.query(
                        android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        projection,
                        null,
                        null,
                        null,
                    )
                val importedList = mutableListOf<TdApi.ImportedContact>()
                val seenPhones = mutableSetOf<String>()
                cursor?.use { c ->
                    val numIdx = c.getColumnIndex(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER)
                    val nameIdx = c.getColumnIndex(android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    while (c.moveToNext()) {
                        val rawNum = if (numIdx >= 0) c.getString(numIdx) else null
                        val rawName = if (nameIdx >= 0) c.getString(nameIdx) else null
                        if (rawNum.isNullOrBlank()) continue
                        val cleanPhone = org.telegram.PhoneFormat.PhoneFormat.stripExceptNumbers(rawNum, true) ?: continue
                        if (cleanPhone.isBlank()) continue
                        val normalizedPhone = if (!cleanPhone.startsWith("+")) "+$cleanPhone" else cleanPhone
                        if (seenPhones.add(normalizedPhone)) {
                            val nameStr = rawName?.trim().orEmpty()
                            val parts = nameStr.split("\\s+".toRegex(), 2)
                            val first = parts.getOrNull(0)?.ifBlank { normalizedPhone } ?: normalizedPhone
                            val last = parts.getOrNull(1) ?: ""
                            importedList.add(
                                TdApi.ImportedContact().apply {
                                    phoneNumber = normalizedPhone
                                    firstName = first
                                    lastName = last
                                },
                            )
                        }
                    }
                }
                if (importedList.isEmpty()) {
                    com.teleflip.app.report.AdbReporter.reportInfo(tag, "No contacts found in device phonebook to sync")
                    withContext(Dispatchers.Main) { onComplete?.invoke(true, 0) }
                    return@launch
                }
                val (fingerprintKey, fingerprint) = skipUnchangedPhonebook(importedList, force, onComplete) ?: return@launch
                val client = tdClient()
                if (client == null) {
                    com.teleflip.app.report.AdbReporter.reportInfo(tag, "TDLib client null during contact sync")
                    withContext(Dispatchers.Main) { onComplete?.invoke(false, 0) }
                    return@launch
                }
                client.send(TdApi.ImportContacts(importedList.toTypedArray())) { obj ->
                    handleImportContactsResult(obj, fingerprintKey, fingerprint, importedList.size, onComplete)
                }
            } catch (e: Exception) {
                com.teleflip.app.report.AdbReporter.reportError(tag, "Error during phonebook contact sync", e)
                withContext(Dispatchers.Main) { onComplete?.invoke(false, 0) }
            }
        }
    }

    fun addContact(
        phoneNumber: String,
        firstName: String,
        lastName: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(false, "Client not connected")
            return
        }
        val cleanPhone = org.telegram.PhoneFormat.PhoneFormat.stripExceptNumbers(phoneNumber, true) ?: phoneNumber
        val normalized = if (!cleanPhone.startsWith("+")) "+$cleanPhone" else cleanPhone
        val newContact =
            TdApi.ImportedContact().apply {
                this.phoneNumber = normalized
                this.firstName = firstName
                this.lastName = lastName
            }
        val req =
            TdApi.ImportContacts().apply {
                this.contacts = arrayOf(newContact)
            }
        client.send(req) { obj ->
            scope.launch(Dispatchers.Main) {
                if (obj is TdApi.ImportedContacts) {
                    loadContacts { onResult(true, null) }
                } else if (obj is TdApi.Error) {
                    onResult(false, obj.message)
                } else {
                    onResult(false, "Failed to add contact")
                }
            }
        }
    }

    fun saveContact(
        userId: Long,
        firstName: String,
        lastName: String,
        phoneNumber: String = "",
        sharePhoneNumber: Boolean = false,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(false, "Client not connected")
            return
        }
        val normalizedPhone = normalizeOptionalPhone(phoneNumber)
        val contact =
            TdApi.ImportedContact().apply {
                this.phoneNumber = normalizedPhone
                this.firstName = firstName
                this.lastName = lastName
            }
        val req = TdApi.AddContact(userId, contact, sharePhoneNumber)
        client.send(req) { obj ->
            scope.launch(Dispatchers.Main) {
                if (obj is TdApi.Ok) {
                    loadContacts { onResult(true, null) }
                } else if (obj is TdApi.Error) {
                    onResult(false, obj.message)
                } else {
                    onResult(false, "Failed to save contact")
                }
            }
        }
    }

    fun sharePhoneNumber(
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(false, "Client not connected")
            return
        }
        val req = TdApi.SharePhoneNumber(userId)
        client.send(req) { obj ->
            scope.launch(Dispatchers.Main) {
                if (obj is TdApi.Ok) {
                    onResult(true, null)
                } else if (obj is TdApi.Error) {
                    onResult(false, obj.message)
                } else {
                    onResult(false, "Failed to share phone number")
                }
            }
        }
    }

    fun removeContact(
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(false, "Client not connected")
            return
        }
        val req = TdApi.RemoveContacts(longArrayOf(userId))
        client.send(req) { obj ->
            scope.launch(Dispatchers.Main) {
                if (obj is TdApi.Ok) {
                    loadContacts { onResult(true, null) }
                } else if (obj is TdApi.Error) {
                    onResult(false, obj.message)
                } else {
                    onResult(false, "Failed to delete contact")
                }
            }
        }
    }

    fun clearImportedContacts(onResult: (Boolean, String?) -> Unit) {
        val client = tdClient()
        if (client == null) {
            onResult(false, "Client not connected")
            return
        }
        client.send(TdApi.ClearImportedContacts()) { obj ->
            scope.launch(Dispatchers.Main) {
                if (obj is TdApi.Ok) {
                    val slot = com.teleflip.app.storage.AccountSlots.activeSlot(context)
                    prefs.edit().remove("pref_contacts_import_fingerprint_$slot").apply()
                    autoContactSyncDone = false
                    loadContacts { onResult(true, null) }
                } else if (obj is TdApi.Error) {
                    onResult(false, obj.message)
                } else {
                    onResult(false, "Failed to delete synced contacts")
                }
            }
        }
    }

    private fun normalizeOptionalPhone(phoneNumber: String): String {
        if (phoneNumber.isBlank()) return ""
        val cleanPhone = org.telegram.PhoneFormat.PhoneFormat.stripExceptNumbers(phoneNumber, true) ?: phoneNumber
        if (cleanPhone.isBlank()) return ""
        return if (!cleanPhone.startsWith("+")) "+$cleanPhone" else cleanPhone
    }
}
