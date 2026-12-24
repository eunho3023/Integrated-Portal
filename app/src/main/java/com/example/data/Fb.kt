package com.example.data

import com.example.BuildConfig
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase

/** Firebase 연결을 한곳에서 만듭니다. 웹(web/js/db.js)과 같은 프로젝트를 씁니다. */
object Fb {
    private const val URL = "https://integrated-portal-ea306-default-rtdb.firebaseio.com/"
    private const val EMULATOR_URL = "https://demo-portal-default-rtdb.firebaseio.com/"
    private const val EMULATOR_HOST = "10.0.2.2" // 안드로이드 가상 기기에서 본 내 컴퓨터

    val auth: FirebaseAuth by lazy {
        FirebaseAuth.getInstance().also { if (BuildConfig.FIREBASE_EMULATOR) it.useEmulator(EMULATOR_HOST, 9099) }
    }

    val db: FirebaseDatabase by lazy {
        FirebaseDatabase.getInstance(if (BuildConfig.FIREBASE_EMULATOR) EMULATOR_URL else URL).also {
            if (BuildConfig.FIREBASE_EMULATOR) it.useEmulator(EMULATOR_HOST, 9000)
            // 인터넷이 끊긴 동안 쓴 내용을 보관했다가 다시 연결되면 보냅니다.
            it.setPersistenceEnabled(true)
        }
    }

    val root: DatabaseReference get() = db.reference
}
