package com.example.device

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

data class ContactMatch(
    val displayName: String,
    val phoneNumber: String,
    val typeLabel: String = ""
)

object ContactsAndCallHelper {

    fun hasContactsPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasCallPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun looksLikePhoneNumber(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        val digitCount = trimmed.count { it.isDigit() }
        val isUssd = (trimmed.startsWith('*') || trimmed.startsWith('#')) && trimmed.endsWith('#') && digitCount >= 1
        val hasOnlyValidChars = trimmed.all { it.isDigit() || it in "+*#-() ." }
        val plusValid = trimmed.indexOf('+', startIndex = 1) == -1
        return hasOnlyValidChars && plusValid && (digitCount >= 3 || isUssd)
    }

    fun cleanPhoneNumber(raw: String): String {
        val trimmed = raw.trim()
        val sb = StringBuilder(trimmed.length)
        for (ch in trimmed) {
            when {
                ch == '+' -> if (sb.isEmpty()) sb.append(ch)
                ch.isDigit() || ch == '*' || ch == '#' -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun resolveCallTarget(context: Context, target: String): List<ContactMatch> {
        val trimmed = target.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (looksLikePhoneNumber(trimmed)) {
            val number = cleanPhoneNumber(trimmed)
            return listOf(ContactMatch(displayName = number, phoneNumber = number))
        }
        return findMatchingContacts(context, trimmed, maxResults = 4)
    }

    fun findMatchingContacts(
        context: Context,
        query: String,
        maxResults: Int = 5
    ): List<ContactMatch> {
        if (!hasContactsPermission(context)) return emptyList()
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val queryTokens = q.split(Regex("\\s+")).filter { it.isNotBlank() }

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE,
            ContactsContract.CommonDataKinds.Phone.LABEL
        )
        val sortOrder = "${ContactsContract.CommonDataKinds.Phone.STARRED} DESC, " +
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} ASC"

        val scored = mutableListOf<Pair<Int, ContactMatch>>()
        val seenNumbers = HashSet<String>()

        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                sortOrder
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val typeIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)
                val labelIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LABEL)

                while (cursor.moveToNext()) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim().orEmpty() else ""
                    val rawNum = if (numIdx >= 0) cursor.getString(numIdx)?.trim().orEmpty() else ""
                    val cleanedNum = cleanPhoneNumber(rawNum)
                    if (name.isEmpty() || cleanedNum.length < 3) continue

                    val score = scoreContactName(name.lowercase(), q, queryTokens)
                    if (score <= 0) continue

                    val dedupeKey = "${name.lowercase()}:${cleanedNum.takeLast(10)}"
                    if (!seenNumbers.add(dedupeKey)) continue

                    val typeInt = if (typeIdx >= 0) cursor.getInt(typeIdx) else ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                    val customLabel = if (labelIdx >= 0) cursor.getString(labelIdx) else null
                    val typeLabel = ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                        context.resources,
                        typeInt,
                        customLabel
                    )?.toString().orEmpty()

                    scored.add(score to ContactMatch(name, cleanedNum, typeLabel))
                }
            }
        } catch (_: Exception) {
            return emptyList()
        }

        return scored
            .sortedByDescending { it.first }
            .take(maxResults)
            .map { it.second }
    }

    internal fun scoreContactName(nameLower: String, queryLower: String, queryTokens: List<String>): Int {
        if (nameLower == queryLower) return 100
        val nameWords = nameLower.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (nameWords.any { it == queryLower }) return 92
        if (nameLower.startsWith(queryLower)) return 85
        if (nameWords.any { it.startsWith(queryLower) }) return 78
        if (nameLower.contains(queryLower)) return 70
        if (queryTokens.size > 1 && queryTokens.all { tok -> nameLower.contains(tok) }) return 65
        if (queryTokens.any { tok -> tok.length >= 3 && nameWords.any { it.startsWith(tok) } }) return 45
        return 0
    }

    fun placeDirectCall(context: Context, phoneNumber: String): String {
        val cleaned = cleanPhoneNumber(phoneNumber)
        if (cleaned.length < 3) return "Failed: invalid phone number"
        return if (hasCallPermission(context)) {
            try {
                val callIntent = Intent(Intent.ACTION_CALL, Uri.fromParts("tel", cleaned, null)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(callIntent)
                "calling $cleaned"
            } catch (_: Exception) {
                openDialer(context, cleaned, fallbackNote = true)
            }
        } else {
            openDialer(context, cleaned, fallbackNote = true)
        }
    }

    fun openDialer(context: Context, phoneNumber: String, fallbackNote: Boolean = false): String {
        val cleaned = cleanPhoneNumber(phoneNumber)
        if (cleaned.length < 3) return "Failed: invalid phone number"
        return try {
            val dialIntent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", cleaned, null)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(dialIntent)
            if (fallbackNote) {
                "opened dialer for $cleaned (grant Calling permission in Setup for instant calls)"
            } else {
                "opened dialer for $cleaned"
            }
        } catch (_: Exception) {
            "Failed: Phone dialer unavailable"
        }
    }

    fun toggleSpeakerphone(context: Context, mode: String): String {
        return try {
            val audio = context.getSystemService(AudioManager::class.java)
                ?: return "Failed: AudioManager unavailable"
            val normalized = mode.trim().lowercase()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val activeDevice = audio.communicationDevice
                val currentlySpeaker = activeDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                val desired = when (normalized) {
                    "on", "true", "enable" -> true
                    "off", "false", "disable" -> false
                    else -> !currentlySpeaker
                }
                return if (desired) {
                    val speaker = audio.availableCommunicationDevices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    } ?: return "Failed: speakerphone device unavailable"
                    if (audio.setCommunicationDevice(speaker)) {
                        "speakerphone on"
                    } else {
                        "Failed enabling speakerphone"
                    }
                } else {
                    if (currentlySpeaker) {
                        audio.clearCommunicationDevice()
                    }
                    "speakerphone off"
                }
            }
            @Suppress("DEPRECATION")
            val currentLegacy = audio.isSpeakerphoneOn
            val desiredLegacy = when (normalized) {
                "on", "true", "enable" -> true
                "off", "false", "disable" -> false
                else -> !currentLegacy
            }
            @Suppress("DEPRECATION")
            audio.isSpeakerphoneOn = desiredLegacy
            if (desiredLegacy) "speakerphone on" else "speakerphone off"
        } catch (_: Exception) {
            "Failed switching speakerphone"
        }
    }
}
