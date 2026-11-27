package com.maarifa.app.data.repository

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.maarifa.app.data.model.AccountStatus
import com.maarifa.app.data.model.AuthProvider
import com.maarifa.app.data.model.Teacher
import com.maarifa.app.data.model.TeacherVerificationStatus
import com.maarifa.app.data.model.User
import com.maarifa.app.data.model.UserRole
import com.maarifa.app.data.remote.FirebaseAuthService
import com.maarifa.app.util.FirestorePaths
import com.maarifa.app.util.Resource
import kotlinx.coroutines.tasks.await

class AuthRepository(
    private val authService: FirebaseAuthService,
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    val currentUserId get() = authService.currentUserId
    val isSignedIn get() = authService.isSignedIn

    fun signOut() = authService.signOut()

    suspend fun sendEmailVerification(): Resource<Unit> = try {
        val currentUser = FirebaseAuth.getInstance().currentUser
            ?: throw Exception("Hakuna mtumiaji aliyepingia")
        currentUser.sendEmailVerification().await()
        Resource.Success(Unit)
    } catch (e: Exception) {
        Resource.Error(e.message ?: "Kutuma email ya uhakiki kumeshindikana", e)
    }

    suspend fun checkIsEmailVerified(): Resource<Boolean> = try {
        val currentUser = FirebaseAuth.getInstance().currentUser
            ?: throw Exception("Hakuna mtumiaji aliyepingia")
        currentUser.reload().await()
        currentUser.getIdToken(true).await()
        Resource.Success(currentUser.isEmailVerified)
    } catch (e: Exception) {
        Resource.Error(e.message ?: "Kuangalia uthibitisho kumeshindikana", e)
    }

    suspend fun signInWithEmail(email: String, password: String): Resource<String> = try {
        val result = authService.signInWithEmail(email, password)
        Resource.Success(result.user?.uid.orEmpty())
    } catch (e: Exception) {
        Resource.Error(e.message ?: "Sign-in failed", e)
    }

    suspend fun signInWithPhone(phoneNumber: String, password: String): Resource<String> = try {
        // Iliyorekebishwa: Itumie method ya simu au login inayostahili badala ya signInWithEmail
        val result = authService.signInWithEmail(phoneNumber, password) 
        Resource.Success(result.user?.uid.orEmpty())
    } catch (e: Exception) {
        Resource.Error(e.message ?: "Phone sign-in failed", e)
    }

    suspend fun registerWithEmail(email: String, password: String): Resource<String> = try {
        val result = authService.registerWithEmail(email, password)
        val uid = result.user?.uid.orEmpty()
        Resource.Success(uid)
    } catch (e: Exception) {
        Resource.Error(e.message ?: "Registration failed", e)
    }

    suspend fun signInWithGoogle(idToken: String): Resource<String> = try {
        val result = authService.signInWithGoogleIdToken(idToken)
        Resource.Success(result.user?.uid.orEmpty())
    } catch (e: Exception) {
        Resource.Error(e.message ?: "Google sign-in failed", e)
    }

    suspend fun confirmOtp(verificationId: String, code: String): Resource<String> = try {
        val result = authService.confirmOtp(verificationId, code)
        Resource.Success(result.user?.uid.orEmpty())
    } catch (e: Exception) {
        Resource.Error(e.message ?: "OTP verification failed", e)
    }

    suspend fun createUserProfile(
        uid: String,
        fullName: String,
        phoneNumber: String,
        email: String,
        provider: AuthProvider,
        role: UserRole,
        region: String,
        schoolName: String?,
        formClass: String? = null
    ): Resource<Unit> = try {
        val user = User(
            userId = uid,
            fullName = fullName,
            phoneNumber = phoneNumber,
            email = email,
            authProvider = provider.name,
            role = role.name,
            region = region,
            schoolName = schoolName.orEmpty(),
            formClass = if (role == UserRole.STUDENT) formClass.orEmpty() else "",
            status = AccountStatus.ACTIVE.name,
            isPremium = false,
            premiumExpiresAt = null,
            isVerifiedTeacher = false,
            teacherVerificationStatus = if (role == UserRole.TEACHER) {
                TeacherVerificationStatus.PENDING.name
            } else {
                "NOT_APPLICABLE"
            }
        )
        // 1. Hifadhi User Profile
        firestore.collection(FirestorePaths.USERS).document(uid).set(user).await()

        // 2. Kama ni Mwalimu, hifadhi document kwenye collection ya Teachers ikiwa na taarifa kamili
        if (role == UserRole.TEACHER) {
            val teacherMap = hashMapOf(
                "teacherId" to uid,
                "userId" to uid,
                "fullName" to fullName,
                "email" to email,
                "phoneNumber" to phoneNumber,
                "verificationStatus" to TeacherVerificationStatus.PENDING.name,
                "subjectsTaught" to emptyList<String>(),
                "experienceYears" to 0,
                "verificationNotice" to "",
                "totalUploads" to 0,
                "totalReaders" to 0,
                "engagementScore" to 0.0,
                "earningsBalanceTzs" to 0,
                "createdAt" to com.google.firebase.Timestamp.now(),
                "updatedAt" to com.google.firebase.Timestamp.now()
            )
            firestore.collection(FirestorePaths.TEACHERS).document(uid).set(teacherMap).await()
        }
        Resource.Success(Unit)
    } catch (e: Exception) {
        Resource.Error(e.message ?: "Could not create profile", e)
    }

    suspend fun fetchUserProfile(uid: String): Resource<User> = try {
        val snap = firestore.collection(FirestorePaths.USERS).document(uid).get().await()
        if (snap.exists()) {
            val user = snap.toObject(User::class.java)
            if (user != null) {
                Resource.Success(user)
            } else {
                Resource.Error("Profile format is invalid")
            }
        } else {
            Resource.Error("Profile not found")
        }
    } catch (e: Exception) {
        Resource.Error(e.message ?: "Could not load profile", e)
    }
}
