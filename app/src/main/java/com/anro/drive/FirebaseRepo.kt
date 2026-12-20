package com.anro.drive

import android.net.Uri
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageReference

data class NoteItem(
    val id: String = "",
    val text: String = "",
    val type: String = "note", // "note" or "reminder"
    val timeMillis: Long = 0L,
    val createdAt: Long = System.currentTimeMillis()
)

data class FileItem(
    val name: String = "",
    val url: String = "",
    val path: String = "",
    val uploadedAt: Long = System.currentTimeMillis()
)

/**
 * Thin wrapper around Firestore (notes/reminders) and Storage (file sync).
 * Every call here is a direct, user-initiated action — nothing runs silently
 * in the background.
 */
class FirebaseRepo {

    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()
    private val storage = FirebaseStorage.getInstance()

    private fun uid(): String = auth.currentUser?.uid ?: "local"

    private fun notesCollection() =
        db.collection("users").document(uid()).collection("notes")

    private fun filesCollection() =
        db.collection("users").document(uid()).collection("files")

    private fun storageRoot(): StorageReference =
        storage.reference.child("users/${uid()}/files")

    // ---------- Notes & reminders ----------

    fun addNote(item: NoteItem, onDone: (Boolean) -> Unit) {
        val doc = notesCollection().document()
        val withId = item.copy(id = doc.id)
        doc.set(withId)
            .addOnSuccessListener { onDone(true) }
            .addOnFailureListener { onDone(false) }
    }

    fun listNotes(onResult: (List<NoteItem>) -> Unit) {
        notesCollection()
            .orderBy("createdAt")
            .get()
            .addOnSuccessListener { snap ->
                onResult(snap.toObjects(NoteItem::class.java))
            }
            .addOnFailureListener { onResult(emptyList()) }
    }

    fun deleteNote(id: String, onDone: (Boolean) -> Unit) {
        notesCollection().document(id).delete()
            .addOnSuccessListener { onDone(true) }
            .addOnFailureListener { onDone(false) }
    }

    // ---------- File upload / download ----------
    // Files are picked explicitly by the user via the system file picker
    // (Storage Access Framework) — the app never reaches into storage on its own.

    fun uploadFile(uri: Uri, fileName: String, onProgress: (Int) -> Unit, onDone: (Boolean, String?) -> Unit) {
        val ref = storageRoot().child(fileName)
        val task = ref.putFile(uri)
        task.addOnProgressListener { snapshot ->
            val pct = (100.0 * snapshot.bytesTransferred / snapshot.totalByteCount).toInt()
            onProgress(pct)
        }
        task.addOnSuccessListener {
            ref.downloadUrl.addOnSuccessListener { downloadUri ->
                val record = FileItem(name = fileName, url = downloadUri.toString(), path = ref.path)
                filesCollection().document().set(record)
                onDone(true, downloadUri.toString())
            }
        }.addOnFailureListener {
            onDone(false, it.message)
        }
    }

    fun listFiles(onResult: (List<FileItem>) -> Unit) {
        filesCollection()
            .orderBy("uploadedAt")
            .get()
            .addOnSuccessListener { snap ->
                onResult(snap.toObjects(FileItem::class.java))
            }
            .addOnFailureListener { onResult(emptyList()) }
    }

    fun downloadUrlFor(path: String, onResult: (String?) -> Unit) {
        storage.reference.child(path).downloadUrl
            .addOnSuccessListener { onResult(it.toString()) }
            .addOnFailureListener { onResult(null) }
    }
}
