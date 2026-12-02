package com.example.recordatoriosapp.data

import com.example.recordatoriosapp.model.EstadoRecordatorio
import com.example.recordatoriosapp.model.Prioridad
import com.example.recordatoriosapp.model.Recordatorio
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface SyncResult {
    data object Success : SyncResult
    data object Offline : SyncResult
    data class RetryableError(val message: String) : SyncResult
    data class PermanentError(val message: String) : SyncResult
}

// Contrato del repositorio
interface RecordatoriosRepository {
    fun observarRecordatorios(): Flow<List<Recordatorio>>
    fun observarPorId(id: Long): Flow<Recordatorio?>
    fun observarPorEstado(completado: Boolean): Flow<List<Recordatorio>>
    suspend fun obtenerPorId(id: Long): Recordatorio?
    suspend fun guardar(recordatorio: Recordatorio)
    suspend fun actualizarCompletado(id: Long, completado: Boolean)
    suspend fun eliminar(recordatorio: Recordatorio)
    suspend fun sincronizar(): SyncResult
}

// Implementación Local-First: Room es la fuente de verdad y Firestore sincroniza por usuario (uid)
@OptIn(ExperimentalCoroutinesApi::class)
class RoomRecordatoriosRepository(
    private val reminderDao: ReminderDao,
    private val authRepository: AuthRepository,
    private val firestoreDataSource: FirestoreReminderDataSource
) : RecordatoriosRepository {

    private val syncMutex = Mutex()

    override fun observarRecordatorios(): Flow<List<Recordatorio>> =
        authRepository.observeAuthState().flatMapLatest { user ->
            if (user == null) {
                flowOf(emptyList())
            } else {
                reminderDao.observeAllByUser(user.uid).map { lista ->
                    lista.map { it.toDomain() }
                }
            }
        }

    override fun observarPorId(id: Long): Flow<Recordatorio?> =
        reminderDao.observeById(id.toString()).map { it?.toDomain() }

    override fun observarPorEstado(completado: Boolean): Flow<List<Recordatorio>> =
        observarRecordatorios().map { lista ->
            lista.filter { (it.estado is EstadoRecordatorio.Completado) == completado }
        }

    override suspend fun obtenerPorId(id: Long): Recordatorio? =
        reminderDao.findById(id.toString())?.toDomain()

    // 1. Guarda primero en Room asociado al uid actual como PENDING (funciona offline)
    override suspend fun guardar(recordatorio: Recordatorio) {
        val uid = authRepository.currentUid ?: return
        val entidad = recordatorio.toEntity().copy(
            userId = uid,
            updatedAt = System.currentTimeMillis(),
            syncStatus = SyncStatus.PENDING
        )
        reminderDao.save(entidad)
    }

    // 2. Actualiza en Room y marca como PENDING para sincronizar el cambio
    override suspend fun actualizarCompletado(id: Long, completado: Boolean) {
        val actual = reminderDao.findById(id.toString()) ?: return
        reminderDao.save(
            actual.copy(
                completed = completado,
                updatedAt = System.currentTimeMillis(),
                syncStatus = SyncStatus.PENDING
            )
        )
    }

    // 3. Marca como PENDING_DELETE en Room (desaparece al instante) e intenta borrar en Firestore
    override suspend fun eliminar(recordatorio: Recordatorio) {
        val uid = authRepository.currentUid ?: return
        val idStr = recordatorio.id.toString()
        reminderDao.markAsPendingDelete(idStr, System.currentTimeMillis())
        runCatching {
            firestoreDataSource.delete(uid, idStr)
            reminderDao.deleteById(idStr)
        }
    }

    // 4. Sincronización controlada con Mutex (evita ejecuciones simultáneas y duplicados)
    override suspend fun sincronizar(): SyncResult = syncMutex.withLock {
        val uid = authRepository.currentUid
            ?: return@withLock SyncResult.PermanentError("No hay una sesión activa.")

        try {
            // Paso A: Subir cambios locales pendientes (PENDING y PENDING_DELETE)
            val pendientes = reminderDao.findPendingSyncByUser(uid)
            for (entidad in pendientes) {
                if (entidad.syncStatus == SyncStatus.PENDING_DELETE) {
                    firestoreDataSource.delete(uid, entidad.id)
                    reminderDao.deleteById(entidad.id)
                } else {
                    firestoreDataSource.upsert(uid, entidad)
                    reminderDao.save(
                        entidad.copy(
                            remoteId = entidad.id,
                            syncStatus = SyncStatus.SYNCED
                        )
                    )
                }
            }

            // Paso B: Descargar cambios remotos desde users/{uid}/reminders
            val remotos = firestoreDataSource.getAll(uid)
            for (remoto in remotos) {
                val local = reminderDao.findById(remoto.id)
                if (local == null || local.syncStatus == SyncStatus.SYNCED) {
                    reminderDao.save(remoto)
                }
            }

            SyncResult.Success
        } catch (e: FirebaseFirestoreException) {
            when (e.code) {
                FirebaseFirestoreException.Code.UNAVAILABLE -> SyncResult.Offline
                FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
                    SyncResult.RetryableError("Tiempo de espera agotado. Tus datos locales siguen seguros.")
                FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                    SyncResult.PermanentError("Sin permisos para acceder a estos datos en Firestore.")
                else ->
                    SyncResult.RetryableError("Error de Firestore (${e.code}). Se reintentará más tarde.")
            }
        } catch (e: Exception) {
            SyncResult.RetryableError("Error al sincronizar: ${e.localizedMessage ?: "desconocido"}")
        }
    }
}

// --- Mapeadores explícitos entre Room (Entity) y Dominio (Recordatorio) ---

fun ReminderEntity.toDomain(): Recordatorio = Recordatorio(
    id = id.toLongOrNull() ?: id.hashCode().toLong(),
    titulo = title,
    descripcion = description,
    categoria = category,
    prioridad = when (priority) {
        ReminderPriority.HIGH -> Prioridad.Alta
        ReminderPriority.MEDIUM -> Prioridad.Media
        ReminderPriority.LOW -> Prioridad.Baja
    },
    estado = if (completed) EstadoRecordatorio.Completado else EstadoRecordatorio.Pendiente
)

fun Recordatorio.toEntity(): ReminderEntity = ReminderEntity(
    id = id.toString(),
    title = titulo,
    description = descripcion,
    category = categoria,
    priority = when (prioridad) {
        Prioridad.Alta -> ReminderPriority.HIGH
        Prioridad.Media -> ReminderPriority.MEDIUM
        Prioridad.Baja -> ReminderPriority.LOW
    },
    completed = estado is EstadoRecordatorio.Completado
)