package com.nxmatrix.standby

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone as Numbers
import android.provider.ContactsContract.Data
import android.telephony.PhoneNumberUtils

data class Target(val name: String, val number: String, val contact: Long, val mode: String)

object Phone {
    fun resolve(context: Context, name: String, mode: String): Target {
        require(mode in listOf("phone", "audio", "video")) { "Unknown call type" }
        val matches = mutableSetOf<Target>()
        context.contentResolver.query(Numbers.CONTENT_URI,
            arrayOf(Numbers.DISPLAY_NAME, Numbers.NORMALIZED_NUMBER, Numbers.NUMBER, Numbers.CONTACT_ID),
            Numbers.DISPLAY_NAME + " = ? COLLATE NOCASE", arrayOf(name.trim()), null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val number = cursor.getString(1) ?: PhoneNumberUtils.normalizeNumber(cursor.getString(2))
                if (number != null && number.matches(Regex("[+]?[0-9]{6,15}")))
                    matches.add(Target(cursor.getString(0), number, cursor.getLong(3), mode))
            }
        }
        return matches.singleOrNull() ?: error("Use an exact contact name with one saved phone number")
    }

    fun launch(context: Context, target: Target): String {
        require(resolve(context, target.name, target.mode) == target) { "Contact changed. Try again." }
        if (target.mode == "phone") {
            val direct = context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
            context.startActivity(Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL,
                Uri.fromParts("tel", target.number, null)))
            return if (direct) "Call requested" else "Confirm in Phone"
        }
        val type = if (target.mode == "video") "video" else "voip"
        val mime = "vnd.android.cursor.item/vnd.com.whatsapp.$type.call"
        val ids = mutableListOf<Long>()
        context.contentResolver.query(Data.CONTENT_URI, arrayOf(Data._ID),
            Data.CONTACT_ID + "=? AND " + Data.MIMETYPE + "=?",
            arrayOf(target.contact.toString(), mime), null)?.use {
            while (it.moveToNext()) ids.add(it.getLong(0))
        }
        ids.singleOrNull()?.let { id ->
            val intent = Intent(Intent.ACTION_VIEW).setPackage("com.whatsapp")
                .setDataAndType(ContentUris.withAppendedId(Data.CONTENT_URI, id), mime)
            if (runCatching { context.startActivity(intent) }.isSuccess) return "WhatsApp call requested"
        }
        require(target.number.startsWith("+")) { "Save this number with country code to open WhatsApp" }
        val chat = Uri.parse("https://wa.me/" + target.number.drop(1))
        context.startActivity(Intent(Intent.ACTION_VIEW, chat).setPackage("com.whatsapp"))
        return "Tap the ${target.mode} call button in WhatsApp"
    }

    fun insert(name: String, number: String): Intent =
        Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI)
            .putExtra(ContactsContract.Intents.Insert.NAME, name)
            .putExtra(ContactsContract.Intents.Insert.PHONE, number)
}
