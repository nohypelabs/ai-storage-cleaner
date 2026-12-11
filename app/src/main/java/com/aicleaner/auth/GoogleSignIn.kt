package com.aicleaner.auth

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/**
 * Tampilkan pemilih akun Google dan kembalikan ID token untuk diverifikasi server.
 * [serverClientId] adalah client ID OAuth tipe Web (sama dengan GOOGLE_CLIENT_ID di server).
 * Melempar GetCredentialException kalau user batal atau Google menolak.
 */
suspend fun requestGoogleIdToken(activity: Activity, serverClientId: String): String {
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(GetSignInWithGoogleOption.Builder(serverClientId).build())
        .build()

    val credential = CredentialManager.create(activity).getCredential(activity, request).credential
    if (credential is CustomCredential &&
        credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
    ) {
        return GoogleIdTokenCredential.createFrom(credential.data).idToken
    }
    throw IllegalStateException("Unexpected credential type: ${credential.type}")
}
