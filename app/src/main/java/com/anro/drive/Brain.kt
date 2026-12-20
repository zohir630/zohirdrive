package com.anro.drive

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions

/**
 * আনরোর "মস্তিষ্ক" — যা শেখানো হয় সব Firestore-এ জমা থাকে:
 *   users/{uid}/skills   : trigger (কী বললে) -> command (কী করবে), count (কতবার ব্যবহার)
 *   users/{uid}/facts    : key -> value (মনে রাখা তথ্য)
 *   users/{uid}/history  : কী শুনেছে ও কী উত্তর দিয়েছে
 * রিয়েল-টাইম লিসেনার থাকায় অন্য ডিভাইস/কনসোল থেকে বদলালেও সঙ্গে সঙ্গে আপডেট হয়।
 */
object Brain {
    data class Skill(val id: String, val trigger: String, val command: String, val count: Long)

    @Volatile var skills: List<Skill> = emptyList()
    @Volatile var facts: Map<String, String> = emptyMap()
    @Volatile var uid: String? = null
    private var started = false

    fun start() {
        if (started) return
        started = true
        val auth = FirebaseAuth.getInstance()
        val u = auth.currentUser
        if (u != null) {
            attach(u.uid)
        } else {
            auth.signInAnonymously()
                .addOnSuccessListener { r -> r.user?.let { attach(it.uid) } }
                .addOnFailureListener {
                    started = false
                    Bus.add("⚠ Firebase লগইন হয়নি: ${it.message}")
                }
        }
    }

    private fun root() = FirebaseFirestore.getInstance().collection("users").document(uid!!)

    private fun attach(u: String) {
        uid = u
        Bus.add("☁ Firebase যুক্ত হয়েছে")

        root().collection("skills").addSnapshotListener { snap, _ ->
            if (snap != null) {
                skills = snap.documents.mapNotNull { d ->
                    val t = d.getString("trigger") ?: return@mapNotNull null
                    val c = d.getString("command") ?: return@mapNotNull null
                    Skill(d.id, t, c, d.getLong("count") ?: 0L)
                }
            }
        }
        root().collection("facts").addSnapshotListener { snap, _ ->
            if (snap != null) {
                val m = LinkedHashMap<String, String>()
                for (d in snap.documents) {
                    val k = d.getString("key") ?: continue
                    val v = d.getString("value") ?: continue
                    m[k] = v
                }
                facts = m
            }
        }
    }

    private fun idOf(prefix: String, s: String) = prefix + s.hashCode().toUInt().toString(16)

    fun learnSkill(trigger: String, command: String): Boolean {
        if (uid == null) return false
        val t = Text.norm(trigger)
        val id = idOf("s", t)
        val data = hashMapOf<String, Any>(
            "trigger" to t,
            "command" to Text.norm(command),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (skills.none { it.id == id }) data["count"] = 0L
        root().collection("skills").document(id).set(data, SetOptions.merge())
        return true
    }

    fun bump(id: String) {
        if (uid == null) return
        root().collection("skills").document(id).update("count", FieldValue.increment(1))
    }

    fun forgetSkill(trigger: String): Boolean {
        if (uid == null) return false
        val t = Text.norm(trigger)
        val hit = skills.maxByOrNull { Text.sim(it.trigger, t) } ?: return false
        if (Text.sim(hit.trigger, t) < 0.8) return false
        root().collection("skills").document(hit.id).delete()
        return true
    }

    fun remember(key: String, value: String): Boolean {
        if (uid == null) return false
        val k = Text.norm(key)
        root().collection("facts").document(idOf("f", k)).set(
            hashMapOf("key" to k, "value" to value.trim(), "updatedAt" to FieldValue.serverTimestamp())
        )
        return true
    }

    fun log(said: String, result: String) {
        if (uid == null) return
        root().collection("history").add(
            hashMapOf("said" to said, "result" to result, "ts" to FieldValue.serverTimestamp())
        )
    }
}
