package com.anro.drive

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.Calendar
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private val repo = FirebaseRepo()
    private lateinit var statusText: TextView
    private lateinit var notesList: ListView
    private lateinit var filesList: ListView
    private var pendingUploadUri: Uri? = null

    // Standard system speech-recognition UI — opens only when the user taps the mic.
    private val speechLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val text = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!text.isNullOrBlank()) handleCommand(text)
        }
    }

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchSpeechRecognizer()
        else Toast.makeText(this, "Microphone permission is needed for voice commands", Toast.LENGTH_SHORT).show()
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* no-op: reminders still work without the banner permission on older OS */ }

    // System file picker — the user chooses exactly which file to upload.
    private val filePicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { startUpload(it) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.statusText)
        notesList = findViewById(R.id.notesList)
        filesList = findViewById(R.id.filesList)

        findViewById<android.widget.Button>(R.id.micButton).setOnClickListener { requestMicAndListen() }
        findViewById<android.widget.Button>(R.id.uploadButton).setOnClickListener {
            filePicker.launch(arrayOf("*/*"))
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        ensureSignedIn { refreshLists() }
    }

    private fun requestMicAndListen() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED
        ) {
            launchSpeechRecognizer()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun launchSpeechRecognizer() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a command, e.g. \"remind me in 10 minutes to call Rafi\"")
        }
        speechLauncher.launch(intent)
    }

    /**
     * Very small command grammar:
     *   "remind me in N minutes to <text>"  -> schedules a local notification
     *   anything else                       -> saved as a note
     */
    private fun handleCommand(spoken: String) {
        statusText.text = "Heard: \"$spoken\""
        val lower = spoken.lowercase()
        val reminderMatch = Regex("remind me in (\\d+) minutes? to (.+)").find(lower)

        if (reminderMatch != null) {
            val minutes = reminderMatch.groupValues[1].toLong()
            val task = reminderMatch.groupValues[2]
            val triggerAt = Calendar.getInstance().apply {
                add(Calendar.MINUTE, minutes.toInt())
            }.timeInMillis
            val id = System.currentTimeMillis().toInt()
            ReminderScheduler.schedule(this, id, task, triggerAt)
            repo.addNote(
                NoteItem(text = task, type = "reminder", timeMillis = triggerAt)
            ) { refreshLists() }
            Toast.makeText(this, "Reminder set for $minutes min from now", Toast.LENGTH_SHORT).show()
        } else {
            repo.addNote(NoteItem(text = spoken, type = "note")) { refreshLists() }
        }
    }

    private fun startUpload(uri: Uri) {
        val name = queryFileName(uri) ?: "file_${System.currentTimeMillis()}"
        statusText.text = "Uploading $name…"
        repo.uploadFile(
            uri, name,
            onProgress = { pct -> statusText.text = "Uploading $name… $pct%" },
            onDone = { success, info ->
                statusText.text = if (success) "Uploaded $name" else "Upload failed: $info"
                if (success) refreshLists()
            }
        )
    }

    private fun queryFileName(uri: Uri): String? {
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) return cursor.getString(idx)
        }
        return null
    }

    /** Anonymous Firebase auth so Firestore/Storage security rules have a stable uid to check. */
    private fun ensureSignedIn(onReady: () -> Unit) {
        val auth = com.google.firebase.auth.FirebaseAuth.getInstance()
        if (auth.currentUser != null) { onReady(); return }
        auth.signInAnonymously()
            .addOnSuccessListener { onReady() }
            .addOnFailureListener {
                Toast.makeText(this, "Sign-in failed: ${it.message}", Toast.LENGTH_SHORT).show()
            }
    }

    private fun refreshLists() {
        repo.listNotes { notes ->
            val labels = notes.map {
                if (it.type == "reminder") "⏰ ${it.text}" else "📝 ${it.text}"
            }
            notesList.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        }
        repo.listFiles { files ->
            val labels = files.map { it.name }
            filesList.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        }
    }
}
