package com.example.data

import android.content.Context
import android.util.Log
import com.example.core.FirestoreDatabase
import com.example.core.OperationType
import com.example.core.TextNormalizer
import com.example.core.describeFirestoreError
import com.example.core.handleFirestoreError
import com.example.core.toFirestoreErrorDetails
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.tasks.await
import java.io.IOException

class ShivamOrderRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(FirestoreDatabase.get(context))

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException(
                "User must be signed in with Google before accessing Firestore. [Auth] currentUser=null"
            )
    }

    /** Wraps a Firestore failure so the friendly message (with diagnostics) reaches the UI. */
    private fun <T> firestoreFailure(
        error: Throwable,
        operationType: OperationType,
        path: String
    ): Result<T> {
        val report = describeFirestoreError(error, operationType, path)
        return Result.failure(IllegalStateException(report.userMessage, error))
    }

    private fun extractFirestoreError(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()


    private fun isTransientFirestoreError(error: Throwable): Boolean {
        val root = extractFirestoreError(error) ?: error
        if (root is CancellationException) return false
        if (root is IOException) return true
        val fs = root as? FirebaseFirestoreException ?: return false
        return when (fs.code) {
            FirebaseFirestoreException.Code.UNAVAILABLE,
            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED,
            FirebaseFirestoreException.Code.ABORTED,
            FirebaseFirestoreException.Code.INTERNAL,
            FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED,
            FirebaseFirestoreException.Code.CANCELLED -> true
            else -> false
        }
    }

    private fun <T> Flow<T>.retryFirestoreSnapshot(
        operationType: OperationType,
        path: String,
        uidProvider: () -> String?
    ): Flow<T> = this.retryWhen { cause, attempt ->
        val root = extractFirestoreError(cause) ?: cause
        if (root is CancellationException) return@retryWhen false
        val transient = isTransientFirestoreError(root)
        val uid = uidProvider()
        if (!transient) {
            val exceptionToLog = (root as? Exception) ?: Exception(root)
            if (uid != null && auth.currentUser?.uid == uid) {
                handleFirestoreError(exceptionToLog, operationType, path)
            }
            return@retryWhen false
        }
        // Transient: backoff and resubscribe without terminating the stream.
        val backoffMs = (500L * (attempt + 1)).coerceAtMost(5000L)
        Log.w("ShivamOrderRepo", "Transient Firestore error for $path (${root.message}); retrying in ${backoffMs}ms", root)
        delay(backoffMs)
        true
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Mismatched user session." }
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .retryFirestoreSnapshot(OperationType.GET, path) { auth.currentUser?.uid?.takeIf { it == uid } }
        )
    }

    fun observeWorkspaces(userId: String): Flow<List<Workspace>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Mismatched user session." }
        val path = "workspaces"
        emitAll(
            db.collection("workspaces")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(Workspace::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .retryFirestoreSnapshot(OperationType.LIST, path) { auth.currentUser?.uid?.takeIf { it == uid } }
        )
    }

    fun observeCompanyMappings(workspaceId: String, userId: String): Flow<List<CompanyMapping>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Mismatched user session." }
        val path = "workspaces/$workspaceId/company_mappings"
        emitAll(
            db.collection("workspaces").document(workspaceId)
                .collection("company_mappings")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(CompanyMapping::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.companyName.lowercase() }
                }
                .retryFirestoreSnapshot(OperationType.LIST, path) { auth.currentUser?.uid?.takeIf { it == uid } }
        )
    }

    fun observePendingOrderItems(workspaceId: String, userId: String): Flow<List<PendingOrderItem>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Mismatched user session." }
        val path = "workspaces/$workspaceId/order_items"
        emitAll(
            db.collection("workspaces").document(workspaceId)
                .collection("order_items")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(PendingOrderItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .retryFirestoreSnapshot(OperationType.LIST, path) { auth.currentUser?.uid?.takeIf { it == uid } }
        )
    }

    fun observeActivityLogs(workspaceId: String, userId: String): Flow<List<OrderActivityLog>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Mismatched user session." }
        val path = "workspaces/$workspaceId/activity_logs"
        emitAll(
            db.collection("workspaces").document(workspaceId)
                .collection("activity_logs")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(OrderActivityLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                        .take(100)
                }
                .retryFirestoreSnapshot(OperationType.LIST, path) { auth.currentUser?.uid?.takeIf { it == uid } }
        )
    }

    fun observeProductMemory(workspaceId: String, userId: String): Flow<List<ProductMemory>> = flow {
        val uid = requireUserId()
        check(uid == userId) { "Mismatched user session." }
        val path = "workspaces/$workspaceId/product_memory"
        emitAll(
            db.collection("workspaces").document(workspaceId)
                .collection("product_memory")
                .whereArrayContains("memberUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(ProductMemory::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt?.seconds ?: (it.createdAt?.seconds ?: 0L) }
                        .take(60)
                }
                .retryFirestoreSnapshot(OperationType.LIST, path) { auth.currentUser?.uid?.takeIf { it == uid } }
        )
    }

    suspend fun ensureUserProfile(displayName: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid"
        return try {
            val safeName = TextNormalizer.normalizeDisplay(displayName.ifBlank { "Team Member" }, 80)
            val docRef = db.collection("users").document(uid)
            val existing = docRef.get().await()
            if (!existing.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to safeName,
                    "preferredLocale" to "hi-IN",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            } else {
                docRef.update(
                    mapOf(
                        "displayName" to safeName,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return firestoreFailure(e, OperationType.WRITE, path)
        }
    }

    suspend fun updatePreferredLocale(locale: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val safeLocale = if (locale in listOf("hi-IN", "gu-IN", "en-IN")) locale else "hi-IN"
        val path = "users/$uid"
        return try {
            db.collection("users").document(uid).update(
                mapOf(
                    "preferredLocale" to safeLocale,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return firestoreFailure(e, OperationType.UPDATE, path)
        }
    }

    suspend fun setActiveWorkspace(workspaceId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid"
        return try {
            db.collection("users").document(uid).update(
                mapOf(
                    "activeWorkspaceId" to workspaceId,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return firestoreFailure(e, OperationType.UPDATE, path)
        }
    }

    suspend fun createWorkspace(shopName: String, ownerName: String): Result<Workspace> {
        var path = "workspaces"
        return try {
            val uid = requireUserId()
            val cleanShop = TextNormalizer.normalizeDisplay(shopName.ifBlank { "SHIVAM Wholesale" }, 80)
            val cleanOwner = TextNormalizer.normalizeDisplay(ownerName.ifBlank { "Owner" }, 80)
            val workspaceId = TextNormalizer.generateWorkspaceId()
            path = "workspaces/$workspaceId"

            val wsRef = db.collection("workspaces").document(workspaceId)
            val userRef = db.collection("users").document(uid)

            // Generate a unique 6-character join code. This is the ONLY place code is created.
            // The code is saved in /join_codes/{code} and also on /workspaces/{workspaceId}.joinCode
            // so owner can always see/share it and staff can join by exact code lookup.
            var joinCode = ""
            var codeRef = db.collection("join_codes").document("TEMP")
            var reserved = false
            repeat(8) { attempt ->
                val candidate = TextNormalizer.generateJoinCode()
                val candidateRef = db.collection("join_codes").document(candidate)
                val exists = try {
                    candidateRef.get().await().exists()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    throw IllegalStateException(
                        "Shop Code uniqueness check failed. ${e.toFirestoreErrorDetails().format()}",
                        e
                    )
                }
                if (!exists) {
                    joinCode = candidate
                    codeRef = candidateRef
                    reserved = true
                    return@repeat
                }
                Log.w("ShivamOrderRepo", "Join code collision on attempt ${attempt + 1}, retrying...")
            }
            if (!reserved || joinCode.isBlank()) {
                throw IllegalStateException("Could not generate a unique 6-character Shop Code. Please try again.")
            }

            val batch = db.batch()
            batch.set(
                wsRef,
                mapOf(
                    "name" to cleanShop,
                    "joinCode" to joinCode,
                    "ownerId" to uid,
                    "ownerName" to cleanOwner,
                    "memberUids" to listOf(uid),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(
                codeRef,
                mapOf(
                    "workspaceId" to workspaceId,
                    "workspaceName" to cleanShop,
                    "ownerId" to uid,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            val userExists = try {
                userRef.get().await().exists()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                throw IllegalStateException(
                    "Owner profile lookup failed. ${e.toFirestoreErrorDetails().format()}",
                    e
                )
            }
            if (userExists) {
                batch.update(
                    userRef,
                    mapOf(
                        "activeWorkspaceId" to workspaceId,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.set(
                    userRef,
                    mapOf(
                        "userId" to uid,
                        "displayName" to cleanOwner,
                        "activeWorkspaceId" to workspaceId,
                        "preferredLocale" to "hi-IN",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()

            Result.success(
                Workspace(
                    id = workspaceId,
                    name = cleanShop,
                    joinCode = joinCode,
                    ownerId = uid,
                    ownerName = cleanOwner,
                    memberUids = listOf(uid)
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val report = describeFirestoreError(e, OperationType.CREATE, path)
            val message = if (report.details.isOffline) {
                "Shop create nahi ho paya kyunki internet/Firestore offline hai. Internet on karke dobara try karo. " +
                    "(Shop Code tabhi banega jab shop Firestore me save ho jayegi.)\n${report.details.format()}"
            } else {
                report.userMessage
            }
            return Result.failure(IllegalStateException(message, e))
        }
    }

    suspend fun joinWorkspaceByCode(rawCode: String, memberName: String): Result<String> {
        val code = rawCode.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")
        if (code.length != 6) {
            return Result.failure(IllegalArgumentException("Please enter a valid 6-character Shop Code."))
        }
        var path = "join_codes/$code"
        return try {
            val uid = requireUserId()
            val codeSnap = try {
                db.collection("join_codes").document(code).get().await()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                throw IllegalStateException(
                    "Shop Code lookup failed. ${e.toFirestoreErrorDetails().format()}",
                    e
                )
            }
            if (!codeSnap.exists()) {
                return Result.failure(IllegalArgumentException("Shop Code '$code' not found. Please check with the owner."))
            }
            val workspaceId = codeSnap.getString("workspaceId").orEmpty()
            val workspaceName = codeSnap.getString("workspaceName").orEmpty().ifBlank { "SHIVAM Shop" }
            if (workspaceId.isBlank()) {
                return Result.failure(IllegalStateException("Invalid join code configuration."))
            }

            path = "workspaces/$workspaceId"
            val wsRef = db.collection("workspaces").document(workspaceId)
            try {
                wsRef.update(
                    mapOf(
                        "memberUids" to FieldValue.arrayUnion(uid),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } catch (joinError: FirebaseFirestoreException) {
                // If user is already a member, verify read access cleanly
                val checkSnap = wsRef.get().await()
                val members = (checkSnap.get("memberUids") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
                if (uid !in members) throw joinError
            }

            val userRef = db.collection("users").document(uid)
            val userExists = userRef.get().await().exists()
            if (userExists) {
                userRef.update(
                    mapOf(
                        "activeWorkspaceId" to workspaceId,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                userRef.set(
                    mapOf(
                        "userId" to uid,
                        "displayName" to TextNormalizer.normalizeDisplay(memberName.ifBlank { "Team Member" }, 80),
                        "activeWorkspaceId" to workspaceId,
                        "preferredLocale" to "hi-IN",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            Result.success(workspaceName)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val report = describeFirestoreError(e, OperationType.WRITE, path)
            val message = if (report.details.isOffline) {
                "Shop join nahi ho paya kyunki internet/Firestore offline hai. Internet on karke dobara code try karo.\n" +
                    report.details.format()
            } else {
                report.userMessage
            }
            return Result.failure(IllegalStateException(message, e))
        }
    }

    /**
     * Propagates updated team memberUids onto existing subcollection documents so newly
     * joined staff members immediately see all prior mappings and pending orders.
     */
    suspend fun syncMemberUidsAcrossSubcollections(
        workspace: Workspace,
        mappings: List<CompanyMapping>,
        orders: List<PendingOrderItem>,
        logs: List<OrderActivityLog>
    ): Result<Unit> {
        val targetMembers = workspace.memberUids.distinct().take(20)
        if (targetMembers.isEmpty() || workspace.id.isBlank()) return Result.success(Unit)
        val path = "workspaces/${workspace.id}"
        return try {
            requireUserId()
            val batch = db.batch()
            var ops = 0
            val wsRef = db.collection("workspaces").document(workspace.id)

            mappings.filter { !it.memberUids.containsAll(targetMembers) }.take(150).forEach { m ->
                batch.update(
                    wsRef.collection("company_mappings").document(m.id),
                    mapOf("memberUids" to targetMembers, "updatedAt" to FieldValue.serverTimestamp())
                )
                ops++
            }
            orders.filter { !it.memberUids.containsAll(targetMembers) }.take(200).forEach { o ->
                batch.update(
                    wsRef.collection("order_items").document(o.id),
                    mapOf("memberUids" to targetMembers, "updatedAt" to FieldValue.serverTimestamp())
                )
                ops++
            }
            logs.filter { !it.memberUids.containsAll(targetMembers) }.take(80).forEach { l ->
                batch.update(
                    wsRef.collection("activity_logs").document(l.id),
                    mapOf("memberUids" to targetMembers)
                )
                ops++
            }
            if (ops > 0) {
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return firestoreFailure(e, OperationType.UPDATE, path)
        }
    }

    suspend fun saveCompanyMapping(
        workspace: Workspace,
        companyName: String,
        vendorName: String,
        actorName: String
    ): Result<CompanyMapping> {
        val cleanCompany = TextNormalizer.normalizeDisplay(companyName, 80)
        val cleanVendor = TextNormalizer.normalizeDisplay(vendorName, 80)
        if (cleanCompany.isBlank() || cleanVendor.isBlank()) {
            return Result.failure(IllegalArgumentException("Company and Vendor names are required."))
        }
        val companyKey = TextNormalizer.toFirestoreKey(cleanCompany, 80)
        val vendorKey = TextNormalizer.toFirestoreKey(cleanVendor, 80)
        val path = "workspaces/${workspace.id}/company_mappings/$companyKey"

        return try {
            val uid = requireUserId()
            val cleanActor = TextNormalizer.normalizeDisplay(actorName.ifBlank { "Team Member" }, 80)
            val members = (workspace.memberUids + uid).distinct().take(20)
            val wsRef = db.collection("workspaces").document(workspace.id)
            val mappingRef = wsRef.collection("company_mappings").document(companyKey)

            db.runTransaction { tx ->
                val snap = tx.get(mappingRef)
                if (snap.exists()) {
                    tx.update(
                        mappingRef,
                        mapOf(
                            "companyName" to cleanCompany,
                            "vendorName" to cleanVendor,
                            "vendorKey" to vendorKey,
                            "memberUids" to members,
                            "updatedByUid" to uid,
                            "updatedByName" to cleanActor,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    tx.set(
                        mappingRef,
                        mapOf(
                            "workspaceId" to workspace.id,
                            "companyName" to cleanCompany,
                            "companyKey" to companyKey,
                            "vendorName" to cleanVendor,
                            "vendorKey" to vendorKey,
                            "memberUids" to members,
                            "createdByUid" to uid,
                            "createdByName" to cleanActor,
                            "updatedByUid" to uid,
                            "updatedByName" to cleanActor,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }.await()

            logActivityInternal(
                workspaceId = workspace.id,
                actionType = "MAP_VENDOR",
                vendorName = cleanVendor,
                companyName = cleanCompany,
                summary = "Mapped $cleanCompany → $cleanVendor",
                actorUid = uid,
                actorName = cleanActor,
                memberUids = members
            )

            Result.success(
                CompanyMapping(
                    id = companyKey,
                    workspaceId = workspace.id,
                    companyName = cleanCompany,
                    companyKey = companyKey,
                    vendorName = cleanVendor,
                    vendorKey = vendorKey,
                    memberUids = members,
                    createdByUid = uid,
                    createdByName = cleanActor,
                    updatedByUid = uid,
                    updatedByName = cleanActor
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return firestoreFailure(e, OperationType.WRITE, path)
        }
    }

    suspend fun deleteCompanyMapping(workspaceId: String, mappingId: String): Result<Unit> {
        val path = "workspaces/$workspaceId/company_mappings/$mappingId"
        return try {
            requireUserId()
            db.collection("workspaces").document(workspaceId)
                .collection("company_mappings").document(mappingId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return firestoreFailure(e, OperationType.DELETE, path)
        }
    }

    /**
     * Persists a camera-scanned product: KB-size compressed image + AI-detected product
     * type linked to its vendor. Re-scanning the same brand+product UPDATES the existing
     * record (new photo/vendor) instead of duplicating it.
     */
    suspend fun saveProductMemory(
        workspace: Workspace,
        companyName: String,
        productName: String,
        productType: String,
        vendorName: String,
        imageBase64: String,
        actorName: String
    ): Result<ProductMemory> {
        val cleanCompany = TextNormalizer.normalizeDisplay(companyName, 80).ifBlank { "Unknown Brand" }
        val cleanProduct = TextNormalizer.normalizeDisplay(productName, 120).ifBlank { productType.ifBlank { "Product" } }
        val cleanType = TextNormalizer.normalizeDisplay(productType, 60).ifBlank { cleanProduct.take(60) }
        val cleanVendor = TextNormalizer.normalizeDisplay(vendorName, 80)
        val cleanImage = imageBase64.take(320_000)
        if (cleanVendor.isBlank() || cleanImage.isBlank()) {
            return Result.failure(IllegalArgumentException("Vendor name and product photo are required."))
        }
        val companyKey = TextNormalizer.toFirestoreKey(cleanCompany, 80)
        val productKey = TextNormalizer.toFirestoreKey(cleanProduct, 120)
        val vendorKey = TextNormalizer.toFirestoreKey(cleanVendor, 80)
        val docId = TextNormalizer.toFirestoreKey("${companyKey}_${productKey}", 120)
        val path = "workspaces/${workspace.id}/product_memory/$docId"

        return try {
            val uid = requireUserId()
            val cleanActor = TextNormalizer.normalizeDisplay(actorName.ifBlank { "Team Member" }, 80)
            val members = (workspace.memberUids + uid).distinct().take(20)
            val docRef = db.collection("workspaces").document(workspace.id)
                .collection("product_memory").document(docId)

            val existed = docRef.get().await().exists()
            if (existed) {
                docRef.update(
                    mapOf(
                        "companyName" to cleanCompany,
                        "companyKey" to companyKey,
                        "productName" to cleanProduct,
                        "productKey" to productKey,
                        "productType" to cleanType,
                        "vendorName" to cleanVendor,
                        "vendorKey" to vendorKey,
                        "imageBase64" to cleanImage,
                        "memberUids" to members,
                        "updatedByUid" to uid,
                        "updatedByName" to cleanActor,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "workspaceId" to workspace.id,
                        "companyName" to cleanCompany,
                        "companyKey" to companyKey,
                        "productName" to cleanProduct,
                        "productKey" to productKey,
                        "productType" to cleanType,
                        "vendorName" to cleanVendor,
                        "vendorKey" to vendorKey,
                        "imageBase64" to cleanImage,
                        "memberUids" to members,
                        "createdByUid" to uid,
                        "createdByName" to cleanActor,
                        "updatedByUid" to uid,
                        "updatedByName" to cleanActor,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            logActivityInternal(
                workspaceId = workspace.id,
                actionType = "SCAN_PRODUCT",
                vendorName = cleanVendor,
                companyName = cleanCompany,
                summary = "Scanned $cleanType → $cleanVendor",
                actorUid = uid,
                actorName = cleanActor,
                memberUids = members
            )

            Result.success(
                ProductMemory(
                    id = docId,
                    workspaceId = workspace.id,
                    companyName = cleanCompany,
                    companyKey = companyKey,
                    productName = cleanProduct,
                    productKey = productKey,
                    productType = cleanType,
                    vendorName = cleanVendor,
                    vendorKey = vendorKey,
                    imageBase64 = cleanImage,
                    memberUids = members,
                    createdByUid = uid,
                    createdByName = cleanActor,
                    updatedByUid = uid,
                    updatedByName = cleanActor
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return firestoreFailure(e, OperationType.WRITE, path)
        }
    }

    /**
     * Atomically adds or aggregates quantities for one or more products under a vendor.
     * Uses Firestore Transactions on deterministic product document IDs so 10 concurrent
     * users adding the same product sum quantities cleanly without race conditions, and
     * checks `lastSubmissionId` to block accidental duplicate submissions.
     */
    suspend fun addOrAggregateOrderItems(
        workspace: Workspace,
        vendorName: String,
        lines: List<ParsedOrderLine>,
        submissionId: String,
        actorName: String
    ): Result<Int> {
        val cleanVendor = TextNormalizer.normalizeDisplay(vendorName, 80)
        if (cleanVendor.isBlank() || lines.isEmpty()) {
            return Result.failure(IllegalArgumentException("Vendor and at least one product are required."))
        }
        val vendorKey = TextNormalizer.toFirestoreKey(cleanVendor, 80)
        val path = "workspaces/${workspace.id}/order_items"

        return try {
            val uid = requireUserId()
            val cleanActor = TextNormalizer.normalizeDisplay(actorName.ifBlank { "Team Member" }, 80)
            val members = (workspace.memberUids + uid).distinct().take(20)
            val wsRef = db.collection("workspaces").document(workspace.id)
            val ordersCol = wsRef.collection("order_items")

            // Pre-aggregate duplicates inside the same spoken utterance
            val mergedLines = linkedMapOf<String, Triple<ParsedOrderLine, String, String>>()
            for (line in lines) {
                val cName = TextNormalizer.normalizeDisplay(line.companyName, 80)
                val pName = TextNormalizer.normalizeDisplay(line.productName, 120)
                val unit = TextNormalizer.normalizeUnit(line.unit)
                val qty = line.quantity.coerceIn(1L, 1_000_000L)
                if (cName.isBlank() || pName.isBlank()) continue
                val cKey = TextNormalizer.toFirestoreKey(cName, 80)
                val pKey = TextNormalizer.toFirestoreKey(pName, 120)
                val docId = TextNormalizer.buildOrderItemDocId(vendorKey, cKey, pKey, unit)
                val existing = mergedLines[docId]
                if (existing != null) {
                    val sumQty = (existing.first.quantity + qty).coerceAtMost(1_000_000L)
                    mergedLines[docId] = Triple(existing.first.copy(quantity = sumQty), cKey, pKey)
                } else {
                    mergedLines[docId] = Triple(
                        ParsedOrderLine(cName, pName, qty, unit),
                        cKey,
                        pKey
                    )
                }
            }

            if (mergedLines.isEmpty()) {
                return Result.failure(IllegalArgumentException("No valid product entries found."))
            }

            val appliedCount = db.runTransaction { tx ->
                val refsAndSnaps = mergedLines.map { (docId, triple) ->
                    val ref = ordersCol.document(docId)
                    Triple(ref, tx.get(ref), triple)
                }
                var written = 0
                for ((ref, snap, triple) in refsAndSnaps) {
                    val (line, cKey, pKey) = triple
                    if (snap.exists()) {
                        val prevSubmission = snap.getString("lastSubmissionId").orEmpty()
                        if (prevSubmission == submissionId) {
                            continue // Idempotency guard: skip duplicate retry
                        }
                        val existingQty = (snap.getLong("quantity") ?: 0L).coerceAtLeast(0L)
                        val newQty = (existingQty + line.quantity).coerceIn(1L, 1_000_000L)
                        tx.update(
                            ref,
                            mapOf(
                                "vendorName" to cleanVendor,
                                "vendorKey" to vendorKey,
                                "companyName" to line.companyName,
                                "companyKey" to cKey,
                                "productName" to line.productName,
                                "productKey" to pKey,
                                "quantity" to newQty,
                                "unit" to line.unit,
                                "lastSubmissionId" to submissionId,
                                "memberUids" to members,
                                "lastUpdatedByUid" to uid,
                                "lastUpdatedByName" to cleanActor,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                        written++
                    } else {
                        tx.set(
                            ref,
                            mapOf(
                                "workspaceId" to workspace.id,
                                "vendorName" to cleanVendor,
                                "vendorKey" to vendorKey,
                                "companyName" to line.companyName,
                                "companyKey" to cKey,
                                "productName" to line.productName,
                                "productKey" to pKey,
                                "quantity" to line.quantity,
                                "unit" to line.unit,
                                "lastSubmissionId" to submissionId,
                                "memberUids" to members,
                                "createdByUid" to uid,
                                "createdByName" to cleanActor,
                                "lastUpdatedByUid" to uid,
                                "lastUpdatedByName" to cleanActor,
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                        written++
                    }
                }
                written
            }.await()

            if (appliedCount > 0) {
                val firstCompany = mergedLines.values.first().first.companyName
                val summary = mergedLines.values.joinToString(", ") { (line, _, _) ->
                    "${line.productName} +${line.quantity} ${line.unit}"
                }.take(240)
                logActivityInternal(
                    workspaceId = workspace.id,
                    actionType = "ADD",
                    vendorName = cleanVendor,
                    companyName = firstCompany,
                    summary = summary,
                    actorUid = uid,
                    actorName = cleanActor,
                    memberUids = members
                )
            }

            Result.success(appliedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return firestoreFailure(e, OperationType.WRITE, path)
        }
    }

    /**
     * Identity-safe edit: if product/unit changes the deterministic doc ID, performs a
     * transactional move/merge into the target doc (summing quantities on collision) and
     * deletes the old doc. Never silently overwrites another item's identity.
     */
    suspend fun updateOrderItem(
        workspace: Workspace,
        item: PendingOrderItem,
        newProductName: String,
        newQuantity: Long,
        newUnit: String,
        actorName: String
    ): Result<Unit> {
        val cleanProduct = TextNormalizer.normalizeDisplay(newProductName, 120)
        val cleanUnit = TextNormalizer.normalizeUnit(newUnit)
        val safeQty = newQuantity.coerceIn(1L, 1_000_000L)
        if (cleanProduct.isBlank() || item.id.isBlank()) {
            return Result.failure(IllegalArgumentException("Product name and valid quantity are required."))
        }
        val oldPath = "workspaces/${workspace.id}/order_items/${item.id}"
        return try {
            val uid = requireUserId()
            val cleanActor = TextNormalizer.normalizeDisplay(actorName.ifBlank { "Team Member" }, 80)
            val members = (workspace.memberUids + uid).distinct().take(20)
            val newProductKey = TextNormalizer.toFirestoreKey(cleanProduct, 120)
            val targetDocId = TextNormalizer.buildOrderItemDocId(item.vendorKey, item.companyKey, newProductKey, cleanUnit)
            val wsRef = db.collection("workspaces").document(workspace.id)
            val ordersCol = wsRef.collection("order_items")
            val oldRef = ordersCol.document(item.id)
            val targetRef = ordersCol.document(targetDocId)
            val submissionId = TextNormalizer.generateSubmissionId()

            if (targetDocId == item.id) {
                db.runTransaction { tx ->
                    val snap = tx.get(oldRef)
                    if (!snap.exists()) throw IllegalStateException("Order item no longer exists.")
                    tx.update(
                        oldRef,
                        mapOf(
                            "productName" to cleanProduct,
                            "productKey" to newProductKey,
                            "quantity" to safeQty,
                            "unit" to cleanUnit,
                            "lastSubmissionId" to submissionId,
                            "memberUids" to members,
                            "lastUpdatedByUid" to uid,
                            "lastUpdatedByName" to cleanActor,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }.await()
            } else {
                db.runTransaction { tx ->
                    val oldSnap = tx.get(oldRef)
                    val targetSnap = tx.get(targetRef)
                    if (!oldSnap.exists()) throw IllegalStateException("Order item no longer exists.")
                    val existingTargetQty = if (targetSnap.exists()) (targetSnap.getLong("quantity") ?: 0L) else 0L
                    val mergedQty = (existingTargetQty + safeQty).coerceIn(1L, 1_000_000L)
                    val base = mutableMapOf<String, Any>(
                        "workspaceId" to workspace.id,
                        "vendorName" to item.vendorName,
                        "vendorKey" to item.vendorKey,
                        "companyName" to item.companyName,
                        "companyKey" to item.companyKey,
                        "productName" to cleanProduct,
                        "productKey" to newProductKey,
                        "quantity" to mergedQty,
                        "unit" to cleanUnit,
                        "lastSubmissionId" to submissionId,
                        "memberUids" to members,
                        "createdByUid" to (if (targetSnap.exists()) targetSnap.getString("createdByUid").orEmpty().ifBlank { item.createdByUid } else item.createdByUid),
                        "createdByName" to (if (targetSnap.exists()) targetSnap.getString("createdByName").orEmpty().ifBlank { item.createdByName } else item.createdByName),
                        "lastUpdatedByUid" to uid,
                        "lastUpdatedByName" to cleanActor,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                    if (!targetSnap.exists()) {
                        base["createdAt"] = FieldValue.serverTimestamp()
                    } else {
                        // Preserve original creation timestamp when merging into an existing target.
                        targetSnap.getTimestamp("createdAt")?.let { base["createdAt"] = it }
                    }
                    tx.set(targetRef, base)
                    tx.delete(oldRef)
                }.await()
            }

            val mergeNote = if (targetDocId != item.id) " (merged/moved safely)" else ""
            logActivityInternal(
                workspaceId = workspace.id,
                actionType = "EDIT",
                vendorName = item.vendorName,
                companyName = item.companyName,
                summary = "Edited ${item.productName} → $cleanProduct $safeQty $cleanUnit$mergeNote",
                actorUid = uid,
                actorName = cleanActor,
                memberUids = members
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return firestoreFailure(e, OperationType.UPDATE, oldPath)
        }
    }

    suspend fun deleteOrderItem(
        workspace: Workspace,
        item: PendingOrderItem,
        actorName: String
    ): Result<Unit> {
        val path = "workspaces/${workspace.id}/order_items/${item.id}"
        return try {
            val uid = requireUserId()
            val cleanActor = TextNormalizer.normalizeDisplay(actorName.ifBlank { "Team Member" }, 80)
            val members = (workspace.memberUids + uid).distinct().take(20)
            db.collection("workspaces").document(workspace.id)
                .collection("order_items").document(item.id)
                .delete().await()

            logActivityInternal(
                workspaceId = workspace.id,
                actionType = "DELETE",
                vendorName = item.vendorName,
                companyName = item.companyName,
                summary = "Removed ${item.productName} (${item.quantity} ${item.unit})",
                actorUid = uid,
                actorName = cleanActor,
                memberUids = members
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return firestoreFailure(e, OperationType.DELETE, path)
        }
    }

    /**
     * Permanently clears ONLY the selected vendor's pending order items after user confirmation.
     * Leaves all other vendors' pending orders completely untouched.
     * Chunked commits + per-chunk retry; returns a detailed result so UI can report partial outcomes.
     */
    suspend fun clearVendorOrders(
        workspace: Workspace,
        vendorName: String,
        vendorItems: List<PendingOrderItem>,
        actorName: String
    ): Result<ClearVendorOrdersResult> {
        val validItems = vendorItems.filter { it.id.isNotBlank() }
        if (validItems.isEmpty()) return Result.success(ClearVendorOrdersResult(0, 0))
        val path = "workspaces/${workspace.id}/order_items"
        return try {
            val uid = requireUserId()
            val cleanActor = TextNormalizer.normalizeDisplay(actorName.ifBlank { "Team Member" }, 80)
            val cleanVendor = TextNormalizer.normalizeDisplay(vendorName, 80)
            val members = (workspace.memberUids + uid).distinct().take(20)
            val ordersCol = db.collection("workspaces").document(workspace.id).collection("order_items")

            var deleted = 0
            val failed = mutableListOf<String>()
            validItems.chunked(400).forEach { chunk ->
                var attempt = 0
                var committed = false
                while (attempt < 2 && !committed) {
                    attempt++
                    try {
                        val batch = db.batch()
                        chunk.forEach { item -> batch.delete(ordersCol.document(item.id)) }
                        batch.commit().await()
                        deleted += chunk.size
                        committed = true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (attempt >= 2 || !isTransientFirestoreError(e)) {
                            failed.addAll(chunk.map { it.id })
                            handleFirestoreError(e, OperationType.DELETE, path)
                            break
                        }
                        delay(600L * attempt)
                    }
                }
            }

            var logRecorded = false
            if (deleted > 0) {
                val summary = if (failed.isEmpty()) {
                    "ORDER GIVEN – Cleared $deleted pending item(s) for $cleanVendor"
                } else {
                    "ORDER GIVEN – Cleared $deleted/${validItems.size} item(s) for $cleanVendor (${failed.size} failed)"
                }
                logActivityInternal(
                    workspaceId = workspace.id,
                    actionType = "CLEAR_VENDOR",
                    vendorName = cleanVendor,
                    companyName = "",
                    summary = summary,
                    actorUid = uid,
                    actorName = cleanActor,
                    memberUids = members
                )
                logRecorded = true
            }

            Result.success(
                ClearVendorOrdersResult(
                    requestedCount = validItems.size,
                    deletedCount = deleted,
                    failedIds = failed,
                    logRecorded = logRecorded
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return firestoreFailure(e, OperationType.DELETE, path)
        }
    }

    private suspend fun logActivityInternal(
        workspaceId: String,
        actionType: String,
        vendorName: String,
        companyName: String,
        summary: String,
        actorUid: String,
        actorName: String,
        memberUids: List<String>
    ) {
        val logRef = db.collection("workspaces").document(workspaceId)
            .collection("activity_logs").document()
        try {
            logRef.set(
                mapOf(
                    "workspaceId" to workspaceId,
                    "actionType" to actionType,
                    "vendorName" to vendorName.take(80),
                    "companyName" to companyName.take(80),
                    "summary" to summary.take(240),
                    "actorUid" to actorUid,
                    "actorName" to actorName.take(80),
                    "memberUids" to memberUids.take(20),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Activity log failure must never block core order persistence
            handleFirestoreError(e, OperationType.CREATE, logRef.path)
        }
    }
}
