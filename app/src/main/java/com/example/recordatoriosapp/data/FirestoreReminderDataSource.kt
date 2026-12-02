package com.example.recordatoriosapp.data

import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

class FirestoreReminderDataSource(
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    private fun userRemindersCollection(uid: String) =
        firestore.collection("users")
            .document(uid)
            .collection("reminders")

    suspend fun upsert(uid: String, entity: ReminderEntity) {
        val data = mapOf(
            "id" to entity.id,
            "userId" to uid,
            "title" to entity.title,
            "description" to entity.description,
            "category" to entity.category,
            "priority" to entity.priority.name,
            "completed" to entity.completed,
            "dueAt" to entity.dueAt,
            "updatedAt" to entity.updatedAt
        )
        userRemindersCollection(uid)
            .document(entity.id)
            .set(data)
            .await()
    }

    suspend fun delete(uid: String, reminderId: String) {
        userRemindersCollection(uid)
            .document(reminderId)
            .delete()
            .await()
    }

    suspend fun getAll(uid: String): List<ReminderEntity> {
        val snapshot = userRemindersCollection(uid).get().await()
        return snapshot.documents.mapNotNull { doc ->
            val id = doc.getString("id") ?: doc.id
            val title = doc.getString("title") ?: return@mapNotNull null
            ReminderEntity(
                id = id,
                userId = uid,
                remoteId = doc.id,
                title = title,
                description = doc.getString("description"),
                category = doc.getString("category") ?: "General",
                priority = runCatching {
                    ReminderPriority.valueOf(doc.getString("priority") ?: "MEDIUM")
                }.getOrDefault(ReminderPriority.MEDIUM),
                completed = doc.getBoolean("completed") ?: false,
                dueAt = doc.getLong("dueAt"),
                updatedAt = doc.getLong("updatedAt") ?: System.currentTimeMillis(),
                syncStatus = SyncStatus.SYNCED
            )
        }
    }
}