package com.example.webrtc.webrtc

import android.content.Context
import android.util.Log
import org.webrtc.*

class WebRTCClient(
    private val context: Context,
    private val eglBase: EglBase,
    private val localView: SurfaceViewRenderer,
    private val remoteView: SurfaceViewRenderer,
    private val onIceCandidateGenerated: ((IceCandidate) -> Unit)? = null
) {

    private var peerConnectionFactory: PeerConnectionFactory
    private var peerConnection: PeerConnection? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var localVideoTrack: VideoTrack? = null
    private var audioTrack: AudioTrack? = null
    private var localMediaInitialized = false

    init {
        Log.d("WebRTCClient", "Initializing PeerConnectionFactory")
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context).createInitializationOptions()
        )
        val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)
        val encoderFactory = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
        peerConnectionFactory = PeerConnectionFactory.builder()
            .setOptions(PeerConnectionFactory.Options())
            .setVideoDecoderFactory(decoderFactory)
            .setVideoEncoderFactory(encoderFactory)
            .createPeerConnectionFactory()
        Log.d("WebRTCClient", "PeerConnectionFactory created")
    }

    private fun initLocalMedia() {
        if (localMediaInitialized) return
        Log.d("WebRTCClient", "========== Initializing Local Media ==========")
        try {
            videoCapturer = createCameraCapturer()
            if (videoCapturer == null) {
                Log.e("WebRTCClient", "Camera capturer NULL! Fake video kullanılıyor.")
                initFakeVideoTrack()
                initAudioTrack()
                localMediaInitialized = true
                return
            }

            val surfaceTextureHelper = SurfaceTextureHelper.create("CaptureThread", eglBase.eglBaseContext)
            val videoSource = peerConnectionFactory.createVideoSource(videoCapturer?.isScreencast ?: false)
            videoCapturer?.initialize(surfaceTextureHelper, context, videoSource.capturerObserver)
            videoCapturer?.startCapture(640, 480, 30)

            localVideoTrack = peerConnectionFactory.createVideoTrack("LOCAL_VIDEO", videoSource)
            localVideoTrack?.setEnabled(true)
            localVideoTrack?.addSink(localView)
            Log.d("WebRTCClient", "✓ Local video track ready")

            initAudioTrack()
            localMediaInitialized = true
            Log.d("WebRTCClient", "========== Local Media Ready ==========")
        } catch (e: Exception) {
            Log.e("WebRTCClient", "ERROR init local media: ${e.message}", e)
            try {
                initFakeVideoTrack()
                initAudioTrack()
                localMediaInitialized = true
            } catch (e2: Exception) {
                Log.e("WebRTCClient", "Fake video da başarısız: ${e2.message}", e2)
            }
        }
    }

    private fun initFakeVideoTrack() {
        Log.d("WebRTCClient", "Fake video track oluşturuluyor...")
        val videoSource = peerConnectionFactory.createVideoSource(false)
        localVideoTrack = peerConnectionFactory.createVideoTrack("LOCAL_VIDEO", videoSource)
        localVideoTrack?.setEnabled(true)
        localVideoTrack?.addSink(localView)
        Log.d("WebRTCClient", "✓ Fake video track ready")
    }

    private fun initAudioTrack() {
        val audioConstraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
        }
        val audioSource = peerConnectionFactory.createAudioSource(audioConstraints)
        audioTrack = peerConnectionFactory.createAudioTrack("LOCAL_AUDIO", audioSource)
        audioTrack?.setEnabled(true)
        Log.d("WebRTCClient", "✓ Audio track ready")
    }

    private fun createCameraCapturer(): CameraVideoCapturer? {
        return try {
            val camera2Enumerator = Camera2Enumerator(context)
            if (camera2Enumerator.deviceNames.isNotEmpty()) {
                for (deviceName in camera2Enumerator.deviceNames) {
                    if (camera2Enumerator.isFrontFacing(deviceName)) {
                        Log.d("WebRTCClient", "Camera2 front: $deviceName")
                        return camera2Enumerator.createCapturer(deviceName, null) as? CameraVideoCapturer
                    }
                }
                for (deviceName in camera2Enumerator.deviceNames) {
                    Log.d("WebRTCClient", "Camera2 back: $deviceName")
                    return camera2Enumerator.createCapturer(deviceName, null) as? CameraVideoCapturer
                }
            }
            Log.d("WebRTCClient", "Camera2 bulunamadı, Camera1 deneniyor...")
            val camera1Enumerator = Camera1Enumerator(true)
            for (deviceName in camera1Enumerator.deviceNames) {
                if (camera1Enumerator.isFrontFacing(deviceName)) {
                    return camera1Enumerator.createCapturer(deviceName, null) as? CameraVideoCapturer
                }
            }
            for (deviceName in camera1Enumerator.deviceNames) {
                return camera1Enumerator.createCapturer(deviceName, null) as? CameraVideoCapturer
            }
            null
        } catch (e: Exception) {
            Log.e("WebRTCClient", "Camera capturer hatası: ${e.message}")
            null
        }
    }

    fun initPeerConnection(iceServers: List<PeerConnection.IceServer>) {
        Log.d("WebRTCClient", "========== initPeerConnection ==========")
        Log.d("WebRTCClient", "ICE Servers configured: ${iceServers.size} servers")
        iceServers.forEachIndexed { index, server ->
            Log.d("WebRTCClient", "  Server $index: ${server.urls}")
        }
        
        // Önce medyayı hazırla
        initLocalMedia()

        Log.d("WebRTCClient", "Creating RTCConfiguration...")
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            iceTransportsType = PeerConnection.IceTransportsType.ALL
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.DISABLED
        }

        Log.d("WebRTCClient", "Creating PeerConnection...")
        val observer = object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate?) {
                candidate?.let {
                    Log.d("WebRTCClient", "ICE candidate üretildi: sdpMid=${it.sdpMid}, index=${it.sdpMLineIndex}")
                    onIceCandidateGenerated?.invoke(it)
                }
            }
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate?>?) {}
            override fun onAddStream(stream: MediaStream?) {}

            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                Log.d("WebRTCClient", "onAddTrack: ${receiver?.track()?.kind()}")
                val track = receiver?.track()
                when (track) {
                    is VideoTrack -> {
                        track.setEnabled(true)
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            track.addSink(remoteView)
                            Log.d("WebRTCClient", "✓ Remote video sink eklendi")
                        }
                    }
                    is AudioTrack -> {
                        track.setEnabled(true)
                        Log.d("WebRTCClient", "✓ Remote audio etkinleştirildi")
                    }
                }
            }

            override fun onSignalingChange(state: PeerConnection.SignalingState?) {
                Log.d("WebRTCClient", "Signaling: $state")
            }

            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
                Log.d("WebRTCClient", "========== ICE state: $state ==========")
                when (state) {
                    PeerConnection.IceConnectionState.CHECKING ->
                        Log.d("WebRTCClient", "🔍 ICE CHECKING - Bağlantı denemeleri yapılıyor...")
                    PeerConnection.IceConnectionState.CONNECTED ->
                        Log.d("WebRTCClient", "✅✅✅ ICE CONNECTED — Görüntü aktarımı başladı!")
                    PeerConnection.IceConnectionState.COMPLETED ->
                        Log.d("WebRTCClient", "✅ ICE COMPLETED - Optimal bağlantı kuruldu")
                    PeerConnection.IceConnectionState.FAILED -> {
                        Log.e("WebRTCClient", "❌ ICE FAILED — NAT traversal başarısız!")
                        Log.e("WebRTCClient", "TURN server çalışıyor mu kontrol edin")
                        Log.e("WebRTCClient", "ICE restart deneniyor...")
                        peerConnection?.restartIce()
                    }
                    PeerConnection.IceConnectionState.DISCONNECTED ->
                        Log.w("WebRTCClient", "⚠️ ICE DISCONNECTED - Bağlantı koptu")
                    else -> {}
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {
                when (state) {
                    PeerConnection.IceGatheringState.GATHERING ->
                        Log.d("WebRTCClient", "🔍 ICE gathering: GATHERING - Candidate'ler toplanıyor...")
                    PeerConnection.IceGatheringState.COMPLETE ->
                        Log.d("WebRTCClient", "✅ ICE gathering: COMPLETE - Tüm candidate'ler toplandı")
                    else ->
                        Log.d("WebRTCClient", "ICE gathering: $state")
                }
            }
            override fun onRemoveStream(stream: MediaStream?) {}
            override fun onDataChannel(dataChannel: DataChannel?) {}
            override fun onRenegotiationNeeded() {
                Log.d("WebRTCClient", "Renegotiation needed")
            }
        }

        Log.d("WebRTCClient", "Calling createPeerConnection...")
        peerConnection = peerConnectionFactory.createPeerConnection(rtcConfig, observer)
        
        if (peerConnection == null) {
            Log.e("WebRTCClient", "❌ createPeerConnection returned NULL!")
            Log.e("WebRTCClient", "ICE servers may be invalid or PeerConnectionFactory issue")
            return
        }
        
        Log.d("WebRTCClient", "✅ PeerConnection created successfully!")

        localVideoTrack?.let {
            peerConnection?.addTrack(it, listOf("LOCAL_STREAM"))
            Log.d("WebRTCClient", "✓ Video track eklendi")
        }
        
        audioTrack?.let {
            peerConnection?.addTrack(it, listOf("LOCAL_STREAM"))
            Log.d("WebRTCClient", "✓ Audio track eklendi")
        }
    }

    fun createOffer(callback: (SessionDescription) -> Unit) {
        Log.d("WebRTCClient", "========== Creating OFFER ==========")
        
        if (peerConnection == null) {
            Log.e("WebRTCClient", "❌❌❌ PeerConnection is NULL! Cannot create offer")
            return
        }
        
        Log.d("WebRTCClient", "PeerConnection state: ${peerConnection?.signalingState()}")
        Log.d("WebRTCClient", "PeerConnection ice state: ${peerConnection?.iceConnectionState()}")
        
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
        }
        
        peerConnection?.createOffer(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) {
                Log.d("WebRTCClient", "✅ onCreateSuccess called - desc: ${if (desc != null) "NOT NULL" else "NULL"}")
                
                desc?.let { sdp ->
                    Log.d("WebRTCClient", "SDP type: ${sdp.type}, length: ${sdp.description.length}")
                    Log.d("WebRTCClient", "Setting local description...")
                    
                    peerConnection?.setLocalDescription(object : SdpObserver {
                        override fun onSetSuccess() {
                            Log.d("WebRTCClient", "✅✅✅ Local OFFER set edildi")
                            Log.d("WebRTCClient", "Calling callback with SDP...")
                            callback(sdp)
                        }
                        override fun onSetFailure(error: String?) {
                            Log.e("WebRTCClient", "❌❌❌ Local OFFER SET FAILED: $error")
                        }
                        override fun onCreateSuccess(p0: SessionDescription?) {}
                        override fun onCreateFailure(p0: String?) {}
                    }, sdp)
                } ?: Log.e("WebRTCClient", "❌ SDP is NULL in onCreateSuccess")
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(error: String?) {
                Log.e("WebRTCClient", "❌❌❌ Offer onCreateFailure: $error")
            }
            override fun onSetFailure(error: String?) {}
        }, constraints)
        
        Log.d("WebRTCClient", "createOffer() called, waiting for callbacks...")
    }

    fun createAnswer(callback: (SessionDescription) -> Unit) {
        Log.d("WebRTCClient", "========== Creating ANSWER ==========")
        
        if (peerConnection == null) {
            Log.e("WebRTCClient", "❌❌❌ PeerConnection is NULL! Cannot create answer")
            return
        }
        
        Log.d("WebRTCClient", "PeerConnection state: ${peerConnection?.signalingState()}")
        Log.d("WebRTCClient", "PeerConnection ice state: ${peerConnection?.iceConnectionState()}")
        
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
        }
        
        peerConnection?.createAnswer(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) {
                Log.d("WebRTCClient", "✅ onCreateSuccess called - desc: ${if (desc != null) "NOT NULL" else "NULL"}")
                
                desc?.let { sdp ->
                    Log.d("WebRTCClient", "SDP type: ${sdp.type}, length: ${sdp.description.length}")
                    Log.d("WebRTCClient", "Setting local description...")
                    
                    peerConnection?.setLocalDescription(object : SdpObserver {
                        override fun onSetSuccess() {
                            Log.d("WebRTCClient", "✅✅✅ Local ANSWER set edildi")
                            Log.d("WebRTCClient", "Calling callback with SDP...")
                            callback(sdp)
                        }
                        override fun onSetFailure(error: String?) {
                            Log.e("WebRTCClient", "❌❌❌ Local ANSWER SET FAILED: $error")
                        }
                        override fun onCreateSuccess(p0: SessionDescription?) {}
                        override fun onCreateFailure(p0: String?) {}
                    }, sdp)
                } ?: Log.e("WebRTCClient", "❌ SDP is NULL in onCreateSuccess")
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(error: String?) {
                Log.e("WebRTCClient", "❌❌❌ Answer onCreateFailure: $error")
            }
            override fun onSetFailure(error: String?) {}
        }, constraints)
        
        Log.d("WebRTCClient", "createAnswer() called, waiting for callbacks...")
    }

    fun setRemoteDescription(sessionDescription: SessionDescription) {
        Log.d("WebRTCClient", "Setting remote description: ${sessionDescription.type}")
        peerConnection?.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                Log.d("WebRTCClient", "✓ Remote description set edildi")
            }
            override fun onSetFailure(error: String?) {
                Log.e("WebRTCClient", "✗ Remote description FAILED: $error")
            }
            override fun onCreateSuccess(desc: SessionDescription?) {}
            override fun onCreateFailure(error: String?) {}
        }, sessionDescription)
    }

    fun addIceCandidate(candidate: IceCandidate) {
        Log.d("WebRTCClient", "Adding ICE: sdpMid=${candidate.sdpMid}, index=${candidate.sdpMLineIndex}, sdp=${candidate.sdp.take(60)}")
        val result = peerConnection?.addIceCandidate(candidate)
        Log.d("WebRTCClient", "addIceCandidate result: $result")
    }

    fun toggleAudio(enable: Boolean) { audioTrack?.setEnabled(enable) }
    fun toggleVideo(enable: Boolean) { localVideoTrack?.setEnabled(enable) }

    fun release() {
        try { videoCapturer?.stopCapture(); videoCapturer?.dispose() } catch (e: Exception) { }
        try { localVideoTrack?.dispose(); audioTrack?.dispose() } catch (e: Exception) { }
        try { peerConnection?.close(); peerConnection?.dispose() } catch (e: Exception) { }
        Log.d("WebRTCClient", "WebRTC released")
    }
}