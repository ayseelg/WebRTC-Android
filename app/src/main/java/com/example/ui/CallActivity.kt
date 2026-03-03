package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.webrtc.R
import com.example.webrtc.signaling.FirebaseSignalingClient
import com.example.webrtc.webrtc.WebRTCClient
import com.google.firebase.database.*
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.SessionDescription

class CallActivity : AppCompatActivity() {

    companion object {
        private const val PERMISSION_REQUEST_CODE = 100
        private val REQUIRED_PERMISSIONS = arrayOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO
        )
    }

    private lateinit var localView: org.webrtc.SurfaceViewRenderer
    private lateinit var remoteView: org.webrtc.SurfaceViewRenderer
    private lateinit var eglBase: EglBase
    private lateinit var webRTCClient: WebRTCClient
    private lateinit var signalingClient: FirebaseSignalingClient

    private lateinit var btnMic: ImageButton
    private lateinit var btnCamera: ImageButton
    private lateinit var btnEndCall: ImageButton

    private lateinit var incomingCallLayout: LinearLayout
    private lateinit var tvCallerName: TextView
    private lateinit var btnAccept: Button
    private lateinit var btnReject: Button
    private lateinit var controlsLayout: LinearLayout

    private var isVideoEnabled = true
    private var isAudioEnabled = true
    private var isInitiator = false
    private lateinit var otherUserId: String
    private var callAccepted = false
    private var pendingAcceptCall = false
    private lateinit var database: DatabaseReference
    private lateinit var currentUserId: String
    private lateinit var callId: String
    private var callStateListener: ValueEventListener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_call)

        otherUserId = intent.getStringExtra("otherUserId") ?: ""
        isInitiator = intent.getBooleanExtra("isInitiator", false)

        database = FirebaseDatabase.getInstance().getReference()

        localView = findViewById(R.id.localView)
        remoteView = findViewById(R.id.remoteView)
        btnMic = findViewById(R.id.btnMic)
        btnCamera = findViewById(R.id.btnCamera)
        btnEndCall = findViewById(R.id.btnEndCall)
        incomingCallLayout = findViewById(R.id.incomingCallLayout)
        tvCallerName = findViewById(R.id.tvCallerName)
        btnAccept = findViewById(R.id.btnAccept)
        btnReject = findViewById(R.id.btnReject)
        controlsLayout = findViewById(R.id.controlsLayout)

        eglBase = EglBase.create()

        localView.init(eglBase.eglBaseContext, null)
        localView.setEnableHardwareScaler(true)
        localView.setMirror(true)

        remoteView.init(eglBase.eglBaseContext, null)
        remoteView.setEnableHardwareScaler(true)
        remoteView.setMirror(false)

        localView.visibility = View.GONE
        remoteView.visibility = View.GONE

        val sharedPreferences = getSharedPreferences("WebRTCPrefs", MODE_PRIVATE)
        currentUserId = sharedPreferences.getString("userId", "") ?: ""

        callId = if (currentUserId < otherUserId) {
            "${currentUserId}_${otherUserId}"
        } else {
            "${otherUserId}_${currentUserId}"
        }

        setupButtonListeners()

        if (isInitiator) {
            Log.d("CallActivity", ">>> ARAYAN TARAF - Arama başlatılıyor <<<")
            incomingCallLayout.visibility = View.GONE
            controlsLayout.visibility = View.VISIBLE
            localView.visibility = View.VISIBLE
            remoteView.visibility = View.VISIBLE

            if (!checkPermissions()) {
                requestPermissions()
                return
            }

            Log.d("CallActivity", "İzinler mevcut, Firebase'e yazılıyor...")
            val callData = mapOf(
                "callerId" to currentUserId,
                "receiverId" to otherUserId,
                "status" to "ringing",
                "timestamp" to ServerValue.TIMESTAMP
            )
            database.child("activeCalls").child(callId).setValue(callData)
                .addOnSuccessListener {
                    Log.d("CallActivity", ">>> Arama durumu Firebase'e yazıldı <<<")
                    listenForCallStatus()
                    startWebRTCCall()
                }
                .addOnFailureListener { e ->
                    Log.e("CallActivity", "Firebase yazma hatası: ${e.message}")
                }

        } else {
            Log.d("CallActivity", ">>> ARANAN TARAF - Gelen arama gösteriliyor <<<")
            controlsLayout.visibility = View.GONE
            incomingCallLayout.visibility = View.VISIBLE
            incomingCallLayout.bringToFront()

            database.child("users").child(otherUserId).child("name").get()
                .addOnSuccessListener { snapshot ->
                    val callerName = snapshot.getValue(String::class.java) ?: "Bilinmeyen"
                    tvCallerName.text = "$callerName sizi arıyor..."
                }
        }
    }

    private fun listenForCallStatus() {
        callStateListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val status = snapshot.child("status").getValue(String::class.java)
                Log.d("CallActivity", "Call status changed: $status")
                when (status) {
                    "accepted" -> {
                        if (isInitiator && !callAccepted) {
                            callAccepted = true
                            Log.d("CallActivity", "Aranan taraf aramayı kabul etti")
                        }
                    }
                    "rejected" -> {
                        runOnUiThread { finish() }
                    }
                }
            }
            override fun onCancelled(error: DatabaseError) {
                Log.e("CallActivity", "Call status listener error: ${error.message}")
            }
        }
        database.child("activeCalls").child(callId).child("status")
            .addValueEventListener(callStateListener!!)
    }

    private fun startWebRTCCall() {
        Log.d("CallActivity", "========== Starting WebRTC call ==========")
        callAccepted = true

        runOnUiThread {
            incomingCallLayout.visibility = View.GONE
            controlsLayout.visibility = View.VISIBLE
            localView.visibility = View.VISIBLE
            remoteView.visibility = View.VISIBLE

            localView.post {
                initializeWebRTC()
            }
        }
    }

    private fun initializeWebRTC() {
        Log.d("CallActivity", "Initializing WebRTC components")

        try {
            webRTCClient = WebRTCClient(
                context = this,
                eglBase = eglBase,
                localView = localView,
                remoteView = remoteView,
                onIceCandidateGenerated = { candidate ->
                    Log.d("CallActivity", "Local ICE candidate generated, sending")
                    if (::signalingClient.isInitialized) {
                        signalingClient.sendIceCandidate(candidate)
                    }
                }
            )
        } catch (e: Exception) {
            Log.e("CallActivity", "FATAL: WebRTCClient creation failed!", e)
            Toast.makeText(this, "Hata: ${e.message}", Toast.LENGTH_LONG).show()
            return
        }

        val iceServers = listOf(
            // STUN servers
            org.webrtc.PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            org.webrtc.PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
            // Free TURN servers from metered.ca
            org.webrtc.PeerConnection.IceServer.builder("turn:openrelay.metered.ca:80")
                .setUsername("")
                .setPassword("")
                .createIceServer(),
            org.webrtc.PeerConnection.IceServer.builder("turn:openrelay.metered.ca:443")
                .setUsername("")
                .setPassword("")
                .createIceServer(),
            org.webrtc.PeerConnection.IceServer.builder("turn:openrelay.metered.ca:443?transport=tcp")
                .setUsername("")
                .setPassword("")
                .createIceServer()
        )
        webRTCClient.initPeerConnection(iceServers)

        signalingClient = FirebaseSignalingClient(
            callId = callId,
            isInitiator = isInitiator,
            onRemoteSessionReceived = { sessionDescription ->
                Log.d("CallActivity", "Remote session received: ${sessionDescription.type}")

                if (sessionDescription.type == SessionDescription.Type.OFFER && isInitiator) {
                    Log.d("CallActivity", "Kendi OFFER'ımızı aldık, yoksayılıyor")
                    return@FirebaseSignalingClient
                }

                webRTCClient.setRemoteDescription(sessionDescription)

                if (sessionDescription.type == SessionDescription.Type.OFFER && !isInitiator) {
                    Log.d("CallActivity", "OFFER alındı, ANSWER oluşturuluyor...")
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        webRTCClient.createAnswer { answer ->
                            Log.d("CallActivity", "ANSWER gönderiliyor...")
                            signalingClient.sendAnswer(answer)
                        }
                    }, 500)
                } else if (sessionDescription.type == SessionDescription.Type.ANSWER && isInitiator) {
                    Log.d("CallActivity", "ANSWER alındı (arayan taraf)")
                }
            },
            onIceCandidateReceived = { candidate ->
                Log.d("CallActivity", "Remote ICE candidate received: ${candidate.sdpMid}")
                webRTCClient.addIceCandidate(candidate)
            }
        )

        signalingClient.listenForRemoteSession()
        makeLocalViewDraggable()

        if (isInitiator) {
            Log.d("CallActivity", "OFFER oluşturuluyor ve gönderiliyor...")
            webRTCClient.createOffer { offer ->
                signalingClient.sendOffer(offer)
            }
        } else {
            Log.d("CallActivity", "OFFER bekleniyor (aranan taraf)...")
        }
    }

    private fun setupButtonListeners() {
        btnAccept.setOnClickListener { acceptCall() }
        btnReject.setOnClickListener { rejectCall() }

        btnMic.setOnClickListener {
            if (callAccepted && ::webRTCClient.isInitialized) {
                isAudioEnabled = !isAudioEnabled
                webRTCClient.toggleAudio(isAudioEnabled)
                btnMic.alpha = if (isAudioEnabled) 1f else 0.5f
            }
        }

        btnCamera.setOnClickListener {
            if (callAccepted && ::webRTCClient.isInitialized) {
                isVideoEnabled = !isVideoEnabled
                webRTCClient.toggleVideo(isVideoEnabled)
                btnCamera.alpha = if (isVideoEnabled) 1f else 0.5f
            }
        }

        btnEndCall.setOnClickListener { endCall() }
    }

    private fun acceptCall() {
        Log.d("CallActivity", ">>> acceptCall() çağrıldı <<<")

        if (!checkPermissions()) {
            pendingAcceptCall = true
            requestPermissions()
            return
        }

        callAccepted = true
        runOnUiThread { incomingCallLayout.visibility = View.GONE }

        database.child("activeCalls").child(callId).child("status").setValue("accepted")
            .addOnSuccessListener {
                Log.d("CallActivity", "Arama accepted, WebRTC başlatılıyor...")
                startWebRTCCall()
            }
            .addOnFailureListener { e ->
                Log.e("CallActivity", "Arama kabul hatası: ${e.message}")
                finish()
            }
    }

    private fun rejectCall() {
        database.child("activeCalls").child(callId).child("status").setValue("rejected")
        finish()
    }

    private fun endCall() {
        database.child("activeCalls").child(callId).removeValue()
        finish()
    }

    private fun checkPermissions(): Boolean {
        return REQUIRED_PERMISSIONS.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestPermissions() {
        ActivityCompat.requestPermissions(this, REQUIRED_PERMISSIONS, PERMISSION_REQUEST_CODE)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_REQUEST_CODE) {
            if (grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
                if (pendingAcceptCall) {
                    pendingAcceptCall = false
                    acceptCall()
                } else if (isInitiator) {
                    localView.visibility = View.VISIBLE
                    remoteView.visibility = View.VISIBLE
                    val callData = mapOf(
                        "callerId" to currentUserId,
                        "receiverId" to otherUserId,
                        "status" to "ringing",
                        "timestamp" to ServerValue.TIMESTAMP
                    )
                    database.child("activeCalls").child(callId).setValue(callData)
                        .addOnSuccessListener {
                            listenForCallStatus()
                            startWebRTCCall()
                        }
                }
            } else {
                Toast.makeText(this, "Kamera ve mikrofon izni gerekli!", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private fun makeLocalViewDraggable() {
        var dX = 0f
        var dY = 0f
        localView.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    dX = v.x - event.rawX
                    dY = v.y - event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    v.animate().x(event.rawX + dX).y(event.rawY + dY).setDuration(0).start()
                    true
                }
                else -> false
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        callStateListener?.let {
            database.child("activeCalls").child(callId).child("status").removeEventListener(it)
        }
        if (isInitiator) {
            database.child("activeCalls").child(callId).removeValue()
        }
        try { localView.release(); remoteView.release() } catch (e: Exception) { }
        try { eglBase.release() } catch (e: Exception) { }
        try { if (::webRTCClient.isInitialized) webRTCClient.release() } catch (e: Exception) { }
        try { if (::signalingClient.isInitialized) signalingClient.removeListeners() } catch (e: Exception) { }
    }
}